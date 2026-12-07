"""Test service voi payload mo phong dung dinh dang may that (samples/RecPush.json).

Chay:  python -m unittest discover -s tests -v
"""
import base64
import hashlib
import hmac
import io
import json
import os
import tempfile
import threading
import unittest
from datetime import timedelta
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

TMP = Path(tempfile.mkdtemp(prefix="facebridge-test-"))
_hook_port = 18765
os.environ.update({
    "DATABASE_URL": f"sqlite:///{(TMP / 'test.db').as_posix()}",
    "IMAGE_DIR": str(TMP / "images"),
    "RAW_LOG_DIR": "",
    "DEVICE_TZ": "+07:00",
    "API_TOKEN": "test-token",
    "WEBHOOK_URL": f"http://127.0.0.1:{_hook_port}/hook",
    "WEBHOOK_SECRET": "s3cret",
    "OFFLINE_ALERT_SECONDS": "180",
    "CAPTURE_SECONDS": "3",
    "COMMAND_GAP_SECONDS": "0",
})

from PIL import Image  # noqa: E402
from sqlalchemy import select, update  # noqa: E402

from app import ingest  # noqa: E402
from app.db import devices, events, outbox, utcnow  # noqa: E402
from app.main import app, engine  # noqa: E402
from app.commands import AckWaiter, CommandPoller, find_capture_photo  # noqa: E402
from app.mqtt_worker import build_ack  # noqa: E402
from app.workers import DeviceMonitor, WebhookDispatcher  # noqa: E402

SN = "2568049"


def bmp_data_uri() -> str:
    """Anh giong may that: BMP 120x160 24-bit nhung dan nhan image/jpeg."""
    buf = io.BytesIO()
    Image.new("RGB", (120, 160), (200, 120, 60)).save(buf, "BMP")
    return "data:image/jpeg;base64," + base64.b64encode(buf.getvalue()).decode()


def recpush(record_id="21463", time="2026-11-12 00:02:29", sendintime=1, person="711"):
    return {"operator": "RecPush", "info": {
        "customId": " ", "personId": person, "RecordID": record_id, "VerifyStatus": "1",
        "PersonType": "0", "similarity1": "91.000000", "similarity2": "0.000000",
        "Sendintime": sendintime, "direction": "entr", "otype": "1",
        "persionName": "Nguyen Van A", "personName": "Nguyen Van A", "facesluiceId": SN,
        "facesluiceName": "Face1", "idCard": "null", "telnum": " ", "time": time,
        "PushType": "0", "OpendoorWay": "0", "cardNum2": "1", "RFIDCard": "0",
        "szQrCodeData": "", "dwFileIndex": "9", "dwFilePos": "222298112", "pic": bmp_data_uri()}}


class T1Ingest(unittest.TestCase):
    def test_sample_file_matches_format(self):
        s = json.loads((Path(__file__).parent.parent / "samples" / "RecPush.json").read_text("utf-8"))
        self.assertEqual(s["topic"], f"mqtt/face/{SN}/Rec")
        self.assertEqual(set(recpush()["info"]) - {"pic"}, set(s["payload"]["info"]) - {"pic"})

    def test_save_parse_and_dedupe(self):
        r1 = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush())
        self.assertFalse(r1.duplicate)
        self.assertEqual(r1.ack_id, "21463")
        with engine.connect() as c:
            ev = c.execute(select(events).where(events.c.id == r1.event_id)).first()
        self.assertEqual(ev.event_time_local, "2026-11-12 00:02:29")
        self.assertEqual(ev.event_date, "2026-11-12")
        self.assertEqual(ev.event_ts_utc.isoformat(), "2026-11-11T17:02:29")  # +07 -> UTC
        self.assertEqual(ev.person_name, "Nguyen Van A")
        self.assertIsNone(ev.id_card)        # "null" -> None
        self.assertIsNone(ev.custom_id)      # " " -> None
        self.assertIsNone(ev.rfid_card)      # "0" -> None
        self.assertAlmostEqual(ev.similarity, 91.0)
        self.assertFalse(ev.is_resend)
        self.assertNotIn("data:image", ev.raw_json)
        img = Path(os.environ["IMAGE_DIR"]) / ev.image_path
        self.assertTrue(img.name.endswith(".jpg"))
        self.assertEqual(img.read_bytes()[:3], b"\xff\xd8\xff")   # BMP -> JPEG that su
        # may gui lai cung RecordID (Sendintime=0) -> khong tao ban moi, van ACK
        r2 = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush(sendintime=0))
        self.assertTrue(r2.duplicate)
        self.assertEqual(r2.ack_id, "21463")
        self.assertEqual(r2.event_id, r1.event_id)

    def test_record_id_reused_after_device_reset_is_kept(self):
        """Device counter restarted: same RecordID at another time is a new scan, not a duplicate."""
        old = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush("50001", "2026-11-20 07:00:00"))
        new = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush("50001", "2026-12-06 07:30:00"))
        self.assertFalse(new.duplicate)
        self.assertNotEqual(new.event_id, old.event_id)
        # the device re-sending the new record (Sendintime=0) is still a duplicate
        again = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush("50001", "2026-12-06 07:30:00", 0))
        self.assertTrue(again.duplicate)
        self.assertEqual(again.event_id, new.event_id)

    def test_row_saved_with_old_key_is_still_a_duplicate(self):
        r = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush("50010", "2026-11-21 08:00:00"))
        with engine.begin() as c:  # as stored before the device time joined the key
            c.execute(update(events).where(events.c.id == r.event_id).values(dedupe_key=f"{SN}:RecPush:50010"))
        again = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush("50010", "2026-11-21 08:00:00", 0))
        self.assertTrue(again.duplicate)
        self.assertEqual(again.event_id, r.event_id)

    def test_resend_flag_and_fallback_key(self):
        r = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush("21470", "2026-11-12 08:00:00", 0))
        with engine.connect() as c:
            self.assertTrue(c.execute(select(events.c.is_resend).where(events.c.id == r.event_id)).scalar())
        p = recpush(None, "2026-11-12 09:00:00")
        del p["info"]["RecordID"]
        a = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", p)
        b = ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", p)
        self.assertIsNone(a.ack_id)
        self.assertTrue(b.duplicate)

    def test_ack_format(self):
        self.assertEqual(build_ack(SN, "21465"), {"operator": "PushAck", "info": {
            "facesluiceId": SN, "PushAckType": "2", "SnapOrRecordID": "21465"}})
        self.assertEqual(build_ack(SN, "18795", "StrSnapPush")["info"]["PushAckType"], "1")
        self.assertEqual(build_ack(SN, "21465", "RecPush")["info"]["PushAckType"], "2")


