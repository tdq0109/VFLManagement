"""Xu ly payload tu may: luu su kien + anh, cap nhat trang thai thiet bi.

Dinh dang payload (khao sat thuc te, Dahahi DAH 1017, 2026-11-12):
  mqtt/face/basic       {"operator":"Online"|"Offline","info":{"facesluiceId",...}}
  mqtt/face/heartbeat   {"operator":"HeartBeat","info":{"facesluiceId","time"}}
  mqtt/face/<sn>/Rec    {"operator":"RecPush","info":{RecordID, personId, time, pic(data URI), ...}}
  mqtt/face/<sn>/Ack    phan hoi cua may cho lenh minh gui (vd PushAck-Ack)
"""
from __future__ import annotations

import base64
import binascii
import io
import json
import logging
import threading
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

from PIL import Image
from sqlalchemy import and_, insert, select, update
from sqlalchemy.engine import Engine
from sqlalchemy.exc import IntegrityError

from .config import settings
from .db import device_status_log, devices, events, outbox, utcnow

log = logging.getLogger("face.ingest")

_EMPTY = {"", "null", "none", "undefined"}


def clean(v) -> str | None:
    if v is None:
        return None
    s = str(v).strip()
    return None if s.lower() in _EMPTY else s


def to_float(v) -> float | None:
    try:
        return float(v)
    except (TypeError, ValueError):
        return None


# ----------------------------------------------------------------- images
_MAGIC = [(b"BM", "bmp"), (b"\xff\xd8\xff", "jpg"), (b"\x89PNG", "png"), (b"GIF8", "gif")]


def decode_pic(pic: str) -> tuple[bytes, str] | None:
    """data URI / base64 -> (bytes, ext that theo magic). May ghi 'image/jpeg' nhung thuc te la BMP."""
    if not pic or not isinstance(pic, str):
        return None
    data = pic.split(",", 1)[1] if pic.startswith("data:") else pic
    try:
        raw = base64.b64decode(data, validate=False)
    except (binascii.Error, ValueError):
        return None
    if not raw:
        return None
    ext = next((e for m, e in _MAGIC if raw.startswith(m)), "bin")
    return raw, ext


def save_image(raw: bytes, ext: str, sn: str, date: str, name: str) -> str:
    """Luu anh, tra ve duong dan tuong doi so voi IMAGE_DIR. Idempotent (cung ten -> ghi de)."""
    if settings.image_format == "jpeg" and ext in ("bmp", "png", "gif"):
        try:
            with Image.open(io.BytesIO(raw)) as im:
                buf = io.BytesIO()
                im.convert("RGB").save(buf, "JPEG", quality=90)
            raw, ext = buf.getvalue(), "jpg"
        except Exception as e:  # anh hong -> giu nguyen
            log.warning("Khong doi duoc anh sang JPEG (%s), giu nguyen %s", e, ext)
    rel = Path(sn) / date / f"{name}.{ext}"
    full = settings.image_dir / rel
    full.parent.mkdir(parents=True, exist_ok=True)
    tmp = full.with_suffix(full.suffix + ".tmp")
    tmp.write_bytes(raw)
    tmp.replace(full)
    return rel.as_posix()


# ----------------------------------------------------------------- events
@dataclass
class IngestResult:
    ack_id: str | None      # id can ACK (None = khong ACK duoc)
    event_id: int | None
    duplicate: bool


def parse_device_time(s: str | None, received: datetime) -> datetime:
    """'YYYY-MM-DD HH:MM:SS' (gio may, khong co mui gio) -> aware datetime theo DEVICE_TZ."""
    if s:
        for fmt in ("%Y-%m-%d %H:%M:%S", "%Y-%m-%d/%H:%M:%S", "%Y-%m-%dT%H:%M:%S"):
            try:
                return datetime.strptime(s.strip(), fmt).replace(tzinfo=settings.device_tz)
            except ValueError:
                pass
        log.warning("Khong doc duoc thoi gian %r, dung thoi diem nhan", s)
    return received.replace(tzinfo=timezone.utc).astimezone(settings.device_tz)


def event_public(row) -> dict:
    """Dang JSON tra ve API / webhook."""
    m = dict(row._mapping) if hasattr(row, "_mapping") else dict(row)
    return {
        "id": m["id"],
        "device_sn": m["device_sn"],
        "event_type": m["event_type"],
        "record_id": m["record_id"],
        "person_id": m["person_id"],
        "person_name": m["person_name"],
        "custom_id": m["custom_id"],
        "id_card": m["id_card"],
        "phone": m["phone"],
        "person_type": m["person_type"],
        "verify_status": m["verify_status"],
        "similarity": m["similarity"],
        "direction": m["direction"],
        "open_door_way": m["open_door_way"],
        "rfid_card": m["rfid_card"],
        "event_time": datetime.strptime(m["event_time_local"], "%Y-%m-%d %H:%M:%S")
                              .replace(tzinfo=settings.device_tz).isoformat(),
        "event_date": m["event_date"],
        "is_resend": bool(m["is_resend"]),
        "image_url": f"/events/{m['id']}/image" if m["image_path"] else None,
        "received_at": m["received_at"].replace(tzinfo=timezone.utc).isoformat() if m["received_at"] else None,
    }


