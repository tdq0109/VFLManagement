"""Lay lenh tu CRM va gui xuong may qua MQTT (dang ky khuon mat tu CRM - V61).

CRM chay tren VPS, khong goi duoc vao LAN. Bridge chu dong hoi:
  POST <COMMAND_URL>/lay      {"device_sns":[...], "max":3, "ts":<epoch>}   -> {"commands":[{id, deviceSn, operator, info}]}
  POST <COMMAND_URL>/ket-qua  {"id", "device_sn", "ok", "code", "detail", "person_id", "ts"}
Ky HMAC-SHA256 nhu webhook (header X-Signature: sha256=<hex>, khoa WEBHOOK_SECRET).

Lenh gui tuan tu, cach nhau COMMAND_GAP_SECONDS (may bo lenh neu gui qua nhanh). Chi cho phep operator
trong ALLOWED_OPERATORS. EditPerson-Ack khi TAO moi tra personId "0" -> hoi lai SearchPerson de lay personId that.
"""
from __future__ import annotations

import hashlib
import hmac
import json
import logging
import threading
import time
import uuid

import httpx
from sqlalchemy import select

from .config import settings
from .db import devices
from .workers import _Loop

log = logging.getLogger("face.commands")
# Hoi CRM moi vai giay -> httpx log INFO moi request se ngap log; loi da duoc log rieng o day va o workers.
logging.getLogger("httpx").setLevel(logging.WARNING)

# DelPerson: firmware FaceGate/4.0.0 khong ho tro DeletePerson (409), DelPerson theo customId xoa duoc (16/11).
ALLOWED_OPERATORS = {"EditPerson", "DelPerson"}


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
        isup = hasattr(self.worker, "execute_command")
        if (op not in ALLOWED_OPERATORS and not (isup and op == "CaptureFace")) or not sn:
            self._report(cid, sn, False, "rejected", f"Bridge khong cho phep lenh '{op}'", None)
            return
        if isup:  # ISUP gateway: translated to ISAPI, no MQTT ack; CaptureFace also returns the photo
            res = self.worker.execute_command(sn, op, info)
            ok, code, detail, pid = res[:4]
            self.stats["sent"] += 1
            self.stats["ok" if ok else "failed"] += 1
            self._report(cid, sn, ok, code, detail, pid, res[4] if len(res) > 4 else None)
            return
        info["facesluiceId"] = sn
        ack = self._send(sn, op, info)
        if ack is None:
            self.stats["timeout"] += 1
            self._report(cid, sn, False, "timeout", "May khong tra loi trong "
                         f"{settings.command_ack_timeout:.0f}s (may offline / dang ban?)", None)
            return
        a = ack.get("info") or {}
        ok = str(ack.get("code")) == "200" and str(a.get("result", "")).lower() == "ok"
        pid = str(a.get("personId") or "")
        if op == "EditPerson" and ok and pid in ("", "0") and info.get("customId"):
            time.sleep(settings.command_gap_seconds)
            q = self._send(sn, "SearchPerson", {"facesluiceId": sn, "customId": info["customId"], "Picture": 0})
            pid = str(((q or {}).get("info") or {}).get("personId") or "") or pid
        self.stats["ok" if ok else "failed"] += 1
        detail = a.get("detail") or (("Da xoa khoi may" if op == "DelPerson" else "Da dang ky tren may") if ok
                                     else str(a.get("result") or "fail"))
        self._report(cid, sn, ok, str(ack.get("code")), detail, pid or None)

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
