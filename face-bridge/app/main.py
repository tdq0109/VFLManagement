"""Face bridge: nhan du lieu may cham cong qua MQTT, luu DB, cung cap API + webhook.

Chay:  uvicorn app.main:app --host 0.0.0.0 --port 8080   (1 worker duy nhat)
"""
from __future__ import annotations

import logging
import secrets
from contextlib import asynccontextmanager
from datetime import date as Date
from datetime import timezone

from fastapi import Depends, FastAPI, Header, HTTPException, Query
from fastapi.responses import FileResponse, RedirectResponse
from sqlalchemy import func, select

from .config import settings
from .db import device_status_log, devices, events, make_engine, outbox, utcnow
from .ingest import event_public
from .commands import CommandPoller
from .mqtt_worker import MqttWorker
from .workers import DeviceMonitor, WebhookDispatcher

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
log = logging.getLogger("face.api")

engine = make_engine()
state: dict = {}


@asynccontextmanager
async def lifespan(_: FastAPI):
    if settings.device_protocol == "isup":
        from .isup.gateway import IsupGateway  # loads the vendor SDK only in ISUP mode
        worker = IsupGateway(engine)
    else:
        worker = MqttWorker(engine)
    monitor, dispatcher = DeviceMonitor(engine), WebhookDispatcher(engine)
    commands = CommandPoller(engine, worker)
    state.update(worker=worker, monitor=monitor, dispatcher=dispatcher, commands=commands)
    worker.start(); monitor.start(); dispatcher.start(); commands.start()
    log.info("Face bridge khoi dong. DB=%s, anh=%s, webhook=%s, lenh CRM=%s", settings.database_url.split("@")[-1],
             settings.image_dir, settings.webhook_url or "(tat)", settings.command_url or "(tat)")
    if settings.webhook_url and not settings.webhook_secret:
        log.error("WEBHOOK_SECRET trong -> CRM se tu choi (401) moi su kien va lenh. Dat bang CRM_FACE_WEBHOOK_SECRET.")
    yield
    worker.stop(); monitor.stop(); dispatcher.stop(); commands.stop()


app = FastAPI(title="Face bridge", version="1.0", lifespan=lifespan,
              description="Nhan su kien may cham cong Dahahi qua MQTT thay cho Timesoft.")


def auth(x_api_key: str | None = Header(default=None), api_key: str | None = Query(default=None)):
    if settings.api_token:
        given = x_api_key or api_key or ""
        if not secrets.compare_digest(given, settings.api_token):
            raise HTTPException(401, "Sai hoac thieu API key (header X-API-Key)")


def _iso(dt):
    return dt.replace(tzinfo=timezone.utc).isoformat() if dt else None


@app.get("/", include_in_schema=False)
def root():
    return RedirectResponse("/docs")


@app.get("/health")
def health():
    w = state.get("worker")
    with engine.connect() as c:
        pending = c.execute(select(func.count()).select_from(outbox).where(outbox.c.status == "pending")).scalar()
        total = c.execute(select(func.count()).select_from(events)).scalar()
    return {
        "ok": bool(w and w.connected),
        "mqtt_connected": bool(w and w.connected),
        "last_message_at": w.last_message_at.isoformat() if w and w.last_message_at else None,
        "stats": w.stats if w else None,
        "events_total": total,
        "outbox_pending": pending,
        "webhook_enabled": bool(settings.webhook_url),
        "commands_url": settings.command_url or None,
        "commands": state["commands"].stats if state.get("commands") else None,
    }


