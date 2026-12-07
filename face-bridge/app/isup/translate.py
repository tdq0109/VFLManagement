"""Pure translation between Hikvision ISAPI/ISUP messages and the bridge's existing formats (no SDK needed).

- ACS alarm XML (PPVSPMessage, Command=ACS) -> the RecPush-shaped payload that ingest.ingest_event already stores
  and forwards to CRM (event_type RecPush, VerifyStatus "1" = face verified, PersonType "0" = known person).
- CRM command (EditPerson / DelPerson info) -> ISAPI requests for the access-control terminal.
"""
from __future__ import annotations

import base64
import json
import re
import xml.etree.ElementTree as ET
from datetime import datetime

# ACS minor types of interest (major 0x5 = access-control event).
MAJOR_EVENT = 0x5
MINOR_FACE_PASS = 0x4B           # face verified, door opened
PERSON_MINORS_FAIL = {0x4C, 0x06, 0x07, 0x08}  # face fail, no right, invalid period, expired

_CODE = re.compile(r"^([A-Za-z]+)(\d+)$")


def to_employee_no(custom_id: str) -> str:
    """CRM code -> device employeeNo. The DS-K1T670 rejects '-' in employeeNo (badJsonContent), so CUS-7413 -> CUS7413."""
    return re.sub(r"[^A-Za-z0-9]", "", custom_id or "")[:32]


def to_custom_id(employee_no: str, known: dict[str, str] | None = None) -> str | None:
    """Device employeeNo -> CRM code: from the bridge's own mapping first, else re-insert the dash (CUS7413 -> CUS-7413)."""
    if not employee_no:
        return None
    if known and employee_no in known:
        return known[employee_no]
    m = _CODE.match(employee_no)
    return f"{m.group(1)}-{m.group(2)}" if m else employee_no


def _int(v: str | None) -> int | None:
    try:
        return int(v, 16) if v and v.lower().startswith("0x") else int(v) if v else None
    except ValueError:
        return None


def parse_acs_xml(xml: str) -> dict | None:
    """PPVSPMessage with Command=ACS -> flat dict of the Params we use, or None if it is not an ACS message."""
    try:
        root = ET.fromstring(xml.strip())
    except ET.ParseError:
        return None
    if (root.findtext("Command") or "").strip().upper() != "ACS":
        return None
    p = root.find("Params")
    if p is None:
        return None
    get = lambda k: (p.findtext(k) or "").strip() or None  # noqa: E731
    return {
        "device_id": get("DeviceID"),
        "time": get("Time"),
        "major": _int(get("MajorType")),
        "minor": _int(get("MinorType")),
        "employee_no": get("employeeNoString") or get("EmployeeNo"),
        "serial_no": get("serialNo"),
        "current": (get("currentEvent") or "").lower() in ("true", "ture"),  # firmware spells it "ture"
        "verify_mode": get("currentVerifyMode"),
        "user_type": get("userType"),
        "pic_url": get("PicDataUrl"),
    }


def acs_to_recpush(ev: dict, names: dict[str, str] | None = None, custom_ids: dict[str, str] | None = None) -> dict | None:
    """Person-related ACS event -> RecPush payload for ingest_event; None for events CRM does not need."""
    if ev.get("major") != MAJOR_EVENT or not ev.get("employee_no"):
        return None
    minor = ev.get("minor")
    if minor != MINOR_FACE_PASS and minor not in PERSON_MINORS_FAIL:
        return None
    emp = ev["employee_no"]
    t = (ev.get("time") or "").replace("T", " ")[:19]
    stamp = re.sub(r"\D", "", t)
    return {
        "operator": "RecPush",
        "info": {
            "facesluiceId": ev.get("device_id"),
            # serialNo restarts after a device reset; the timestamp keeps the key unique.
            "RecordID": f"{ev.get('serial_no') or 'x'}-{stamp}",
            "personId": emp,
            "customId": to_custom_id(emp, custom_ids),
            "personName": (names or {}).get(emp),
            "VerifyStatus": "1" if minor == MINOR_FACE_PASS else "0",
            "PersonType": "0" if (ev.get("user_type") or "normal") == "normal" else "1",
            "time": t,
            "direction": "entr",
            "Sendintime": 1 if ev.get("current") else 0,
            "hikMinorType": hex(minor) if minor is not None else None,
        },
    }


# ----------------------------------------------------------------- commands (CRM -> device)
def user_setup_body(info: dict, today: datetime) -> dict:
    """EditPerson info from CRM -> UserInfo/SetUp body (upsert). Door 1, plan template 1, valid until 2037."""
    user = {
        "employeeNo": to_employee_no(info.get("customId") or ""),
        "name": (info.get("name") or "")[:128],
        "userType": "normal",
        "Valid": {"enable": True, "beginTime": today.strftime("%Y-%m-%dT00:00:00"),
                  "endTime": "2037-12-31T23:59:59", "timeType": "local"},
        "doorRight": "1",
        "RightPlan": [{"doorNo": 1, "planTemplateNo": "1"}],
    }
    if str(info.get("gender")) in ("0", "1"):
        user["gender"] = "male" if str(info["gender"]) == "0" else "female"
    return {"UserInfo": user}


def face_setup_body(employee_no: str, face_url: str) -> dict:
    return {"faceLibType": "blackFD", "FDID": "1", "FPID": employee_no, "faceURL": face_url}


def delete_body(employee_no: str) -> dict:
    return {"UserInfoDetail": {"mode": "byEmployeeNo", "EmployeeNoList": [{"employeeNo": employee_no}]}}


CAPTURE_FACE_XML = ('<CaptureFaceDataCond version="2.0" xmlns="http://www.isapi.org/ver20/XMLSchema">'
                    "<captureInfrared>false</captureInfrared><dataType>url</dataType></CaptureFaceDataCond>")


def capture_url(progress_xml: str) -> str | None:
    """CaptureFaceData/Progress -> picture URL once the terminal has taken the photo (e.g. '/pic?A7FF...')."""
    m = re.search(r"<faceDataUrl>([^<]+)</faceDataUrl>", progress_xml or "")
    return m.group(1).strip() if m else None


def decode_photo(pic: str | None) -> bytes | None:
    """data:image/jpeg;base64,... -> bytes (JPEG/PNG only)."""
    if not pic:
        return None
    raw = base64.b64decode(pic.split(",", 1)[1] if pic.startswith("data:") else pic)
    return raw if raw[:3] == b"\xff\xd8\xff" or raw[:4] == b"\x89PNG" else None


def isapi_status(text: str) -> tuple[bool, str]:
    """ISAPI JSON/XML response -> (ok, short detail)."""
    text = (text or "").strip()
    if not text:
        return False, "empty response"
    if text.startswith("{"):
        try:
            d = json.loads(text)
        except ValueError:
            return False, text[:200]
        code = d.get("statusCode")
        if code in (None, 1):
            return True, d.get("statusString") or "OK"
        return False, f"{d.get('subStatusCode') or d.get('statusString')}: {d.get('errorMsg') or ''}".strip(": ")
    m = re.search(r"<statusCode>(\d+)</statusCode>", text)
    if m and m.group(1) != "1":
        sub = re.search(r"<subStatusCode>([^<]*)</subStatusCode>", text)
        return False, sub.group(1) if sub else text[:200]
    return True, "OK"
