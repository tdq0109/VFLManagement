"""MQTT sniffer: ghi moi message tho ra JSONL de khao sat payload cua may cham cong.

Chay:  python sniffer/sniffer.py            (doc cau hinh tu .env o thu muc goc)
File:  data/raw/YYYY-MM-DD.jsonl  (moi dong 1 message)

Moi dong gom:
  recv_utc, recv_local   thoi diem sniffer nhan duoc
  topic, qos, retain, mid, dup
  size                   so byte payload
  payload_text           payload dang UTF-8 (neu giai ma duoc), nguyen van
  payload_b64            payload dang base64 (chi khi KHONG phai UTF-8)
  json_ok                payload co parse duoc JSON khong
"""
from __future__ import annotations

import base64
import json
import os
import signal
import sys
import threading
from datetime import datetime, timezone
from pathlib import Path

import paho.mqtt.client as mqtt
from dotenv import load_dotenv

ROOT = Path(__file__).resolve().parent.parent
load_dotenv(ROOT / ".env")

HOST = os.getenv("MQTT_HOST", "127.0.0.1")
PORT = int(os.getenv("MQTT_PORT", "1883"))
USER = os.getenv("MQTT_USER")
PASS = os.getenv("MQTT_PASS")
TOPICS = [t.strip() for t in os.getenv("SNIFF_TOPICS", "mqtt/face/#").split(",") if t.strip()]
OUT_DIR = Path(os.getenv("SNIFF_DIR", ROOT / "data" / "raw"))
OUT_DIR.mkdir(parents=True, exist_ok=True)

_lock = threading.Lock()
_count = 0

# Tu ACK cac ban ghi day len (may cho ACK ~15s roi gui lai, va xep hang cac ban ghi sau).
# Dinh dang da xac nhan bang thuc nghiem 2026-11-12 (may tra loi PushAck-Ack code 200).
AUTO_ACK = os.getenv("SNIFF_AUTO_ACK", "0") == "1"


def _maybe_ack(client, topic: str, text: str) -> None:
    parts = topic.split("/")
    if len(parts) < 4 or parts[0] != "mqtt" or parts[1] != "face" or parts[3] == "Ack":
        return
    try:
        p = json.loads(text)
    except Exception:
        return
    info = p.get("info") if isinstance(p.get("info"), dict) else {}
    op = p.get("operator", "")
    sn = info.get("facesluiceId") or parts[2]
    rid = info.get("RecordID") or info.get("SnapID") or info.get("SnapOrRecordID")
    if not op.endswith("Push") or not rid:
        return
    ack = {"operator": "PushAck", "info": {"facesluiceId": sn, "PushAckType": "2", "SnapOrRecordID": rid}}
    client.publish(f"mqtt/face/{sn}", json.dumps(ack), qos=1)
    print(f"   ACK -> {op} id={rid}", flush=True)


def _write(rec: dict) -> Path:
    path = OUT_DIR / f"{datetime.now().strftime('%Y-%m-%d')}.jsonl"
    line = json.dumps(rec, ensure_ascii=False)
    with _lock, open(path, "a", encoding="utf-8") as f:
        f.write(line + "\n")
    return path


def _summary(text: str | None) -> str:
    """Tom tat ngan de in ra console (khong in ca anh base64)."""
    if text is None:
        return "<binary>"
    try:
        obj = json.loads(text)
    except Exception:
        return repr(text[:120])
    if isinstance(obj, dict):
        parts = []
        for k, v in obj.items():
            if isinstance(v, dict):
                parts.append(f"{k}{{{','.join(list(v.keys())[:12])}}}")
            else:
                s = str(v)
                parts.append(f"{k}={s[:40]}{'...' if len(s) > 40 else ''}")
        return " ".join(parts)[:300]
    return str(obj)[:200]


def on_connect(client, userdata, flags, reason_code, properties):
    if reason_code.is_failure:
        print(f"[!] Ket noi that bai: {reason_code}", flush=True)
        return
    for t in TOPICS:
        client.subscribe(t, qos=1)
    print(f"[+] Da ket noi {HOST}:{PORT}, subscribe {TOPICS} -> {OUT_DIR}", flush=True)


def on_disconnect(client, userdata, flags, reason_code, properties):
    print(f"[-] Mat ket noi broker ({reason_code}), dang thu lai...", flush=True)


def on_message(client, userdata, msg: mqtt.MQTTMessage):
    global _count
    now_utc = datetime.now(timezone.utc)
    raw = msg.payload
    rec = {
        "recv_utc": now_utc.isoformat(timespec="milliseconds"),
        "recv_local": now_utc.astimezone().isoformat(timespec="milliseconds"),
        "topic": msg.topic,
        "qos": msg.qos,
        "retain": bool(msg.retain),
        "mid": msg.mid,
        "dup": bool(getattr(msg, "dup", False)),
        "size": len(raw),
    }
    try:
        text = raw.decode("utf-8")
        rec["payload_text"] = text
        try:
            json.loads(text)
            rec["json_ok"] = True
        except Exception:
            rec["json_ok"] = False
    except UnicodeDecodeError:
        text = None
        rec["payload_b64"] = base64.b64encode(raw).decode("ascii")
        rec["json_ok"] = False
    _write(rec)
    _count += 1
    if AUTO_ACK and text is not None:
        _maybe_ack(client, msg.topic, text)
    print(f"#{_count} {rec['recv_local'][11:23]} {msg.topic} ({len(raw)}B) {_summary(text)}", flush=True)


def main() -> int:
    if not USER or not PASS:
        print("Thieu MQTT_USER / MQTT_PASS trong .env", file=sys.stderr)
        return 2
    client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id="face-sniffer", clean_session=True)
    client.username_pw_set(USER, PASS)
    client.on_connect = on_connect
    client.on_disconnect = on_disconnect
    client.on_message = on_message
    client.reconnect_delay_set(min_delay=1, max_delay=30)

    signal.signal(signal.SIGINT, lambda *_: client.disconnect())
    client.connect_async(HOST, PORT, keepalive=60)
    client.loop_forever(retry_first_connection=True)
    print(f"Dung sniffer. Tong {_count} message.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