def ingest_event(engine: Engine, topic: str, payload: dict) -> IngestResult:
    """Luu 1 su kien *Push. Tra ve id can ACK. Chi ACK sau khi da luu thanh cong."""
    op = payload.get("operator") or "unknown"
    info = payload.get("info") if isinstance(payload.get("info"), dict) else {}
    parts = topic.split("/")
    sn = clean(info.get("facesluiceId")) or (parts[2] if len(parts) > 2 else "unknown")
    rid = clean(info.get("RecordID")) or clean(info.get("SnapID")) or clean(info.get("SnapOrRecordID"))
    person_id = clean(info.get("personId"))
    received = utcnow()
    ts = parse_device_time(clean(info.get("time")), received)
    local_str = ts.strftime("%Y-%m-%d %H:%M:%S")
    date_str = ts.strftime("%Y-%m-%d")

    # RecordID is a plain counter that restarts after the device is reset or its log is cleared, so the device
    # time is part of the key: same RecordID + same time = the device re-sending one record; same RecordID at
    # another time = a new scan that must not be dropped.
    dedupe = f"{sn}:{op}:{rid}:{local_str}" if rid else f"{sn}:{op}:{person_id}:{local_str}"
    if rid:
        same = and_(events.c.device_sn == sn, events.c.event_type == op, events.c.record_id == rid,
                    events.c.event_time_local == local_str)  # also matches rows saved with the old key
    else:
        same = events.c.dedupe_key == dedupe

    with engine.connect() as c:
        dup = c.execute(select(events.c.id).where(same).limit(1)).first()
    if dup:
        log.info("Trung %s (event #%s) -> chi ACK lai", dedupe, dup.id)
        return IngestResult(rid, dup.id, True)

    image_rel = None
    pic = info.get("pic")
    if isinstance(pic, str) and pic.startswith(("http://", "https://")):
        image_rel = pic  # phong khi may gui URL thay vi base64
    else:
        decoded = decode_pic(pic) if pic else None
        if decoded:
            name = rid or f"{person_id or 'x'}_{ts.strftime('%H%M%S')}"
            image_rel = save_image(decoded[0], decoded[1], sn, date_str, f"{op}_{name}")

    raw = {k: v for k, v in payload.items() if k != "info"}
    raw["info"] = {k: (f"<{len(v)} chars>" if k == "pic" and isinstance(v, str) else v) for k, v in info.items()}

    row = dict(
        dedupe_key=dedupe, device_sn=sn, event_type=op, record_id=rid,
        person_id=person_id,
        person_name=clean(info.get("personName")) or clean(info.get("persionName")),
        custom_id=clean(info.get("customId")), id_card=clean(info.get("idCard")),
        phone=clean(info.get("telnum")), person_type=clean(info.get("PersonType")),
        verify_status=clean(info.get("VerifyStatus")), similarity=to_float(info.get("similarity1")),
        direction=clean(info.get("direction")), open_door_way=clean(info.get("OpendoorWay")),
        rfid_card=clean(info.get("RFIDCard")) if clean(info.get("RFIDCard")) not in (None, "0") else None,
        event_time_local=local_str, event_date=date_str,
        event_ts_utc=ts.astimezone(timezone.utc).replace(tzinfo=None),
        is_resend=str(info.get("Sendintime", "")).strip() == "0",
        image_path=image_rel, raw_json=json.dumps(raw, ensure_ascii=False), received_at=received,
    )
    try:
        with engine.begin() as c:  # su kien + outbox trong cung 1 transaction
            event_id = c.execute(insert(events).values(**row)).inserted_primary_key[0]
            _touch_device(c, sn, received)
            if settings.webhook_url:
                ev = c.execute(select(events).where(events.c.id == event_id)).first()
                _enqueue(c, "attendance.recognized", {"type": "attendance.recognized", "event": event_public(ev)})
    except IntegrityError:
        # 2 ban gui lai den cung luc -> ban kia da luu
        log.info("Trung (race) %s -> ACK", dedupe)
        return IngestResult(rid, None, True)
    log.info("Luu event #%s %s sn=%s rid=%s person=%s/%s time=%s%s",
             event_id, op, sn, rid, person_id, row["person_name"], local_str,
             " (gui bu)" if row["is_resend"] else "")
    return IngestResult(rid, event_id, False)


