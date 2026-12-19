"""Tac vu nen: theo doi mat ket noi thiet bi + day outbox sang webhook."""
from __future__ import annotations

import hashlib
import hmac
import logging
import threading
from datetime import timedelta, timezone

import httpx
from sqlalchemy import and_, insert, or_, select, update
from sqlalchemy.engine import Engine

from .config import settings
from .db import device_status_log, devices, outbox, utcnow
from .ingest import _enqueue

log = logging.getLogger("face.workers")


class _Loop(threading.Thread):
    interval = 5.0

    def __init__(self, engine: Engine):
        super().__init__(daemon=True, name=self.__class__.__name__)
        self.engine = engine
        self._halt = threading.Event()

    def stop(self):
        self._halt.set()

    def run(self):
        while not self._halt.is_set():
            try:
                self.tick()
            except Exception:
                log.exception("%s loi", self.name)
            self._halt.wait(self.interval)

    def tick(self):  # pragma: no cover
        raise NotImplementedError


class DeviceMonitor(_Loop):
    """Canh bao khi thiet bi khong gui gi (heartbeat/online/su kien) qua OFFLINE_ALERT_SECONDS."""
    interval = float(settings.monitor_interval)

    def tick(self):
        now = utcnow()
        limit = now - timedelta(seconds=settings.offline_alert_seconds)
        with self.engine.begin() as c:
            rows = c.execute(select(devices).where(and_(
                devices.c.alerted.is_(False),
                or_(devices.c.last_seen_at.is_(None), devices.c.last_seen_at < limit),
            ))).all()
            for d in rows:
                since = d.last_seen_at or d.last_offline_at or d.updated_at
                secs = int((now - since).total_seconds()) if since else None
                if since and since >= limit:
                    continue
                c.execute(update(devices).where(devices.c.sn == d.sn).values(alerted=True, online=False, updated_at=now))
                c.execute(insert(device_status_log).values(sn=d.sn, status="lost",
                                                           detail=f"khong co tin hieu {secs}s", at=now))
                log.warning("CANH BAO: thiet bi %s mat ket noi %ss (nguong %ss)", d.sn, secs,
                            settings.offline_alert_seconds)
                if settings.webhook_url:
                    _enqueue(c, "device.lost", {
                        "type": "device.lost", "device_sn": d.sn, "name": d.name, "ip": d.ip,
                        "silent_seconds": secs,
                        "last_seen_at": d.last_seen_at.replace(tzinfo=timezone.utc).isoformat() if d.last_seen_at else None,
                    })


class WebhookDispatcher(_Loop):
    """Day outbox sang WEBHOOK_URL, thu lai voi backoff tang dan (toi da 60 giay). Giu dung thu tu.

    Tran ngan vi hang doi giu thu tu: ban ghi dau hang loi (vd backend khoi dong lai khi deploy) chan ca hang.
    """
    interval = 2.0

    def __init__(self, engine: Engine):
        super().__init__(engine)
        self.http = httpx.Client(timeout=settings.webhook_timeout)

    def tick(self):
        if not settings.webhook_url:
            return
        now = utcnow()
        with self.engine.connect() as c:
            rows = c.execute(select(outbox).where(outbox.c.status == "pending")
                             .order_by(outbox.c.id).limit(50)).all()
        for r in rows:
            if r.next_attempt_at > now:
                break  # giu thu tu: ban ghi dau hang chua toi gio thu lai
            body = r.payload.encode("utf-8")
            headers = {"Content-Type": "application/json", "X-Event-Kind": r.kind, "X-Outbox-Id": str(r.id)}
            if settings.webhook_secret:
                sig = hmac.new(settings.webhook_secret.encode(), body, hashlib.sha256).hexdigest()
                headers["X-Signature"] = f"sha256={sig}"
            try:
                resp = self.http.post(settings.webhook_url, content=body, headers=headers)
                ok, err = 200 <= resp.status_code < 300, f"HTTP {resp.status_code}: {resp.text[:200]}"
            except httpx.HTTPError as e:
                ok, err = False, f"{type(e).__name__}: {e}"
            with self.engine.begin() as c:
                if ok:
                    c.execute(update(outbox).where(outbox.c.id == r.id).values(
                        status="done", attempts=r.attempts + 1, delivered_at=utcnow(), last_error=None))
                else:
                    delay = min(60, 5 * 2 ** min(r.attempts, 4))
                    c.execute(update(outbox).where(outbox.c.id == r.id).values(
                        attempts=r.attempts + 1, last_error=err,
                        next_attempt_at=utcnow() + timedelta(seconds=delay)))
            if not ok:
                log.warning("Webhook loi (outbox #%s, lan %s): %s - thu lai sau", r.id, r.attempts + 1, err)
                break