class T2Devices(unittest.TestCase):
    def test_online_lost_recovered(self):
        sn = "DEV-T2"
        ingest.handle_status(engine, "mqtt/face/basic", {"operator": "Online", "info": {
            "facesluiceId": sn, "ip": "192.168.1.232", "facesname": "Face1", "time": "2026-11-12 00:00:27"}})
        mon = DeviceMonitor(engine)
        mon.tick()
        with engine.connect() as c:
            self.assertFalse(c.execute(select(devices.c.alerted).where(devices.c.sn == sn)).scalar())
        # gia lap im lang 4 phut
        with engine.begin() as c:
            c.execute(update(devices).where(devices.c.sn == sn).values(last_seen_at=utcnow() - timedelta(minutes=4)))
        mon.tick()
        with engine.connect() as c:
            d = c.execute(select(devices).where(devices.c.sn == sn)).first()
            kinds = [r.kind for r in c.execute(select(outbox.c.kind).where(outbox.c.payload.like(f"%{sn}%")))]
        self.assertTrue(d.alerted)
        self.assertFalse(d.online)
        self.assertIn("device.lost", kinds)
        mon.tick()  # khong canh bao lap
        ingest.handle_status(engine, "mqtt/face/heartbeat", {"operator": "HeartBeat", "info": {"facesluiceId": sn}})
        with engine.connect() as c:
            d = c.execute(select(devices).where(devices.c.sn == sn)).first()
            kinds = [r.kind for r in c.execute(select(outbox.c.kind).where(outbox.c.payload.like(f"%{sn}%")))]
        self.assertFalse(d.alerted)
        self.assertTrue(d.online)
        self.assertEqual(kinds.count("device.lost"), 1)
        self.assertIn("device.recovered", kinds)


