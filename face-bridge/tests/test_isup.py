"""ISUP (Hikvision) translation tests: ACS XML -> RecPush payload, CRM command -> ISAPI bodies. No SDK needed.

Run:  python -m unittest discover -s tests -v
"""
import base64
import ctypes as C
import unittest
from datetime import datetime

from app.isup import sdk as S
from app.isup.translate import (acs_to_recpush, capture_url, decode_photo, delete_body, face_setup_body, isapi_status,
                                parse_acs_xml, to_custom_id, to_employee_no, user_setup_body)

# Captured from a DS-K1T670MFWX (firmware V3.18.0) over ISUP 5.0 on 2026-12-01.
FACE_PASS = """<?xml version="1.0" encoding="UTF-8"?>
<PPVSPMessage><Version>5.0</Version><Sequence>3612</Sequence><CommandType>REQUEST</CommandType><Command>ACS</Command>
<Params><DeviceID>VFLHIK01</DeviceID><Time>2026-12-01 22:08:51</Time><MajorType>0x5</MajorType>
<MinorType>0x4b</MinorType><CardType>1</CardType><CardReaderNo>1</CardReaderNo><DoorNo>1</DoorNo>
<employeeNoString>CUS7413</employeeNoString><serialNo>3612</serialNo><userType>normal</userType>
<currentVerifyMode>10</currentVerifyMode><currentEvent>ture</currentEvent><frontSerialNo>3611</frontSerialNo>
<mask>no</mask><PicDataUrl>/pic?CEC804EFE2A7E218785B9A71CE812CD9</PicDataUrl></Params></PPVSPMessage>"""

DOOR_EVENT = """<PPVSPMessage><Command>ACS</Command><Params><DeviceID>VFLHIK01</DeviceID>
<Time>2026-12-01 22:08:26</Time><MajorType>0x3</MajorType><MinorType>0x70</MinorType><serialNo>3610</serialNo>
<currentEvent>ture</currentEvent></Params></PPVSPMessage>"""


class TCodes(unittest.TestCase):
    def test_employee_no_has_no_dash(self):
        self.assertEqual(to_employee_no("CUS-7413"), "CUS7413")
        self.assertEqual(to_employee_no("NV-0012"), "NV0012")

    def test_custom_id_prefers_known_mapping(self):
        self.assertEqual(to_custom_id("CUS7413"), "CUS-7413")
        self.assertEqual(to_custom_id("ABC12", {"ABC12": "AB-C12"}), "AB-C12")
        self.assertEqual(to_custom_id("12028"), "12028")


class TEvents(unittest.TestCase):
    def test_face_pass_becomes_verified_recpush(self):
        ev = parse_acs_xml(FACE_PASS)
        self.assertEqual((ev["major"], ev["minor"], ev["employee_no"]), (0x5, 0x4B, "CUS7413"))
        self.assertTrue(ev["current"])  # firmware writes "ture"
        p = acs_to_recpush(ev, {"CUS7413": "Do Hoi Vien"})["info"]
        self.assertEqual(p["VerifyStatus"], "1")
        self.assertEqual(p["PersonType"], "0")
        self.assertEqual((p["personId"], p["customId"], p["personName"]), ("CUS7413", "CUS-7413", "Do Hoi Vien"))
        self.assertEqual(p["RecordID"], "3612-20261201220851")
        self.assertEqual(p["Sendintime"], 1)

    def test_denied_is_not_verified(self):
        ev = parse_acs_xml(FACE_PASS.replace("0x4b", "0x6"))
        self.assertEqual(acs_to_recpush(ev)["info"]["VerifyStatus"], "0")

    def test_non_person_events_are_dropped(self):
        self.assertIsNone(acs_to_recpush(parse_acs_xml(DOOR_EVENT)))
        self.assertIsNone(parse_acs_xml("<PPVSPMessage><Command>OTHER</Command></PPVSPMessage>"))
        self.assertIsNone(parse_acs_xml("not xml"))


class TCommands(unittest.TestCase):
    def test_user_setup_has_door_right_and_gender(self):
        u = user_setup_body({"customId": "CUS-7413", "name": "Do Hoi Vien", "gender": 1},
                            datetime(2026, 12, 1, 15, 0))["UserInfo"]
        self.assertEqual(u["employeeNo"], "CUS7413")
        self.assertEqual(u["gender"], "female")
        self.assertEqual(u["doorRight"], "1")
        self.assertEqual(u["Valid"]["beginTime"], "2026-12-01T00:00:00")

    def test_face_and_delete_bodies(self):
        self.assertEqual(face_setup_body("CUS7413", "http://x/f/t.jpg")["FPID"], "CUS7413")
        self.assertEqual(delete_body("CUS7413")["UserInfoDetail"]["EmployeeNoList"], [{"employeeNo": "CUS7413"}])

    def test_decode_photo_only_images(self):
        jpg = b"\xff\xd8\xff\xe0" + b"0" * 10
        self.assertEqual(decode_photo("data:image/jpeg;base64," + base64.b64encode(jpg).decode()), jpg)
        self.assertIsNone(decode_photo(base64.b64encode(b"not an image").decode()))

    def test_capture_url(self):
        xml = ('<CaptureFaceData version="2.0"><faceDataUrl>/pic?6D1896EA0D9A3AD102F7829AD3E6B359</faceDataUrl>'
               '<captureProgress>100</captureProgress></CaptureFaceData>')
        self.assertEqual(capture_url(xml), "/pic?6D1896EA0D9A3AD102F7829AD3E6B359")
        self.assertIsNone(capture_url("<CaptureFaceData><captureProgress>0</captureProgress></CaptureFaceData>"))

    def test_isapi_status(self):
        self.assertEqual(isapi_status('{"statusCode": 1, "statusString": "OK"}'), (True, "OK"))
        ok, detail = isapi_status('{"statusCode": 6, "subStatusCode": "badJsonContent", "errorMsg": "employeeNo"}')
        self.assertFalse(ok)
        self.assertIn("employeeNo", detail)
        self.assertFalse(isapi_status("<ResponseStatus><statusCode>4</statusCode>"
                                      "<subStatusCode>notSupport</subStatusCode></ResponseStatus>")[0])


class TStructs(unittest.TestCase):
    def test_sizes_match_sdk_2_5(self):
        # Sizes of the vendor structs on Linux x64 (checked against SDK build 2.5.1.35).
        expect = {"NET_EHOME_IPADDRESS": 132, "NET_EHOME_CMS_LISTEN_PARAM": 184, "NET_EHOME_DEV_REG_INFO_V12": 912,
                  "NET_EHOME_SERVER_INFO_V50": 1488, "NET_EHOME_PTXML_PARAM": 96, "NET_EHOME_ALARM_MSG": 72,
                  "NET_EHOME_ALARM_LISTEN_PARAM": 184, "NET_EHOME_DEV_SESSIONKEY": 272,
                  "NET_EHOME_SS_LISTEN_PARAM": 1392}
        self.assertEqual({k: C.sizeof(getattr(S, k)) for k in expect}, expect)



class TPublicHost(unittest.TestCase):
    def test_ip_kept(self):
        self.assertEqual(S.resolve_ipv4(" 14.225.198.70 "), "14.225.198.70")

    def test_domain_resolved(self):
        self.assertEqual(S.resolve_ipv4("localhost"), "127.0.0.1")

    def test_empty(self):
        self.assertEqual(S.resolve_ipv4(""), "")

    def test_unknown_domain_raises(self):
        with self.assertRaises(OSError):
            S.resolve_ipv4("khong-ton-tai.invalid")


if __name__ == "__main__":
    unittest.main()
