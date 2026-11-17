"""Ket noi broker, nhan message tu may, luu va ACK."""
from __future__ import annotations

import json
import logging
import threading
from datetime import datetime, timezone

import paho.mqtt.client as mqtt
from sqlalchemy.engine import Engine

from .commands import AckWaiter
from .config import settings
from .ingest import handle_status, ingest_event

log = logging.getLogger("face.mqtt")


def build_ack(sn: str, record_id: str, operator: str = "RecPush") -> dict:
    """ACK cho ban ghi day len. May tra 'PushAck-Ack' code 200 tren mqtt/face/<sn>/Ack.

    PushAckType theo loai (thu tren may that 16/11/2026): "2" = RecPush (nhan dien), "1" = StrSnapPush (anh chup).
    ACK snap bang "2" may van tra ok nhung gui lai SnapID do moi ~1-2 giay, khong dung (37 nghin lan / 13 gio).
    """
    kieu = "1" if operator == "StrSnapPush" else "2"
    return {"operator": "PushAck", "info": {"facesluiceId": sn, "PushAckType": kieu, "SnapOrRecordID": record_id}}


class MqttWorker:
    def __init__(self, engine: Engine):
        self.engine = engine
        self.connected = False
        self.last_message_at: datetime | None = None
        self.stats = {"received": 0, "events_saved": 0, "duplicates": 0, "acks_sent": 0, "errors": 0}
        self._lock = threading.Lock()
        self.acks = AckWaiter()  # phan hoi cho lenh CRM (commands.CommandPoller)
        self._raw_dir = settings.raw_log_path
        if self._raw_dir:
            self._raw_dir.mkdir(parents=True, exist_ok=True)

        c = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id=settings.mqtt_client_id,
                        clean_session=False)  # broker giu message QoS1 khi service tam dung
        c.username_pw_set(settings.mqtt_user, settings.mqtt_pass)
        c.reconnect_delay_set(min_delay=1, max_delay=30)
        c.max_inflight_messages_set(50)
        c.on_connect = self._on_connect
        c.on_disconnect = self._on_disconnect
        c.on_message = self._on_message
        self.client = c

    # ------------------------------------------------------------ lifecycle
    def start(self) -> None:
        self.client.connect_async(settings.mqtt_host, settings.mqtt_port, keepalive=60)
        self.client.loop_start()

    def stop(self) -> None:
        self.client.disconnect()
        self.client.loop_stop()

    # ------------------------------------------------------------ callbacks
    def _on_connect(self, client, userdata, flags, reason_code, properties):
        if reason_code.is_failure:
            log.error("Ket noi broker that bai: %s", reason_code)
            return
        self.connected = True
        client.subscribe(settings.mqtt_topic, qos=1)
        log.info("Da ket noi %s:%s, subscribe %s", settings.mqtt_host, settings.mqtt_port, settings.mqtt_topic)

    def _on_disconnect(self, client, userdata, flags, reason_code, properties):
        self.connected = False
        log.warning("Mat ket noi broker (%s), tu ket noi lai...", reason_code)

    def _on_message(self, client, userdata, msg: mqtt.MQTTMessage):
        self.last_message_at = datetime.now(timezone.utc)
        self.stats["received"] += 1
        try:
            payload = json.loads(msg.payload.decode("utf-8"))
        except Exception:
            log.warning("Payload khong phai JSON tren %s (%d bytes)", msg.topic, len(msg.payload))
            self._raw(msg.topic, {"_invalid": True, "size": len(msg.payload)})
            return
        if not isinstance(payload, dict):
            return
        self._raw(msg.topic, payload)
        op = str(payload.get("operator") or "")
        parts = msg.topic.split("/")
        try:
            if op in ("Online", "Offline", "HeartBeat"):
                handle_status(self.engine, msg.topic, payload)
            elif len(parts) >= 4 and parts[3] == "Ack":
                if self.acks.deliver(payload):
                    return
                log.debug("May phan hoi %s: %s", op, payload.get("info"))
            elif len(parts) == 3 and parts[2] not in ("basic", "heartbeat"):
                return  # topic lenh cua chinh minh (mqtt/face/<sn>)
            elif op.endswith("Push"):
                res = ingest_event(self.engine, msg.topic, payload)
                self.stats["duplicates" if res.duplicate else "events_saved"] += 1
                if res.ack_id:
                    sn = str((payload.get("info") or {}).get("facesluiceId") or parts[2])
                    client.publish(f"mqtt/face/{sn}", json.dumps(build_ack(sn, res.ack_id, op)), qos=1)
                    self.stats["acks_sent"] += 1
                else:
                    log.warning("%s khong co RecordID -> khong ACK duoc", op)
            else:
                log.info("Message chua xu ly: topic=%s operator=%s", msg.topic, op)
        except Exception:
            # KHONG ACK -> may se gui lai sau ~15s, khong mat du lieu
            self.stats["errors"] += 1
            log.exception("Loi xu ly %s %s - khong ACK, cho may gui lai", msg.topic, op)

    # ------------------------------------------------------------ raw log
    def _raw(self, topic: str, payload: dict) -> None:
        """Ghi log tho (bo anh) theo ngay - phuc vu doi soat/khao sat."""
        if not self._raw_dir:
            return
        info = payload.get("info")
        if isinstance(info, dict) and isinstance(info.get("pic"), str):
            payload = {**payload, "info": {**info, "pic": f"<{len(info['pic'])} chars>"}}
        now = datetime.now().astimezone()
        line = json.dumps({"recv": now.isoformat(timespec="milliseconds"), "topic": topic, "payload": payload},
                          ensure_ascii=False)
        try:
            with self._lock, open(self._raw_dir / f"{now:%Y-%m-%d}.jsonl", "a", encoding="utf-8") as f:
                f.write(line + "\n")
        except OSError as e:
            log.warning("Khong ghi duoc raw log: %s", e)
