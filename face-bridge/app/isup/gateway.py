"""ISUP 5.0 gateway for Hikvision access-control terminals (e.g. DS-K1T670MFWX).

The terminal connects OUT to this server (no port forwarding at the club):
  - CMS (ISUP_CMS_PORT, default 7660): registration + ISAPI pass-through, used to add/remove people and faces.
  - AMS (ISUP_ALARM_PORT, default 7663, MQTT-based in ISUP 5.0): access-control events (face verified, denied...).
  - SS (ISUP_SS_PORT, default 6120): the terminal uploads the event picture here and only then sends the event
    (verified on a DS-K1T670: no reachable SS = no events at all). Pictures are discarded.
  - Photo server (ISUP_PHOTO_PORT): over ISUP the terminal only takes a face picture as a URL and downloads it, so
    each EditPerson photo is served once under a random token for a few minutes.

Plays the same role as MqttWorker for the Dahahi terminal: events go through ingest.ingest_event (outbox ->
CRM webhook) and CommandPoller hands CRM commands to execute_command().
"""
from __future__ import annotations

import base64
import ctypes as C
import json
import logging
import secrets
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from sqlalchemy import select
from sqlalchemy.engine import Engine

from ..config import settings
from ..db import isup_persons, utcnow
from ..ingest import handle_status, ingest_event
from . import sdk as S
from .translate import (CAPTURE_FACE_XML, acs_to_recpush, capture_url, decode_photo, delete_body, face_setup_body,
                        isapi_status, parse_acs_xml, to_employee_no, user_setup_body)

log = logging.getLogger("face.isup")


class PhotoServer:
    """Serves each face photo once-ish under /f/<token>.jpg for PHOTO_TTL seconds; nothing else is reachable."""
    TTL = 600

    def __init__(self, port: int):
        self._photos: dict[str, tuple[bytes, float]] = {}
        self._lock = threading.Lock()
        photos = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                token = self.path.removeprefix("/f/").removesuffix(".jpg")
                item = photos.get(token)
                if not item:
                    self.send_error(404)
                    return
                self.send_response(200)
                self.send_header("Content-Type", "image/jpeg")
                self.send_header("Content-Length", str(len(item)))
                self.end_headers()
                self.wfile.write(item)

            def log_message(self, fmt, *args):
                log.info("photo %s %s", self.client_address[0], fmt % args)

        self.httpd = ThreadingHTTPServer(("0.0.0.0", port), Handler)

    def start(self):
        threading.Thread(target=self.httpd.serve_forever, name="isup-photos", daemon=True).start()

    def stop(self):
        self.httpd.shutdown()

    def put(self, data: bytes) -> str:
        token = secrets.token_hex(16)
        with self._lock:
            now = time.time()
            self._photos = {k: v for k, v in self._photos.items() if v[1] > now}
            self._photos[token] = (data, now + self.TTL)
        return token

    def get(self, token: str) -> bytes | None:
        with self._lock:
            v = self._photos.get(token)
        return v[0] if v and v[1] > time.time() else None


