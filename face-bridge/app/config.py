"""Cau hinh doc tu bien moi truong / file .env (khong viet cung trong code)."""
from __future__ import annotations

import os
import re
from dataclasses import dataclass, field
from datetime import timedelta, timezone
from pathlib import Path

from dotenv import load_dotenv

ROOT = Path(__file__).resolve().parent.parent
load_dotenv(ROOT / ".env")


def _tz(value: str) -> timezone:
    m = re.fullmatch(r"([+-])(\d{2}):?(\d{2})", value.strip())
    if not m:
        raise ValueError(f"DEVICE_TZ khong hop le: {value!r} (vd +07:00)")
    sign = 1 if m.group(1) == "+" else -1
    return timezone(sign * timedelta(hours=int(m.group(2)), minutes=int(m.group(3))))


def _resolve(p: str) -> Path:
    path = Path(p)
    return path if path.is_absolute() else ROOT / path


@dataclass(frozen=True)
class Settings:
    mqtt_host: str = os.getenv("MQTT_HOST", "127.0.0.1")
    mqtt_port: int = int(os.getenv("MQTT_PORT", "1883"))
    mqtt_user: str = os.getenv("MQTT_USER", "")
    mqtt_pass: str = os.getenv("MQTT_PASS", "")
    mqtt_client_id: str = os.getenv("MQTT_CLIENT_ID", "face-bridge")
    mqtt_topic: str = os.getenv("MQTT_TOPIC", "mqtt/face/#")

    device_tz: timezone = field(default_factory=lambda: _tz(os.getenv("DEVICE_TZ", "+07:00")))
    database_url: str = os.getenv("DATABASE_URL", f"sqlite:///{(ROOT / 'data' / 'face_bridge.db').as_posix()}")
    image_dir: Path = field(default_factory=lambda: _resolve(os.getenv("IMAGE_DIR", "data/images")))
    # jpeg = doi BMP sang JPEG (nho hon ~5 lan); original = giu nguyen bytes may gui
    image_format: str = os.getenv("IMAGE_FORMAT", "jpeg").lower()
    raw_log_dir: str = os.getenv("RAW_LOG_DIR", "data/mqtt-log")  # rong = tat ghi log tho

    api_token: str = os.getenv("API_TOKEN", "")
    webhook_url: str = os.getenv("WEBHOOK_URL", "")
    webhook_secret: str = os.getenv("WEBHOOK_SECRET", "")
    webhook_timeout: float = float(os.getenv("WEBHOOK_TIMEOUT", "10"))

    # V61: lay lenh dang ky khuon mat tu CRM. Rong = suy tu WEBHOOK_URL (.../su-kien -> .../lenh); "off" = tat.
    command_url_env: str = os.getenv("COMMAND_URL", "")
    command_poll_seconds: float = float(os.getenv("COMMAND_POLL_SECONDS", "5"))
    command_gap_seconds: float = float(os.getenv("COMMAND_GAP_SECONDS", "2"))
    command_ack_timeout: float = float(os.getenv("COMMAND_ACK_TIMEOUT", "20"))
    # CaptureFace on MQTT devices: how long to wait for the device to send a picture of the person's face.
    capture_seconds: int = int(os.getenv("CAPTURE_SECONDS", "60"))

    offline_alert_seconds: int = int(os.getenv("OFFLINE_ALERT_SECONDS", "180"))
    monitor_interval: int = int(os.getenv("MONITOR_INTERVAL", "20"))
    # Bao CRM "may con song" (device.online): ngay khi may Online / lan dau thay sau khi bridge khoi dong,
    # sau do toi da 1 lan moi DEVICE_SEEN_SECONDS theo heartbeat. 0 = tat.
    device_seen_seconds: int = int(os.getenv("DEVICE_SEEN_SECONDS", "300"))

    # mqtt = Dahahi (MQTT broker); isup = Hikvision access-control terminals connecting over ISUP 5.0.
    device_protocol: str = os.getenv("DEVICE_PROTOCOL", "mqtt").lower()
    isup_sdk_dir: str = os.getenv("ISUP_SDK_DIR", "/opt/isup-sdk")
    isup_key: str = os.getenv("ISUP_KEY", "")                       # = "key" in the terminal's ISUP settings
    isup_listen_ip: str = os.getenv("ISUP_LISTEN_IP", "0.0.0.0")
    isup_public_host: str = os.getenv("ISUP_PUBLIC_HOST", "")       # IP or domain the terminal reaches this server on
    isup_cms_port: int = int(os.getenv("ISUP_CMS_PORT", "7660"))
    isup_alarm_port: int = int(os.getenv("ISUP_ALARM_PORT", "7663"))
    isup_ss_port: int = int(os.getenv("ISUP_SS_PORT", "6120"))      # picture upload; events wait for it
    isup_photo_port: int = int(os.getenv("ISUP_PHOTO_PORT", "7680"))
    isup_photo_base_url: str = os.getenv("ISUP_PHOTO_BASE_URL", "")  # e.g. http://<public host>:7680
    # After (re)connecting the terminal re-sends its stored events; older ones are dropped, not sent to CRM.
    isup_backlog_max_hours: int = int(os.getenv("ISUP_BACKLOG_MAX_HOURS", "24"))
    # CaptureFace: how long the terminal's capture screen waits for the person.
    isup_capture_seconds: int = int(os.getenv("ISUP_CAPTURE_SECONDS", "60"))

    @property
    def command_url(self) -> str:
        v = self.command_url_env.strip().rstrip("/")
        if v.lower() == "off":
            return ""
        if v:
            return v
        w = self.webhook_url.strip().rstrip("/")
        return w[: -len("/su-kien")] + "/lenh" if w.endswith("/su-kien") else ""

    @property
    def raw_log_path(self) -> Path | None:
        return _resolve(self.raw_log_dir) if self.raw_log_dir else None


settings = Settings()
