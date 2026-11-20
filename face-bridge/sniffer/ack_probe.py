"""Thu tung mau ACK cho RecPush. Dung o mau dau tien lam may ngung gui lai.

Cach thu: cho may gui RecPush (RecordID=X) -> gui 1 mau ACK len mqtt/face/<SN>
-> neu trong WAIT giay may gui lai dung RecordID X thi mau do SAI, sang mau tiep.
Moi message (ke ca phan hoi la cua may) duoc ghi vao data/ack-probe.jsonl.
"""
from __future__ import annotations

import json
import os
import queue
import sys
import time
from datetime import datetime
from pathlib import Path

import paho.mqtt.client as mqtt
from dotenv import load_dotenv

ROOT = Path(__file__).resolve().parent.parent
load_dotenv(ROOT / ".env")
SN = os.getenv("DEVICE_SN", "2568049")
CMD_TOPIC = f"mqtt/face/{SN}"
WAIT = 22  # may gui lai sau ~16s

CANDIDATES = [
    ("PushAck+SnapOrRecordID", lambda rid: {"operator": "PushAck", "info": {"facesluiceId": SN, "PushAckType": "2", "SnapOrRecordID": rid}}),
    ("PushAck+RecordID",       lambda rid: {"operator": "PushAck", "info": {"facesluiceId": SN, "RecordID": rid}}),
    ("RecPushAck+RecordID",    lambda rid: {"operator": "RecPushAck", "info": {"facesluiceId": SN, "RecordID": rid}}),
    ("RecPush-Ack+RecordID",   lambda rid: {"operator": "RecPush-Ack", "info": {"facesluiceId": SN, "RecordID": rid}}),
    ("RecPush+result",         lambda rid: {"operator": "RecPush", "info": {"facesluiceId": SN, "RecordID": rid, "result": "ok"}, "code": "200"}),
    ("Ack+RecordID",           lambda rid: {"operator": "Ack", "info": {"facesluiceId": SN, "RecordID": rid}}),
]

LOG = ROOT / "data" / "ack-probe.jsonl"
q: "queue.Queue[tuple[str, dict]]" = queue.Queue()


def log(kind, **kw):
    rec = {"ts": datetime.now().isoformat(timespec="milliseconds"), "kind": kind, **kw}
    with open(LOG, "a", encoding="utf-8") as f:
        f.write(json.dumps(rec, ensure_ascii=False) + "\n")


def on_message(c, u, msg):
    try:
        p = json.loads(msg.payload.decode("utf-8"))
    except Exception:
        p = {"_raw": msg.payload[:300].decode("utf-8", "replace")}
    op = p.get("operator")
    if op in ("HeartBeat", "Online"):
        return
    if msg.topic == CMD_TOPIC:   # chinh minh gui
        return
    info = p.get("info", {}) if isinstance(p.get("info"), dict) else {}
    slim = {k: v for k, v in info.items() if k != "pic"}
    log("recv", topic=msg.topic, operator=op, info=slim, extra={k: v for k, v in p.items() if k not in ("operator", "info")})
    print(f"  <- {datetime.now():%H:%M:%S} {msg.topic} {op} RecordID={info.get('RecordID')} Sendintime={info.get('Sendintime')}"
          + ("" if op == "RecPush" else f" {json.dumps(p, ensure_ascii=False)[:300]}"), flush=True)
    q.put((msg.topic, p))


def next_rec(timeout):
    end = time.time() + timeout
    while time.time() < end:
        try:
            topic, p = q.get(timeout=max(0.1, end - time.time()))
        except queue.Empty:
            return None
        if p.get("operator") == "RecPush":
            return p["info"].get("RecordID")
    return None


def main():
    c = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id="face-ack-probe")
    c.username_pw_set(os.getenv("MQTT_USER"), os.getenv("MQTT_PASS"))
    c.on_message = on_message
    c.connect(os.getenv("MQTT_HOST", "127.0.0.1"), int(os.getenv("MQTT_PORT", "1883")), 60)
    c.subscribe("#", qos=1)
    c.loop_start()

    print("Cho RecPush tu may...", flush=True)
    rid = next_rec(60)
    if rid is None:
        print("Khong co RecPush trong 60s (co the hang doi da trong).")
        return 1
    for name, build in CANDIDATES:
        ack = build(rid)
        c.publish(CMD_TOPIC, json.dumps(ack, ensure_ascii=False), qos=1).wait_for_publish(5)
        log("sent", candidate=name, payload=ack)
        print(f"-> {datetime.now():%H:%M:%S} thu [{name}] cho RecordID={rid}: {json.dumps(ack)}", flush=True)
        again = next_rec(WAIT)
        if again is None:
            print(f"*** KHONG gui lai trong {WAIT}s -> mau [{name}] co ve DUNG ***")
            log("result", candidate=name, record=rid, ok=True)
            break
        if again != rid:
            print(f"*** May chuyen sang RecordID={again} -> mau [{name}] DUNG ***")
            log("result", candidate=name, record=rid, ok=True, next=again)
            # ACK luon ban ghi moi de khong de lai hang doi
            c.publish(CMD_TOPIC, json.dumps(build(again)), qos=1).wait_for_publish(5)
            break
        print(f"    may gui lai RecordID={again} -> [{name}] sai")
        log("result", candidate=name, record=rid, ok=False)
    else:
        print("Khong mau nao dung.")
    time.sleep(3)
    c.loop_stop(); c.disconnect()
    return 0


if __name__ == "__main__":
    sys.exit(main())
