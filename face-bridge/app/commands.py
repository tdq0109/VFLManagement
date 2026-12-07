"""Lay lenh tu CRM va gui xuong may qua MQTT (dang ky khuon mat tu CRM - V61).

CRM chay tren VPS, khong goi duoc vao LAN. Bridge chu dong hoi:
  POST <COMMAND_URL>/lay      {"device_sns":[...], "max":3, "ts":<epoch>}   -> {"commands":[{id, deviceSn, operator, info}]}
  POST <COMMAND_URL>/ket-qua  {"id", "device_sn", "ok", "code", "detail", "person_id", "ts"}
Ky HMAC-SHA256 nhu webhook (header X-Signature: sha256=<hex>, khoa WEBHOOK_SECRET).

Lenh gui tuan tu, cach nhau COMMAND_GAP_SECONDS (may bo lenh neu gui qua nhanh). Chi cho phep operator
trong ALLOWED_OPERATORS. EditPerson-Ack khi TAO moi tra personId "0" -> hoi lai SearchPerson de lay personId that.
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import io
import json
import logging
import threading
import time
import uuid
from datetime import datetime, timedelta

import httpx
from PIL import Image
from sqlalchemy import and_, or_, select
from sqlalchemy.engine import Engine

from .config import settings
from .db import devices, events, utcnow
from .workers import _Loop

log = logging.getLogger("face.commands")
# Hoi CRM moi vai giay -> httpx log INFO moi request se ngap log; loi da duoc log rieng o day va o workers.
logging.getLogger("httpx").setLevel(logging.WARNING)

# DelPerson: firmware FaceGate/4.0.0 khong ho tro DeletePerson (409), DelPerson theo customId xoa duoc (16/11).
# CaptureFace: the ISUP gateway asks the terminal to take the photo; on MQTT devices see find_capture_photo.
ALLOWED_OPERATORS = {"EditPerson", "DelPerson", "CaptureFace"}

# MQTT devices (Dahahi FaceGate) have no remote capture command. The photo is the face the device sends by itself:
# a stranger snapshot (StrSnapPush), or a recognition record (RecPush) when the person is already on the device.
# Snapshots received shortly before the command count too: the person may already stand there when the bridge
# picks the command up (it polls CRM every few seconds).
CAPTURE_LOOKBACK_SECONDS = 10


class AckWaiter:
    """Cho phan hoi <op>-Ack theo messageId (MqttWorker goi deliver() khi nhan tren .../Ack)."""

    def __init__(self):
        self._lock = threading.Lock()
        self._waits: dict[str, tuple[threading.Event, list]] = {}

    def register(self, mid: str):
        ev, box = threading.Event(), []
        with self._lock:
            self._waits[mid] = (ev, box)
        return ev, box

    def drop(self, mid: str):
        with self._lock:
            self._waits.pop(mid, None)

    def deliver(self, payload: dict) -> bool:
        mid = str(payload.get("messageId") or "")
        with self._lock:
            w = self._waits.get(mid)
        if not w:
            return False
        w[1].append(payload)
        w[0].set()
        return True


def find_capture_photo(engine: Engine, sn: str, custom_id: str | None, since: datetime,
                       after_id: int = 0) -> tuple[int, bytes] | None:
    """Earliest stored face picture from device `sn` received at or after `since` (UTC naive) with event id >
    `after_id`: a stranger snapshot, or a recognition of `custom_id`. Returns (event id, JPEG bytes)."""
    face = events.c.event_type == "StrSnapPush"
    if custom_id:
        face = or_(face, and_(events.c.event_type == "RecPush", events.c.custom_id == custom_id))
    q = (select(events.c.id, events.c.image_path)
         .where(events.c.device_sn == sn, events.c.id > after_id, events.c.received_at >= since,
                events.c.image_path.is_not(None), face)
         .order_by(events.c.id))
    with engine.connect() as c:
        rows = c.execute(q).all()
    for row in rows:
        if row.image_path.startswith(("http://", "https://")):
            continue
        try:
            raw = (settings.image_dir / row.image_path).read_bytes()
        except OSError:
            continue
        if raw[:3] != b"\xff\xd8\xff":  # stored as BMP/PNG (IMAGE_FORMAT=original): the device takes JPEG
            try:
                with Image.open(io.BytesIO(raw)) as im:
                    buf = io.BytesIO()
                    im.convert("RGB").save(buf, "JPEG", quality=90)
                raw = buf.getvalue()
            except Exception:
                continue
        return row.id, raw
    return None


def _signed_post(http: httpx.Client, url: str, body: dict) -> httpx.Response:
    raw = json.dumps({**body, "ts": int(time.time())}, ensure_ascii=False).encode("utf-8")
    sig = hmac.new(settings.webhook_secret.encode(), raw, hashlib.sha256).hexdigest()
    return http.post(url, content=raw, headers={"Content-Type": "application/json", "X-Signature": f"sha256={sig}"})


class CommandPoller(_Loop):
    """Moi COMMAND_POLL_SECONDS hoi CRM lenh moi cho cac may bridge da thay; gui tung lenh xuong may."""
    interval = float(settings.command_poll_seconds)

    def __init__(self, engine, worker):
        super().__init__(engine)
        self.worker = worker
        self.http = httpx.Client(timeout=settings.webhook_timeout)
        self.stats = {"polled": 0, "sent": 0, "ok": 0, "failed": 0, "timeout": 0}
        self._capture_used: dict[str, int] = {}  # sn -> last event id used as a captured photo

    def tick(self):
        base = settings.command_url
        if not base or not settings.webhook_secret or not self.worker.connected:
            return
        with self.engine.connect() as c:
            sns = [r.sn for r in c.execute(select(devices.c.sn)).all()]
        if not sns:
            return
        resp = _signed_post(self.http, f"{base}/lay", {"device_sns": sns, "max": 3})
        if resp.status_code != 200:
            log.warning("Lay lenh CRM loi HTTP %s: %s", resp.status_code, resp.text[:200])
            return
        cmds = resp.json().get("commands") or []
        self.stats["polled"] += 1
        for i, cmd in enumerate(cmds):
            if i:
                time.sleep(settings.command_gap_seconds)
            self._run(cmd)

    def _run(self, cmd: dict):
        cid, sn, op = str(cmd.get("id")), str(cmd.get("deviceSn") or ""), str(cmd.get("operator") or "")
        info = dict(cmd.get("info") or {})
        if op not in ALLOWED_OPERATORS or not sn:
            self._report(cid, sn, False, "rejected", f"Bridge khong cho phep lenh '{op}'", None)
            return
        if hasattr(self.worker, "execute_command"):
            # ISUP gateway: translated to ISAPI, no MQTT ack; CaptureFace also returns the photo
            res = self.worker.execute_command(sn, op, info)
            self.stats["sent"] += 1
        elif op == "CaptureFace":
            res = self._capture(sn, info)
        else:
            res = self._edit_or_delete(sn, op, info)
        ok, code, detail, pid = res[:4]
        if code == "timeout":
            self.stats["timeout"] += 1
        else:
            self.stats["ok" if ok else "failed"] += 1
        self._report(cid, sn, ok, code, detail, pid, res[4] if len(res) > 4 else None)

    def _edit_or_delete(self, sn: str, op: str, info: dict) -> tuple:
        ack = self._send(sn, op, {**info, "facesluiceId": sn})
        if ack is None:
            return False, "timeout", self._no_reply(), None
        ok, a = self._ack_ok(ack)
        pid = self._person_id(sn, info, a) if op == "EditPerson" and ok else str(a.get("personId") or "") or None
        detail = a.get("detail") or (("Da xoa khoi may" if op == "DelPerson" else "Da dang ky tren may") if ok
                                     else str(a.get("result") or "fail"))
        return ok, str(ack.get("code")), detail, pid

    def _capture(self, sn: str, info: dict) -> tuple:
        """CaptureFace on an MQTT device: wait up to CAPTURE_SECONDS for the device's own picture of a face (see
        find_capture_photo) and register it with EditPerson. A picture the device rejects (e.g. 464, no face
        feature) is skipped and the next one tried. The photo goes back to CRM so it becomes the profile photo."""
        since = utcnow() - timedelta(seconds=CAPTURE_LOOKBACK_SECONDS)
        deadline = time.monotonic() + settings.capture_seconds
        after, last_err = self._capture_used.get(sn, 0), None
        while time.monotonic() < deadline:
            found = find_capture_photo(self.engine, sn, info.get("customId"), since, after)
            if not found:
                time.sleep(1)
                continue
            after, photo = found
            self._capture_used[sn] = after
            b64 = base64.b64encode(photo).decode()
            ack = self._send(sn, "EditPerson", {**info, "facesluiceId": sn, "pic": f"data:image/jpeg;base64,{b64}"})
            if ack is None:
                return False, "timeout", self._no_reply(), None
            ok, a = self._ack_ok(ack)
            if ok:
                return True, "200", "Da chup va dang ky tren may", self._person_id(sn, info, a), {"photo": b64}
            last_err = f"{ack.get('code')} {a.get('detail') or a.get('result') or ''}".strip()
            log.info("May %s khong nhan anh chup (event %s): %s - thu anh tiep theo", sn, after, last_err)
        tail = f" (anh cuoi may tu choi: {last_err})" if last_err else ""
        return False, "timeout", f"Khong co anh khuon mat tu may trong {settings.capture_seconds}s{tail}", None

    @staticmethod
    def _ack_ok(ack: dict) -> tuple[bool, dict]:
        a = ack.get("info") or {}
        return str(ack.get("code")) == "200" and str(a.get("result", "")).lower() == "ok", a

    def _person_id(self, sn: str, info: dict, a: dict) -> str | None:
        """EditPerson-Ack returns personId "0" when it creates the person: ask the device for the real id."""
        pid = str(a.get("personId") or "")
        if pid in ("", "0") and info.get("customId"):
            time.sleep(settings.command_gap_seconds)
            q = self._send(sn, "SearchPerson", {"facesluiceId": sn, "customId": info["customId"], "Picture": 0})
            pid = str(((q or {}).get("info") or {}).get("personId") or "") or pid
        return pid or None

    @staticmethod
    def _no_reply() -> str:
        return f"May khong tra loi trong {settings.command_ack_timeout:.0f}s (may offline / dang ban?)"

    def _send(self, sn: str, op: str, info: dict) -> dict | None:
        mid = f"crm-{uuid.uuid4().hex[:12]}"
        ev, box = self.worker.acks.register(mid)
        try:
            self.worker.client.publish(f"mqtt/face/{sn}", json.dumps({"messageId": mid, "operator": op, "info": info}),
                                       qos=1)
            self.stats["sent"] += 1
            log.info("Gui %s (%s) xuong may %s", op, mid, sn)
            if not ev.wait(settings.command_ack_timeout):
                log.warning("May %s khong tra loi %s (%s)", sn, op, mid)
                return None
            return box[0]
        finally:
            self.worker.acks.drop(mid)

    def _report(self, cid, sn, ok, code, detail, pid, extra=None):
        body = {"id": cid, "device_sn": sn, "ok": ok, "code": code, "detail": detail, "person_id": pid, **(extra or {})}
        for attempt in range(3):
            try:
                r = _signed_post(self.http, f"{settings.command_url}/ket-qua", body)
                if r.status_code == 200:
                    log.info("Lenh CRM %s: %s (%s %s) -> CRM %s", cid, "OK" if ok else "LOI", code, detail,
                             r.json().get("status"))
                    return
                log.warning("Bao ket qua lenh %s loi HTTP %s: %s", cid, r.status_code, r.text[:200])
            except httpx.HTTPError as e:
                log.warning("Bao ket qua lenh %s loi: %s", cid, e)
            time.sleep(2 * (attempt + 1))
        # CRM se tra lai lenh sau ~2 phut (status sent qua han) va bridge gui lai - EditPerson la upsert nen an toan.