class IsupGateway:
    def __init__(self, engine: Engine):
        self.engine = engine
        self.connected = False            # both listeners up (CommandPoller / health use this)
        self.last_message_at: datetime | None = None
        self.stats = {"registered": 0, "received": 0, "events_saved": 0, "duplicates": 0, "skipped_old": 0,
                      "errors": 0}
        self._logins: dict[str, int] = {}  # device_id -> SDK login handle
        self._lock = threading.Lock()      # one ISAPI pass-through at a time
        self._stop = threading.Event()
        self.photos = PhotoServer(settings.isup_photo_port)
        self.sdk: S.IsupSdk | None = None
        self.public_ip = ""  # ISUP_PUBLIC_HOST resolved to IPv4 (it may be a domain name)
        # ctypes callbacks must stay referenced for the lifetime of the listeners.
        self._reg_cb = S.DEVICE_REGISTER_CB(self._on_register)
        self._msg_cb = S.EHOME_MSG_CB(self._on_alarm)
        self._ss_store_cb = S.SS_STORAGE_CB(self._on_ss_store)
        self._ss_msg_cb = S.SS_MSG_CB(lambda *_: 1)
        # Credentials the terminal uses to upload pictures to our SS; handed over at registration, so random per run.
        self._ss_key, self._ss_secret = secrets.token_hex(8).encode(), secrets.token_hex(8).encode()
        self._ss_recent: dict[str, tuple[bytes, float]] = {}
        self._lock_ss = threading.Lock()

    # ------------------------------------------------------------ lifecycle
    def start(self) -> None:
        if not settings.isup_key:
            log.error("ISUP_KEY trong -> may ISUP 5.0 khong dang ky duoc. Dat ISUP_KEY (8-16 ky tu) trung voi may.")
        try:
            self.public_ip = S.resolve_ipv4(settings.isup_public_host)
        except OSError as e:
            raise RuntimeError(f"Khong phan giai duoc ISUP_PUBLIC_HOST={settings.isup_public_host}: {e}") from e
        self.sdk = S.IsupSdk(settings.isup_sdk_dir)
        self.sdk.init(str(settings.image_dir.parent / "isup-sdk-log"))
        self.sdk.init_ss(self.public_ip, settings.isup_ss_port, str(settings.image_dir.parent / "isup-ss"))
        ss = S.NET_EHOME_SS_LISTEN_PARAM()
        ss.struAddress = S.ip_address(settings.isup_listen_ip, settings.isup_ss_port)
        ss.szKMS_UserName, ss.szKMS_Password = self._ss_key, self._ss_secret
        ss.szAccessKey, ss.szSecretKey = self._ss_key, self._ss_secret
        ss.fnSStorageCb, ss.fnSSMsgCb = self._ss_store_cb, self._ss_msg_cb
        ss.bySecurityMode = 1
        if self.sdk.ss.NET_ESS_StartListen(C.byref(ss)) < 0:
            raise RuntimeError(f"NET_ESS_StartListen failed, error {self.sdk.ss.NET_ESS_GetLastError()}")
        cms = S.NET_EHOME_CMS_LISTEN_PARAM()
        cms.struAddress = S.ip_address(settings.isup_listen_ip, settings.isup_cms_port)
        cms.fnCB = self._reg_cb
        if self.sdk.cms.NET_ECMS_StartListen(C.byref(cms)) < 0:
            raise RuntimeError(f"NET_ECMS_StartListen failed, error {self.sdk.cms_error()}")
        alarm = S.NET_EHOME_ALARM_LISTEN_PARAM()
        alarm.struAddress = S.ip_address(settings.isup_listen_ip, settings.isup_alarm_port)
        alarm.fnMsgCb = self._msg_cb
        alarm.byProtocolType = S.ALARM_PROTOCOL_MQTT
        if self.sdk.alarm.NET_EALARM_StartListen(C.byref(alarm)) < 0:
            raise RuntimeError(f"NET_EALARM_StartListen failed, error {self.sdk.alarm_error()}")
        self._listen_params = (ss, cms, alarm)  # the SDK may keep pointers into these
        self.photos.start()
        threading.Thread(target=self._keepalive, name="isup-keepalive", daemon=True).start()
        self.connected = True
        log.info("ISUP gateway: CMS %s:%s, AMS %s:%s, anh :%s, dia chi bao may %s (%s)", settings.isup_listen_ip,
                 settings.isup_cms_port, settings.isup_listen_ip, settings.isup_alarm_port,
                 settings.isup_photo_port, settings.isup_public_host, self.public_ip)

    def stop(self) -> None:
        self._stop.set()
        self.connected = False
        self.photos.stop()

    def _keepalive(self) -> None:
        """ISUP has no heartbeat callback: refresh last_seen for registered devices so DeviceMonitor stays quiet
        (a dropped session arrives as ENUM_DEV_OFF and stops this)."""
        while not self._stop.wait(60):
            for sn in list(self._logins):
                handle_status(self.engine, "isup/heartbeat", {"operator": "HeartBeat", "info": {"facesluiceId": sn}})

    # ------------------------------------------------------------ SDK callbacks (run on SDK threads)
    def _on_register(self, login_id, data_type, out_buf, out_len, in_buf, in_len, _user):
        try:
            reg = S.NET_EHOME_DEV_REG_INFO_V12.from_address(out_buf) if out_buf else None
            dev_id = reg.struRegInfo.byDeviceID.decode(errors="replace").strip() if reg else ""
            if data_type == S.ENUM_DEV_AUTH:
                key = settings.isup_key.encode()
                C.memmove(in_buf, key, len(key))
            elif data_type == S.ENUM_DEV_SESSIONKEY:
                sk = S.NET_EHOME_DEV_SESSIONKEY()
                sk.sDeviceID = reg.struRegInfo.byDeviceID
                C.memmove(sk.sSessionKey, reg.struRegInfo.bySessionKey, 16)
                if not (self.sdk.cms.NET_ECMS_SetDeviceSessionKey(C.byref(sk))
                        and self.sdk.alarm.NET_EALARM_SetDeviceSessionKey(C.byref(sk))):
                    log.error("Khong dat duoc session key cho may %s (loi %s / %s)", dev_id, self.sdk.cms_error(),
                              self.sdk.alarm_error())
            elif data_type == S.ENUM_DEV_DAS_REQ:
                das = json.dumps({"Type": "DAS", "DasInfo": {"Address": self.public_ip, "Domain": "",
                                                             "ServerID": "", "Port": settings.isup_cms_port}})
                C.memmove(in_buf, das.encode(), len(das))
            elif data_type == S.ENUM_DEV_ON:
                info = S.NET_EHOME_SERVER_INFO_V50()
                info.dwSize = C.sizeof(info)
                info.struTCPAlarmSever = S.ip_address(self.public_ip, settings.isup_alarm_port)
                info.struUDPAlarmSever = S.ip_address(self.public_ip, settings.isup_alarm_port)
                info.dwAlarmServerType = S.ALARM_SERVER_TYPE_MQTT
                info.struPictureSever = S.ip_address(self.public_ip, settings.isup_ss_port)
                info.dwPicServerType = S.PIC_SERVER_TYPE_CLOUD
                info.byClouldAccessKey, info.byClouldSecretKey = self._ss_key, self._ss_secret
                info.dwClouldPoolId = 1
                C.memmove(in_buf, C.byref(info), C.sizeof(info))
                with self._lock:
                    self._logins[dev_id] = login_id
                self.stats["registered"] += 1
                ip = reg.struRegInfo.struDevAdd.szIP.decode(errors="replace")
                log.info("May %s dang ky ISUP (login %s, ip %s)", dev_id, login_id, ip)
                handle_status(self.engine, "isup/basic", {"operator": "Online", "info": {
                    "facesluiceId": dev_id, "ip": ip, "facesname": reg.sDevName.decode(errors="replace")}})
            elif data_type == S.ENUM_DEV_OFF:
                with self._lock:
                    dev_id = next((d for d, l in self._logins.items() if l == login_id), dev_id)
                    self._logins.pop(dev_id, None)
                log.warning("May %s ngat ISUP (login %s)", dev_id, login_id)
                if dev_id:
                    handle_status(self.engine, "isup/basic", {"operator": "Offline", "info": {"facesluiceId": dev_id}})
        except Exception:  # never raise into the SDK thread
            log.exception("Loi xu ly callback dang ky ISUP (type %s)", data_type)
        return 1

    def _on_ss_store(self, _handle, name, _buf, size, path_out, _user):
        """Picture uploaded by the terminal (event snapshot, or the photo of a CaptureFace). Kept in memory for two
        minutes only, never on disk; SS only needs a path back. The file name is the id in the terminal's
        '/pic?<id>' URL."""
        if name and _buf and size:
            now = time.time()
            with self._lock_ss:
                self._ss_recent[name.decode(errors="replace")] = (C.string_at(_buf, size), now)
                # memory only, a couple of minutes: enough for CaptureFace to pick up its picture
                self._ss_recent = {k: v for k, v in self._ss_recent.items() if now - v[1] < 120}
        if path_out:
            C.memmove(path_out, b"discarded\0", 10)
        return 1

    def _on_alarm(self, _handle, msg_ptr, _user):
        try:
            msg = msg_ptr.contents
            if msg.dwXmlBufLen and msg.pXmlBuf:
                self._handle_xml(C.string_at(msg.pXmlBuf, msg.dwXmlBufLen).decode("utf-8", errors="replace"))
        except Exception:
            self.stats["errors"] += 1
            log.exception("Loi xu ly su kien ISUP")
        return 1

    def _handle_xml(self, xml: str) -> None:
        self.stats["received"] += 1
        self.last_message_at = datetime.now(timezone.utc)
        ev = parse_acs_xml(xml)
        if not ev:
            return
        if ev.get("time") and not ev.get("current"):
            t = datetime.strptime(ev["time"].replace("T", " ")[:19], "%Y-%m-%d %H:%M:%S").replace(
                tzinfo=settings.device_tz)
            if datetime.now(timezone.utc) - t > timedelta(hours=settings.isup_backlog_max_hours):
                self.stats["skipped_old"] += 1   # backlog the terminal re-sends after (re)connecting
                return
        names, codes = self._person_maps(ev.get("device_id"))
        payload = acs_to_recpush(ev, names, codes)
        if not payload:
            return
        r = ingest_event(self.engine, f"isup/{ev.get('device_id')}/acs", payload)
        self.stats["duplicates" if r.duplicate else "events_saved"] += 1

    def _person_maps(self, sn: str | None) -> tuple[dict[str, str], dict[str, str]]:
        with self.engine.connect() as c:
            rows = c.execute(select(isup_persons).where(isup_persons.c.sn == (sn or ""))).all()
        return {r.employee_no: r.name for r in rows if r.name}, {r.employee_no: r.custom_id for r in rows}

    # ------------------------------------------------------------ ISAPI over ISUP
    def isapi(self, sn: str, request: str, body: dict | str | None = None, timeout_ms: int = 10000) -> str:
        """request like 'PUT /ISAPI/AccessControl/UserInfo/SetUp?format=json'; returns the device's response text."""
        login = self._logins.get(sn)
        if login is None:
            raise ConnectionError(f"May {sn} chua dang ky ISUP")
        url = request.encode()
        if body is None:
            inp = b""
        else:
            inp = body.encode() if isinstance(body, str) else json.dumps(body, ensure_ascii=False).encode()
        url_buf = C.create_string_buffer(url, len(url) + 1)
        in_buf = C.create_string_buffer(inp, len(inp) + 1) if inp else None
        out_buf = C.create_string_buffer(256 * 1024)
        p = S.NET_EHOME_PTXML_PARAM()
        p.pRequestUrl, p.dwRequestUrlLen = C.cast(url_buf, C.c_void_p), len(url)
        if in_buf is not None:
            p.pInBuffer, p.dwInSize = C.cast(in_buf, C.c_void_p), len(inp)
        p.pOutBuffer, p.dwOutSize = C.cast(out_buf, C.c_void_p), C.sizeof(out_buf)
        p.dwRecvTimeOut = timeout_ms
        with self._lock:
            ok = self.sdk.cms.NET_ECMS_ISAPIPassThrough(login, C.byref(p))
        if not ok:
            raise RuntimeError(f"ISAPI pass-through loi {self.sdk.cms_error()} ({request})")
        return out_buf.value.decode("utf-8", errors="replace")

    # ------------------------------------------------------------ CRM commands
    def execute_command(self, sn: str, op: str, info: dict) -> tuple:
        """EditPerson / DelPerson / CaptureFace from CRM -> ISAPI.
        Returns (ok, code, detail, device person id[, extra fields for the CRM result])."""
        emp = to_employee_no(info.get("customId") or "")
        if not emp:
            return False, "rejected", "Thieu customId", None
        try:
            if op == "DelPerson":
                return self._delete(sn, emp)
            if op == "CaptureFace":
                return self._capture(sn, emp, info)
            return self._upsert(sn, emp, info)
        except ConnectionError as e:
            return False, "offline", str(e), None
        except Exception as e:  # SDK error / timeout: CRM retries the command later
            log.warning("Lenh %s %s cho may %s loi: %s", op, emp, sn, e)
            return False, "error", str(e)[:200], None

    def _upsert(self, sn: str, emp: str, info: dict):
        ok, detail = isapi_status(self.isapi(sn, "PUT /ISAPI/AccessControl/UserInfo/SetUp?format=json",
                                             user_setup_body(info, datetime.now(settings.device_tz))))
        if not ok:
            return False, "user", f"Khong ghi duoc nguoi: {detail}", None
        self._remember(sn, emp, info.get("customId"), info.get("name"))
        photo = decode_photo(info.get("pic"))
        if photo:
            url = f"{settings.isup_photo_base_url.rstrip('/')}/f/{self.photos.put(photo)}.jpg"
            ok, detail = isapi_status(self.isapi(sn, "PUT /ISAPI/Intelligent/FDLib/FDSetUp?format=json",
                                                 face_setup_body(emp, url), timeout_ms=20000))
            if not ok:
                return False, "face", f"May khong nhan anh khuon mat: {detail}", emp
        return True, "200", "Da dang ky tren may", emp

    def _capture(self, sn: str, emp: str, info: dict):
        """The terminal shows its capture screen, the person looks at it; the picture becomes this person's face on
        the terminal and is sent back to CRM (base64 'photo') so CRM can keep it and push it to other devices."""
        self.isapi(sn, "POST /ISAPI/AccessControl/CaptureFaceData", CAPTURE_FACE_XML)
        url, deadline = None, time.time() + settings.isup_capture_seconds
        while time.time() < deadline and not url:
            time.sleep(1.5)
            url = capture_url(self.isapi(sn, "GET /ISAPI/AccessControl/CaptureFaceData/Progress"))
        if not url:
            return False, "timeout", f"Khong chup duoc khuon mat trong {settings.isup_capture_seconds}s", None
        # ISAPI pass-through cannot carry the binary picture (error 11); the terminal also uploads it to our SS
        # under the same id, so take it from there.
        pic_id, photo = url.split("?", 1)[-1], None
        for _ in range(20):
            with self._lock_ss:
                photo = (self._ss_recent.pop(pic_id, None) or (None,))[0]
            if photo:
                break
            time.sleep(0.5)
        if not photo or photo[:3] != b"\xff\xd8\xff":
            return False, "photo", "May chup xong nhung anh khong ve may chu", None
        ok, detail = isapi_status(self.isapi(sn, "PUT /ISAPI/AccessControl/UserInfo/SetUp?format=json",
                                             user_setup_body(info, datetime.now(settings.device_tz))))
        if not ok:
            return False, "user", f"Khong ghi duoc nguoi: {detail}", None
        self._remember(sn, emp, info.get("customId"), info.get("name"))
        # Same path as EditPerson: the terminal downloads the picture from our photo server.
        face_url = f"{settings.isup_photo_base_url.rstrip('/')}/f/{self.photos.put(photo)}.jpg"
        ok, detail = isapi_status(self.isapi(sn, "PUT /ISAPI/Intelligent/FDLib/FDSetUp?format=json",
                                             face_setup_body(emp, face_url), timeout_ms=20000))
        if not ok:
            return False, "face", f"May khong nhan anh khuon mat: {detail}", emp
        return True, "200", "Da chup va dang ky tren may", emp, {"photo": base64.b64encode(photo).decode()}

    def _delete(self, sn: str, emp: str):
        ok, detail = isapi_status(self.isapi(sn, "PUT /ISAPI/AccessControl/UserInfoDetail/Delete?format=json",
                                             delete_body(emp)))
        if not ok:
            return False, "delete", detail, None
        for _ in range(15):  # deletion runs asynchronously on the terminal
            prog = self.isapi(sn, "GET /ISAPI/AccessControl/UserInfoDetail/DeleteProcess?format=json")
            if '"success"' in prog:
                break
            if '"failed"' in prog:
                return False, "delete", "May bao xoa that bai", None
            time.sleep(1)
        with self.engine.begin() as c:
            c.execute(isup_persons.delete().where(isup_persons.c.sn == sn, isup_persons.c.employee_no == emp))
        return True, "200", "Da xoa khoi may", None

    def _remember(self, sn: str, emp: str, custom_id: str | None, name: str | None) -> None:
        with self.engine.begin() as c:
            c.execute(isup_persons.delete().where(isup_persons.c.sn == sn, isup_persons.c.employee_no == emp))
            c.execute(isup_persons.insert().values(sn=sn, employee_no=emp, custom_id=custom_id, name=name,
                                                   updated_at=utcnow()))