class T2bDeviceOnline(unittest.TestCase):
    """CRM chi biet may dang ket noi qua webhook -> bridge bao device.online (heartbeat thi thua dan)."""

    def _kinds(self, sn):
        with engine.connect() as c:
            return [r.kind for r in c.execute(select(outbox.c.kind).where(outbox.c.payload.like(f'%"{sn}"%')))]

    def test_heartbeat_dau_tien_bao_ngay_sau_do_thua(self):
        sn = "DEV-HB"
        hb = {"operator": "HeartBeat", "info": {"facesluiceId": sn}}
        ingest.handle_status(engine, "mqtt/face/heartbeat", hb)
        ingest.handle_status(engine, "mqtt/face/heartbeat", hb)
        self.assertEqual(self._kinds(sn).count("device.online"), 1)
        # qua DEVICE_SEEN_SECONDS -> bao lai
        ingest._lan_bao_cuoi[sn] = utcnow() - timedelta(seconds=ingest.settings.device_seen_seconds + 1)
        ingest.handle_status(engine, "mqtt/face/heartbeat", hb)
        self.assertEqual(self._kinds(sn).count("device.online"), 2)

    def test_online_luon_bao_kem_ip(self):
        sn = "DEV-ON"
        info = {"facesluiceId": sn, "ip": "", "wifiIp": "192.168.1.183", "facesname": "Face1"}
        ingest.handle_status(engine, "mqtt/face/basic", {"operator": "Online", "info": info})
        ingest.handle_status(engine, "mqtt/face/basic", {"operator": "Online", "info": info})
        self.assertEqual(self._kinds(sn).count("device.online"), 2)
        with engine.connect() as c:
            p = json.loads(c.execute(select(outbox.c.payload).where(outbox.c.kind == "device.online")
                                     .where(outbox.c.payload.like(f'%"{sn}"%'))).first().payload)
        self.assertEqual(p["ip"], "192.168.1.183")
        self.assertEqual(p["device_sn"], sn)

    def test_phuc_hoi_khong_bao_trung(self):
        sn = "DEV-RC"
        ingest.handle_status(engine, "mqtt/face/heartbeat", {"operator": "HeartBeat", "info": {"facesluiceId": sn}})
        with engine.begin() as c:
            c.execute(update(devices).where(devices.c.sn == sn).values(alerted=True, online=False))
        ingest._lan_bao_cuoi.pop(sn, None)
        ingest.handle_status(engine, "mqtt/face/heartbeat", {"operator": "HeartBeat", "info": {"facesluiceId": sn}})
        kinds = self._kinds(sn)
        self.assertEqual(kinds.count("device.recovered"), 1)
        self.assertEqual(kinds.count("device.online"), 1)


class _Hook(BaseHTTPRequestHandler):
    received = []
    fail_first = True

    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        if _Hook.fail_first:
            _Hook.fail_first = False
            self.send_response(503); self.end_headers(); return
        _Hook.received.append((dict(self.headers), body))
        self.send_response(200); self.end_headers()

    def log_message(self, *a):
        pass


class T3Webhook(unittest.TestCase):
    def test_delivery_retry_and_signature(self):
        srv = HTTPServer(("127.0.0.1", _hook_port), _Hook)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        try:
            ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush("30001", "2026-11-12 10:00:00"))
            d = WebhookDispatcher(engine)
            d.tick()                                   # lan 1: 503 -> hen thu lai
            with engine.begin() as c:                  # tua nhanh thoi gian cho
                c.execute(update(outbox).values(next_attempt_at=utcnow()))
            for _ in range(5):
                d.tick()
            with engine.connect() as c:
                left = c.execute(select(outbox).where(outbox.c.status == "pending")).all()
            self.assertEqual(left, [])
            bodies = [json.loads(b) for _, b in _Hook.received]
            rec = [b for b in bodies if b["type"] == "attendance.recognized" and b["event"]["record_id"] == "30001"]
            self.assertEqual(len(rec), 1)
            self.assertEqual(rec[0]["event"]["event_time"], "2026-11-12T10:00:00+07:00")
            h, b = _Hook.received[0]
            exp = "sha256=" + hmac.new(b"s3cret", b, hashlib.sha256).hexdigest()
            self.assertEqual(h["X-Signature"], exp)
        finally:
            srv.shutdown()


