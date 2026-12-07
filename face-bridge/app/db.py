"""Schema + ket noi DB. Dung SQLAlchemy Core de doi SQLite -> Postgres chi bang DATABASE_URL."""
from __future__ import annotations

from datetime import datetime, timezone
from pathlib import Path

from sqlalchemy import (
    Boolean, Column, DateTime, Float, Index, Integer, MetaData, String, Table, Text,
    create_engine, event,
)
from sqlalchemy.engine import Engine

from .config import settings

metadata = MetaData()

# Moi ban ghi day len tu may (RecPush, va cac loai *Push khac neu co).
events = Table(
    "events", metadata,
    Column("id", Integer, primary_key=True, autoincrement=True),
    # Khoa chong trung: "<sn>:<operator>:<RecordID>:<time>" (hoac sn:op:person:time neu thieu RecordID).
    # Ban ghi luu truoc khi them <time> van dung dang cu "<sn>:<operator>:<RecordID>".
    Column("dedupe_key", String(200), nullable=False, unique=True),
    Column("device_sn", String(64), nullable=False),
    Column("event_type", String(64), nullable=False),        # operator, vd RecPush
    Column("record_id", String(64)),
    Column("person_id", String(64)),
    Column("person_name", String(255)),
    Column("custom_id", String(64)),
    Column("id_card", String(64)),
    Column("phone", String(64)),
    Column("person_type", String(16)),
    Column("verify_status", String(16)),
    Column("similarity", Float),
    Column("direction", String(16)),
    Column("open_door_way", String(16)),
    Column("rfid_card", String(64)),
    Column("event_time_local", String(19), nullable=False),  # 'YYYY-MM-DD HH:MM:SS' theo gio may
    Column("event_date", String(10), nullable=False),        # 'YYYY-MM-DD' theo gio may (de loc ngay)
    Column("event_ts_utc", DateTime, nullable=False),        # UTC (naive)
    Column("is_resend", Boolean, nullable=False, default=False),  # Sendintime == 0
    Column("image_path", String(500)),                       # tuong doi so voi IMAGE_DIR
    Column("raw_json", Text, nullable=False),                # payload goc (bo anh)
    Column("received_at", DateTime, nullable=False),         # UTC (naive)
)
Index("ix_events_date", events.c.event_date)
Index("ix_events_person", events.c.person_id)
Index("ix_events_device_ts", events.c.device_sn, events.c.event_ts_utc)
# Duplicate lookup by record id + device time (works for rows saved with either key format).
ix_events_device_record = Index("ix_events_device_record", events.c.device_sn, events.c.record_id)

devices = Table(
    "devices", metadata,
    Column("sn", String(64), primary_key=True),
    Column("name", String(128)),
    Column("ip", String(64)),
    Column("online", Boolean, nullable=False, default=False),
    Column("last_seen_at", DateTime),        # bat ky message nao tu may
    Column("last_heartbeat_at", DateTime),
    Column("last_online_at", DateTime),      # message operator=Online
    Column("last_offline_at", DateTime),     # message operator=Offline (Last Will)
    Column("alerted", Boolean, nullable=False, default=False),  # da canh bao mat ket noi
    Column("updated_at", DateTime),
)

device_status_log = Table(
    "device_status_log", metadata,
    Column("id", Integer, primary_key=True, autoincrement=True),
    Column("sn", String(64), nullable=False),
    Column("status", String(32), nullable=False),  # online | offline | lost | recovered
    Column("detail", Text),
    Column("at", DateTime, nullable=False),
)

# ISUP (Hikvision): people this bridge pushed to a terminal. employeeNo cannot contain '-', so events map back to
# the CRM code and the name (ACS events carry neither) through this table.
isup_persons = Table(
    "isup_persons", metadata,
    Column("sn", String(64), primary_key=True),
    Column("employee_no", String(32), primary_key=True),
    Column("custom_id", String(64)),
    Column("name", String(255)),
    Column("updated_at", DateTime, nullable=False),
)

# Hang doi day sang he thong noi bo (transactional outbox).
outbox = Table(
    "outbox", metadata,
    Column("id", Integer, primary_key=True, autoincrement=True),
    Column("kind", String(64), nullable=False),        # attendance.recognized | device.lost | device.recovered
    Column("payload", Text, nullable=False),
    Column("status", String(16), nullable=False, default="pending"),  # pending | done
    Column("attempts", Integer, nullable=False, default=0),
    Column("next_attempt_at", DateTime, nullable=False),
    Column("last_error", Text),
    Column("created_at", DateTime, nullable=False),
    Column("delivered_at", DateTime),
)
Index("ix_outbox_pending", outbox.c.status, outbox.c.next_attempt_at)


def utcnow() -> datetime:
    """UTC naive (cung kieu luu trong DB, chay duoc ca SQLite lan Postgres)."""
    return datetime.now(timezone.utc).replace(tzinfo=None)


def make_engine(url: str | None = None) -> Engine:
    url = url or settings.database_url
    kwargs = {"future": True, "pool_pre_ping": True}
    if url.startswith("sqlite"):
        db_path = url.split("///", 1)[-1]
        if db_path and db_path != ":memory:":
            Path(db_path).parent.mkdir(parents=True, exist_ok=True)
        kwargs["connect_args"] = {"check_same_thread": False, "timeout": 30}
    eng = create_engine(url, **kwargs)
    if url.startswith("sqlite"):
        @event.listens_for(eng, "connect")
        def _pragmas(dbapi_conn, _):
            cur = dbapi_conn.cursor()
            cur.execute("PRAGMA journal_mode=WAL")
            cur.execute("PRAGMA synchronous=NORMAL")
            cur.execute("PRAGMA busy_timeout=30000")
            cur.close()
    metadata.create_all(eng)
    ix_events_device_record.create(eng, checkfirst=True)  # create_all skips indexes of tables that already exist
    return eng