# ----------------------------------------------------------------- devices
def _touch_device(c, sn: str, now: datetime, **fields) -> dict | None:
    """Cap nhat last_seen; neu dang 'mat ket noi' thi danh dau phuc hoi. Tra ve row cu."""
    old = c.execute(select(devices).where(devices.c.sn == sn)).first()
    vals = {"last_seen_at": now, "updated_at": now, **fields}
    if fields.get("online") is not False:
        vals.setdefault("online", True)
    if old is None:
        c.execute(insert(devices).values(sn=sn, alerted=False, **vals))
        c.execute(insert(device_status_log).values(sn=sn, status="online", detail="thiet bi moi", at=now))
        return None
    if old.alerted and vals.get("online"):
        vals["alerted"] = False
        down = (now - old.last_seen_at).total_seconds() if old.last_seen_at else None
        c.execute(insert(device_status_log).values(
            sn=sn, status="recovered", detail=f"mat ket noi ~{int(down or 0)}s", at=now))
        log.warning("THIET BI %s DA KET NOI LAI (mat ~%ss)", sn, int(down or 0))
        if settings.webhook_url:
            _enqueue(c, "device.recovered", {"type": "device.recovered", "device_sn": sn,
                                              "down_seconds": int(down or 0),
                                              "at": now.replace(tzinfo=timezone.utc).isoformat()})
    c.execute(update(devices).where(devices.c.sn == sn).values(**vals))
    return dict(old._mapping)


def handle_status(engine: Engine, topic: str, payload: dict) -> None:
    op = payload.get("operator")
    info = payload.get("info") if isinstance(payload.get("info"), dict) else {}
    sn = clean(info.get("facesluiceId"))
    if not sn:
        return
    now = utcnow()
    with engine.begin() as c:
        if op == "Online":
            # may co 2 card mang: dung day -> 'ip', dung Wi-Fi -> 'ip' rong, 'wifiIp' co gia tri
            ip = clean(info.get("ip")) or clean(info.get("wifiIp"))
            old = _touch_device(c, sn, now, last_online_at=now, name=clean(info.get("facesname")), ip=ip)
            if old is not None and not old["online"]:
                c.execute(insert(device_status_log).values(sn=sn, status="online", detail=clean(info.get("ip")), at=now))
                log.info("Thiet bi %s online (%s)", sn, info.get("ip"))
            _bao_con_song(c, sn, now, old, ip=ip, force=True)
        elif op == "HeartBeat":
            old = _touch_device(c, sn, now, last_heartbeat_at=now)
            _bao_con_song(c, sn, now, old, ip=(old or {}).get("ip"))
        elif op == "Offline":
            # Last Will: broker bao may rot. Chua canh bao ngay - monitor se canh bao neu > OFFLINE_ALERT_SECONDS
            exists = c.execute(select(devices.c.sn).where(devices.c.sn == sn)).first()
            if exists:
                c.execute(update(devices).where(devices.c.sn == sn).values(
                    online=False, last_offline_at=now, updated_at=now))
            else:
                c.execute(insert(devices).values(sn=sn, online=False, alerted=False, last_offline_at=now, updated_at=now))
            c.execute(insert(device_status_log).values(sn=sn, status="offline", detail="Last Will", at=now))
            log.warning("Thiet bi %s bao Offline (Last Will)", sn)


_lan_bao_cuoi: dict[str, datetime] = {}
_lan_bao_lock = threading.Lock()


def _bao_con_song(c, sn: str, now: datetime, old: dict | None, ip: str | None, force: bool = False) -> None:
    """Gui device.online sang CRM de man Thiet bi biet may dang ket noi (heartbeat khong di qua webhook).

    Gui khi: may bao Online (force), lan dau thay may tu luc bridge khoi dong, hoac da qua DEVICE_SEEN_SECONDS
    tu lan gui truoc. Bo qua neu _touch_device vua gui device.recovered (may dang 'mat ket noi' -> co lai).
    """
    if not settings.webhook_url or settings.device_seen_seconds <= 0:
        return
    with _lan_bao_lock:
        truoc = _lan_bao_cuoi.get(sn)
        vua_phuc_hoi = old is not None and old.get("alerted")
        if not force and not vua_phuc_hoi and truoc is not None                 and (now - truoc).total_seconds() < settings.device_seen_seconds:
            return
        _lan_bao_cuoi[sn] = now
    if vua_phuc_hoi:
        return
    _enqueue(c, "device.online", {"type": "device.online", "device_sn": sn, "ip": ip,
                                  "at": now.replace(tzinfo=timezone.utc).isoformat()})


def _enqueue(c, kind: str, payload: dict) -> None:
    now = utcnow()
    c.execute(insert(outbox).values(kind=kind, payload=json.dumps(payload, ensure_ascii=False),
                                    status="pending", attempts=0, next_attempt_at=now, created_at=now))


def enqueue(engine: Engine, kind: str, payload: dict) -> None:
    if not settings.webhook_url:
        return
    with engine.begin() as c:
        _enqueue(c, kind, payload)