class T4Api(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        from fastapi.testclient import TestClient
        cls.c = TestClient(app)  # khong dung 'with' -> khong khoi dong MQTT
        cls.h = {"X-API-Key": "test-token"}
        ingest.ingest_event(engine, f"mqtt/face/{SN}/Rec", recpush("40001", "2026-11-10 07:59:00", person="900"))

    def test_auth(self):
        self.assertEqual(self.c.get("/events").status_code, 401)

    def test_filters(self):
        r = self.c.get("/events", params={"date_from": "2026-11-10", "date_to": "2026-11-10"}, headers=self.h).json()
        self.assertEqual([i["record_id"] for i in r["items"]], ["40001"])
        r = self.c.get("/events", params={"person_id": "900"}, headers=self.h).json()
        self.assertEqual(r["total"], 1)
        r = self.c.get("/events", params={"person": "van a"}, headers=self.h).json()
        self.assertGreaterEqual(r["total"], 1)
        r = self.c.get("/events", params={"since_id": 0, "limit": 2}, headers=self.h).json()
        self.assertEqual([i["id"] for i in r["items"]], sorted(i["id"] for i in r["items"]))

    def test_image_and_status(self):
        ev = self.c.get("/events", params={"person_id": "900"}, headers=self.h).json()["items"][0]
        img = self.c.get(ev["image_url"], headers=self.h)
        self.assertEqual(img.status_code, 200)
        self.assertEqual(img.headers["content-type"], "image/jpeg")
        st = self.c.get("/devices/status", headers=self.h).json()
        self.assertIn(SN, [d["sn"] for d in st["devices"]])


SN_CAP = "2568014"


def jpeg_data_uri(color) -> str:
    buf = io.BytesIO()
    Image.new("RGB", (120, 160), color).save(buf, "JPEG")
    return "data:image/jpeg;base64," + base64.b64encode(buf.getvalue()).decode()


def snap(snap_id, color=(10, 20, 30)):
    return {"operator": "StrSnapPush", "info": {"SnapID": snap_id, "facesluiceId": SN_CAP, "direction": "entr",
                                                "time": "2026-12-06 19:19:37", "pic": jpeg_data_uri(color)}}


class _FakeDevice:
    """MqttWorker stand-in: answers each published command from a queue of (code, info) replies."""

    def __init__(self, replies):
        self.connected, self.acks, self.replies, self.sent = True, AckWaiter(), list(replies), []
        self.client = self

    def publish(self, topic, payload, qos=0):
        msg = json.loads(payload)
        self.sent.append(msg)
        code, info = self.replies.pop(0)
        self.acks.deliver({"messageId": msg["messageId"], "operator": msg["operator"] + "-Ack", "code": code,
                           "info": info})


class T5CaptureOnDevice(unittest.TestCase):
    """CaptureFace on an MQTT device: the photo is the device's own stranger snapshot."""

    def test_find_photo_snapshot_or_own_recognition(self):
        since = utcnow()  # events of the other tests on this device are older
        sid =ingest.ingest_event(engine, f"mqtt/face/{SN_CAP}/Snap", snap("50001")).event_id
        other = recpush("50002", person="901")
        other["info"].update(facesluiceId=SN_CAP, customId="CUS-OTHER")
        ingest.ingest_event(engine, f"mqtt/face/{SN_CAP}/Rec", other)
        found = find_capture_photo(engine, SN_CAP, "CUS-1", since)
        self.assertEqual(found[0], sid)
        self.assertEqual(found[1][:3], b"\xff\xd8\xff")
        self.assertIsNone(find_capture_photo(engine, SN_CAP, "CUS-1", since, sid))  # someone else's recognition
        own = recpush("50003", person="902")
        own["info"].update(facesluiceId=SN_CAP, customId="CUS-1")
        rid = ingest.ingest_event(engine, f"mqtt/face/{SN_CAP}/Rec", own).event_id
        found = find_capture_photo(engine, SN_CAP, "CUS-1", since, sid)
        self.assertEqual(found[0], rid)
        self.assertEqual(found[1][:3], b"\xff\xd8\xff")  # the BMP of the record is converted to JPEG
        self.assertIsNone(find_capture_photo(engine, SN_CAP, "CUS-1", utcnow() + timedelta(seconds=1)))

    def test_capture_skips_rejected_photo_and_returns_the_registered_one(self):
        ingest.ingest_event(engine, f"mqtt/face/{SN_CAP}/Snap", snap("51001", (1, 1, 1)))
        ingest.ingest_event(engine, f"mqtt/face/{SN_CAP}/Snap", snap("51002", (250, 250, 250)))
        dev = _FakeDevice([("464", {"result": "fail", "detail": "Get pic Person Feature err"}),
                           ("200", {"result": "ok", "personId": "0", "customId": "CUS-2"}),
                           ("200", {"result": "ok", "personId": "631", "customId": "CUS-2"})])
        poller = CommandPoller(engine, dev)
        poller._capture_used[SN_CAP] = 0
        ok, code, _detail, pid, extra = poller._capture(SN_CAP, {"customId": "CUS-2", "name": "Do Hoi Vien"})
        self.assertTrue(ok)
        self.assertEqual((code, pid), ("200", "631"))
        self.assertEqual([m["operator"] for m in dev.sent], ["EditPerson", "EditPerson", "SearchPerson"])
        self.assertEqual(dev.sent[1]["info"]["pic"], "data:image/jpeg;base64," + extra["photo"])
        self.assertNotEqual(dev.sent[0]["info"]["pic"], dev.sent[1]["info"]["pic"])
        # the same snapshot is not used again for the next capture on this device
        self.assertIsNone(find_capture_photo(engine, SN_CAP, None, utcnow() - timedelta(seconds=10),
                                             poller._capture_used[SN_CAP]))

    def test_capture_times_out_without_a_face(self):
        poller = CommandPoller(engine, _FakeDevice([]))
        poller._capture_used["2568099"] = 0
        ok, code, detail, pid = poller._capture("2568099", {"customId": "CUS-3", "name": "X"})
        self.assertEqual((ok, code, pid), (False, "timeout", None))
        self.assertIn("3s", detail)


if __name__ == "__main__":
    unittest.main()