@app.get("/events", dependencies=[Depends(auth)])
def list_events(
    date_from: Date | None = Query(None, description="Tu ngay (gio may), YYYY-MM-DD"),
    date_to: Date | None = Query(None, description="Den ngay (gio may, bao gom), YYYY-MM-DD"),
    person_id: str | None = None,
    person: str | None = Query(None, description="Ten nguoi (tim gan dung)"),
    device_sn: str | None = None,
    since_id: int | None = Query(None, description="Chi lay event co id > since_id (dung de poll nhu hang doi)"),
    limit: int = Query(100, ge=1, le=1000),
    offset: int = Query(0, ge=0),
    order: str = Query("desc", pattern="^(asc|desc)$"),
):
    conds = []
    if date_from: conds.append(events.c.event_date >= date_from.isoformat())
    if date_to: conds.append(events.c.event_date <= date_to.isoformat())
    if person_id: conds.append(events.c.person_id == person_id)
    if person: conds.append(events.c.person_name.ilike(f"%{person}%"))
    if device_sn: conds.append(events.c.device_sn == device_sn)
    if since_id is not None: conds.append(events.c.id > since_id)
    if since_id is not None:
        order = "asc"
    sort = events.c.id.asc() if order == "asc" else events.c.id.desc()
    with engine.connect() as c:
        total = c.execute(select(func.count()).select_from(events).where(*conds)).scalar()
        rows = c.execute(select(events).where(*conds).order_by(sort).limit(limit).offset(offset)).all()
    items = [event_public(r) for r in rows]
    return {"total": total, "count": len(items), "items": items,
            "last_id": max((i["id"] for i in items), default=since_id)}


@app.get("/events/{event_id}", dependencies=[Depends(auth)])
def get_event(event_id: int, raw: bool = False):
    with engine.connect() as c:
        r = c.execute(select(events).where(events.c.id == event_id)).first()
    if not r:
        raise HTTPException(404, "Khong co event")
    out = event_public(r)
    if raw:
        import json
        out["raw"] = json.loads(r.raw_json)
    return out


@app.get("/events/{event_id}/image", dependencies=[Depends(auth)])
def get_event_image(event_id: int):
    with engine.connect() as c:
        p = c.execute(select(events.c.image_path).where(events.c.id == event_id)).scalar()
    if not p:
        raise HTTPException(404, "Event khong co anh")
    if p.startswith(("http://", "https://")):
        return RedirectResponse(p)
    full = (settings.image_dir / p).resolve()
    if settings.image_dir.resolve() not in full.parents or not full.is_file():
        raise HTTPException(404, "Khong tim thay file anh")
    return FileResponse(full)


@app.get("/devices/status", dependencies=[Depends(auth)])
def devices_status():
    now = utcnow()
    with engine.connect() as c:
        rows = c.execute(select(devices).order_by(devices.c.sn)).all()
    out = []
    for d in rows:
        silent = int((now - d.last_seen_at).total_seconds()) if d.last_seen_at else None
        connected = bool(d.online) and silent is not None and silent < settings.offline_alert_seconds
        out.append({
            "sn": d.sn, "name": d.name, "ip": d.ip,
            "status": "online" if connected else ("lost" if d.alerted else "offline"),
            "seconds_since_seen": silent, "alerted": bool(d.alerted),
            "last_seen_at": _iso(d.last_seen_at), "last_heartbeat_at": _iso(d.last_heartbeat_at),
            "last_online_at": _iso(d.last_online_at), "last_offline_at": _iso(d.last_offline_at),
        })
    return {"offline_alert_seconds": settings.offline_alert_seconds, "devices": out}


@app.get("/devices/{sn}/log", dependencies=[Depends(auth)])
def device_log(sn: str, limit: int = Query(50, ge=1, le=500)):
    with engine.connect() as c:
        rows = c.execute(select(device_status_log).where(device_status_log.c.sn == sn)
                         .order_by(device_status_log.c.id.desc()).limit(limit)).all()
    return [{"status": r.status, "detail": r.detail, "at": _iso(r.at)} for r in rows]


@app.get("/outbox", dependencies=[Depends(auth)])
def outbox_list(status: str = Query("pending", pattern="^(pending|done)$"), limit: int = Query(50, le=500)):
    with engine.connect() as c:
        rows = c.execute(select(outbox).where(outbox.c.status == status)
                         .order_by(outbox.c.id.desc()).limit(limit)).all()
    return [{"id": r.id, "kind": r.kind, "attempts": r.attempts, "last_error": r.last_error,
             "next_attempt_at": _iso(r.next_attempt_at), "created_at": _iso(r.created_at),
             "delivered_at": _iso(r.delivered_at)} for r in rows]
