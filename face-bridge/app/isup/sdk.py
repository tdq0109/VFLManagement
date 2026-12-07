"""ctypes bindings for the Hikvision ISUP SDK (HCISUPCMS = registration, HCISUPAlarm = alarm/event service).

Only the small part the gateway needs: start the CMS listener (device registration over ISUP 5.0), answer the
registration callbacks, pass ISAPI requests through to a registered device, and listen for alarm messages.

Struct layouts follow the ISUP SDK V2.5 development guide (open.hikvision.com, "ISUPSDK (通用)") and were checked
against SDK build 2.5.1.35. The vendor libraries are NOT shipped with this repo: mount the official Linux x64 SDK
folder and point ISUP_SDK_DIR at it (libHCISUPCMS.so, libHCISUPAlarm.so, libcrypto.so.1.1, libssl.so.1.1,
HCAapSDKCom/).
"""
from __future__ import annotations

import ctypes as C
import ipaddress
import socket
import logging
from pathlib import Path

log = logging.getLogger("face.isup.sdk")

BOOL = C.c_int
LONG = C.c_int       # LONG is 32-bit in the SDK headers on Linux x64
DWORD = C.c_uint
WORD = C.c_ushort
BYTE = C.c_ubyte

MAX_DEVICE_ID_LEN = 256

# Registration callback data types (DEVICE_REGISTER_CB dwDataType).
ENUM_DEV_ON = 0
ENUM_DEV_OFF = 1
ENUM_DEV_ADDRESS_CHANGED = 2
ENUM_DEV_AUTH = 3
ENUM_DEV_SESSIONKEY = 4
ENUM_DEV_DAS_REQ = 5

# NET_ECMS_SetSDKInitCfg / NET_EALARM_SetSDKInitCfg types.
INIT_CFG_LIBEAY_PATH = 0   # libcrypto
INIT_CFG_SSLEAY_PATH = 1   # libssl
LOCAL_CFG_COM_PATH = 5     # HCAapSDKCom folder (SetSDKLocalCfg)

ALARM_PROTOCOL_MQTT = 2      # NET_EHOME_ALARM_LISTEN_PARAM.byProtocolType
ALARM_SERVER_TYPE_MQTT = 2   # NET_EHOME_SERVER_INFO_V50.dwAlarmServerType (ISUP 5.0)


class NET_EHOME_IPADDRESS(C.Structure):
    _fields_ = [("szIP", C.c_char * 128), ("wPort", WORD), ("byRes", BYTE * 2)]


DEVICE_REGISTER_CB = C.CFUNCTYPE(BOOL, LONG, DWORD, C.c_void_p, DWORD, C.c_void_p, DWORD, C.c_void_p)


class NET_EHOME_CMS_LISTEN_PARAM(C.Structure):
    _fields_ = [("struAddress", NET_EHOME_IPADDRESS), ("fnCB", DEVICE_REGISTER_CB), ("pUserData", C.c_void_p),
                ("byRes", BYTE * 32)]


class NET_EHOME_DEV_REG_INFO(C.Structure):
    _fields_ = [
        ("dwSize", DWORD), ("dwNetUnitType", DWORD),
        ("byDeviceID", C.c_char * MAX_DEVICE_ID_LEN), ("byFirmwareVersion", C.c_char * 24),
        ("struDevAdd", NET_EHOME_IPADDRESS), ("dwDevType", DWORD), ("dwManufacture", DWORD),
        ("byPassWord", C.c_char * 32), ("sDeviceSerial", C.c_char * 12),
        ("byReliableTransmission", BYTE), ("byWebSocketTransmission", BYTE), ("bySupportRedirect", BYTE),
        ("byDevProtocolVersion", C.c_char * 6), ("bySessionKey", BYTE * 16), ("byMarketType", BYTE),
        ("byRes", BYTE * 26),
    ]


class NET_EHOME_DEV_REG_INFO_V12(C.Structure):
    _fields_ = [("struRegInfo", NET_EHOME_DEV_REG_INFO), ("struRegAddr", NET_EHOME_IPADDRESS),
                ("sDevName", C.c_char * 64), ("byDeviceFullSerial", C.c_char * 64), ("byRes", BYTE * 128)]


class NET_EHOME_BLACKLIST_SEVER(C.Structure):
    _fields_ = [("struAdd", NET_EHOME_IPADDRESS), ("byServerName", C.c_char * 32), ("byUserName", C.c_char * 32),
                ("byPassWord", C.c_char * 32), ("byRes", BYTE * 64)]


class NET_EHOME_SERVER_INFO_V50(C.Structure):
    _fields_ = [
        ("dwSize", DWORD), ("dwKeepAliveSec", DWORD), ("dwTimeOutCount", DWORD),
        ("struTCPAlarmSever", NET_EHOME_IPADDRESS), ("struUDPAlarmSever", NET_EHOME_IPADDRESS),
        ("dwAlarmServerType", DWORD),
        ("struNTPSever", NET_EHOME_IPADDRESS), ("dwNTPInterval", DWORD),
        ("struPictureSever", NET_EHOME_IPADDRESS), ("dwPicServerType", DWORD),
        ("struBlackListServer", NET_EHOME_BLACKLIST_SEVER), ("struRedirectSever", NET_EHOME_IPADDRESS),
        ("byClouldAccessKey", C.c_char * 64), ("byClouldSecretKey", C.c_char * 64),
        ("byClouldHttps", BYTE), ("byRes1", BYTE * 3),
        ("dwAlarmKeepAliveSec", DWORD), ("dwAlarmTimeOutCount", DWORD), ("dwClouldPoolId", DWORD),
        ("byRes", BYTE * 368),
    ]


class NET_EHOME_DEV_SESSIONKEY(C.Structure):
    _fields_ = [("sDeviceID", C.c_char * MAX_DEVICE_ID_LEN), ("sSessionKey", BYTE * 16)]


class NET_EHOME_PTXML_PARAM(C.Structure):
    _fields_ = [
        ("pRequestUrl", C.c_void_p), ("dwRequestUrlLen", DWORD),
        ("pCondBuffer", C.c_void_p), ("dwCondSize", DWORD),
        ("pInBuffer", C.c_void_p), ("dwInSize", DWORD),
        ("pOutBuffer", C.c_void_p), ("dwOutSize", DWORD),
        ("dwReturnedXMLLen", DWORD), ("dwRecvTimeOut", DWORD), ("dwHandle", DWORD),
        ("byRes", BYTE * 24),
    ]


class NET_EHOME_ALARM_MSG(C.Structure):
    _fields_ = [
        ("dwAlarmType", DWORD), ("pAlarmInfo", C.c_void_p), ("dwAlarmInfoLen", DWORD),
        ("pXmlBuf", C.c_void_p), ("dwXmlBufLen", DWORD), ("sSerialNumber", C.c_char * 12),
        ("pHttpUrl", C.c_void_p), ("dwHttpUrlLen", DWORD), ("byRes", BYTE * 12),
    ]


EHOME_MSG_CB = C.CFUNCTYPE(BOOL, LONG, C.POINTER(NET_EHOME_ALARM_MSG), C.c_void_p)


class NET_EHOME_ALARM_LISTEN_PARAM(C.Structure):
    _fields_ = [("struAddress", NET_EHOME_IPADDRESS), ("fnMsgCb", EHOME_MSG_CB), ("pUserData", C.c_void_p),
                ("byProtocolType", BYTE), ("byUseCmsPort", BYTE), ("byUseThreadPool", BYTE), ("byRes", BYTE * 29)]


# Storage service (SS). The terminal uploads the event picture to SS first and only then sends the alarm, so the
# gateway must run SS even though CRM does not need the pictures.
SS_STORAGE_CB = C.CFUNCTYPE(BOOL, LONG, C.c_char_p, C.c_void_p, DWORD, C.c_void_p, C.c_void_p)
SS_MSG_CB = C.CFUNCTYPE(BOOL, LONG, C.c_int, C.c_void_p, DWORD, C.c_void_p, DWORD, C.c_void_p)
SS_INIT_CFG_SDK_PATH = 1
SS_INIT_CFG_PUBLIC_IP_PORT = 3
SS_INIT_CFG_LIBEAY_PATH = 4
SS_INIT_CFG_SSLEAY_PATH = 5
SS_INIT_CFG_SQLITE3_PATH = 6
PIC_SERVER_TYPE_CLOUD = 2  # NET_EHOME_SERVER_INFO_V50.dwPicServerType, as accepted by the DS-K1T670 over ISUP 5.0


class NET_EHOME_SS_LISTEN_PARAM(C.Structure):
    _fields_ = [
        ("struAddress", NET_EHOME_IPADDRESS), ("szKMS_UserName", C.c_char * 512), ("szKMS_Password", C.c_char * 512),
        ("fnSStorageCb", SS_STORAGE_CB), ("fnSSMsgCb", SS_MSG_CB),
        ("szAccessKey", C.c_char * 64), ("szSecretKey", C.c_char * 64), ("pUserData", C.c_void_p),
        ("byHttps", BYTE), ("byRes1", BYTE * 3), ("fnSSRWCb", C.c_void_p), ("fnSSRWCbEx", C.c_void_p),
        ("bySecurityMode", BYTE), ("byRes", BYTE * 51),
    ]


def resolve_ipv4(host: str) -> str:
    """ISUP_PUBLIC_HOST may be a domain name, but the SDK address fields (alarm / picture server handed to the terminal,
    SS public address) take an IPv4 only. Resolved once at start: after a DNS change, restart the gateway."""
    host = host.strip()
    if not host:
        return ""
    try:
        return str(ipaddress.IPv4Address(host))
    except ValueError:
        return socket.gethostbyname(host)


def ip_address(ip: str, port: int) -> NET_EHOME_IPADDRESS:
    a = NET_EHOME_IPADDRESS()
    a.szIP = ip.encode("ascii")
    a.wPort = port
    return a


class IsupSdk:
    """Loads libHCISUPCMS + libHCISUPAlarm from sdk_dir and declares the functions the gateway calls."""

    def __init__(self, sdk_dir: str | Path):
        self.dir = Path(sdk_dir).resolve()
        self.cms = C.CDLL(str(self.dir / "libHCISUPCMS.so"))
        self.alarm = C.CDLL(str(self.dir / "libHCISUPAlarm.so"))
        self.ss = C.CDLL(str(self.dir / "libHCISUPSS.so"))
        self._declare()

    def _declare(self) -> None:
        cms, alarm = self.cms, self.alarm
        for lib, prefix in ((cms, "NET_ECMS_"), (alarm, "NET_EALARM_")):
            getattr(lib, prefix + "SetSDKInitCfg").argtypes = [C.c_int, C.c_void_p]
            getattr(lib, prefix + "SetSDKInitCfg").restype = BOOL
            getattr(lib, prefix + "SetSDKLocalCfg").argtypes = [C.c_int, C.c_void_p]
            getattr(lib, prefix + "SetSDKLocalCfg").restype = BOOL
            getattr(lib, prefix + "Init").restype = BOOL
            getattr(lib, prefix + "Fini").restype = BOOL
            getattr(lib, prefix + "GetLastError").restype = DWORD
            getattr(lib, prefix + "SetLogToFile").argtypes = [DWORD, C.c_char_p, BOOL]
            getattr(lib, prefix + "SetLogToFile").restype = BOOL
            getattr(lib, prefix + "SetDeviceSessionKey").argtypes = [C.POINTER(NET_EHOME_DEV_SESSIONKEY)]
            getattr(lib, prefix + "SetDeviceSessionKey").restype = BOOL
        cms.NET_ECMS_StartListen.argtypes = [C.POINTER(NET_EHOME_CMS_LISTEN_PARAM)]
        cms.NET_ECMS_StartListen.restype = LONG
        cms.NET_ECMS_StopListen.argtypes = [LONG]
        cms.NET_ECMS_StopListen.restype = BOOL
        cms.NET_ECMS_ISAPIPassThrough.argtypes = [LONG, C.POINTER(NET_EHOME_PTXML_PARAM)]
        cms.NET_ECMS_ISAPIPassThrough.restype = BOOL
        alarm.NET_EALARM_StartListen.argtypes = [C.POINTER(NET_EHOME_ALARM_LISTEN_PARAM)]
        alarm.NET_EALARM_StartListen.restype = LONG
        alarm.NET_EALARM_StopListen.argtypes = [LONG]
        alarm.NET_EALARM_StopListen.restype = BOOL
        ss = self.ss
        ss.NET_ESS_SetSDKInitCfg.argtypes = [C.c_int, C.c_void_p]
        ss.NET_ESS_SetSDKInitCfg.restype = BOOL
        ss.NET_ESS_Init.restype = BOOL
        ss.NET_ESS_GetLastError.restype = DWORD
        ss.NET_ESS_StartListen.argtypes = [C.POINTER(NET_EHOME_SS_LISTEN_PARAM)]
        ss.NET_ESS_StartListen.restype = LONG

    def init(self, log_dir: str | None = None) -> None:
        # The SDK needs OpenSSL 1.1 (ISUP 5.0 encryption). Some SDK packages also carry an older libcrypto.so /
        # libssl.so; mixing versions breaks the alarm channel, so point at the .so.1.1 files explicitly.
        crypto = C.create_string_buffer(str(self.dir / "libcrypto.so.1.1").encode(), 256)
        ssl = C.create_string_buffer(str(self.dir / "libssl.so.1.1").encode(), 256)
        com = C.create_string_buffer(str(self.dir / "HCAapSDKCom").encode(), 256)
        for lib, prefix in ((self.cms, "NET_ECMS_"), (self.alarm, "NET_EALARM_")):
            getattr(lib, prefix + "SetSDKInitCfg")(INIT_CFG_LIBEAY_PATH, C.cast(crypto, C.c_void_p))
            getattr(lib, prefix + "SetSDKInitCfg")(INIT_CFG_SSLEAY_PATH, C.cast(ssl, C.c_void_p))
            if not getattr(lib, prefix + "Init")():
                raise RuntimeError(f"{prefix}Init failed, error {getattr(lib, prefix + 'GetLastError')()}")
            getattr(lib, prefix + "SetSDKLocalCfg")(LOCAL_CFG_COM_PATH, C.cast(com, C.c_void_p))
            if log_dir:
                Path(log_dir).mkdir(parents=True, exist_ok=True)
                getattr(lib, prefix + "SetLogToFile")(1, log_dir.encode(), 0)  # 1 = errors only
        # Keep the path buffers alive: the SDK may hold on to the pointers.
        self._init_buffers = (crypto, ssl, com)

    def init_ss(self, public_ip: str, public_port: int, work_dir: str) -> None:
        """work_dir: writable folder; SS keeps its PictrueStorageServer.db there (default would be the SDK folder)."""
        Path(work_dir).mkdir(parents=True, exist_ok=True)
        work = C.create_string_buffer(str(Path(work_dir).resolve()).rstrip("/").encode() + b"/", 256)
        sqlite = C.create_string_buffer(str(self.dir / "libsqlite3.so").encode(), 256)
        self.ss.NET_ESS_SetSDKInitCfg(SS_INIT_CFG_SDK_PATH, C.cast(work, C.c_void_p))
        self.ss.NET_ESS_SetSDKInitCfg(SS_INIT_CFG_LIBEAY_PATH, C.cast(self._init_buffers[0], C.c_void_p))
        self.ss.NET_ESS_SetSDKInitCfg(SS_INIT_CFG_SSLEAY_PATH, C.cast(self._init_buffers[1], C.c_void_p))
        self.ss.NET_ESS_SetSDKInitCfg(SS_INIT_CFG_SQLITE3_PATH, C.cast(sqlite, C.c_void_p))
        if not self.ss.NET_ESS_Init():
            raise RuntimeError(f"NET_ESS_Init failed, error {self.ss.NET_ESS_GetLastError()}")
        public = ip_address(public_ip, public_port)  # address the terminal uploads to (NAT / public IP); after Init
        if not self.ss.NET_ESS_SetSDKInitCfg(SS_INIT_CFG_PUBLIC_IP_PORT, C.cast(C.byref(public), C.c_void_p)):
            raise RuntimeError(f"NET_ESS public address failed, error {self.ss.NET_ESS_GetLastError()}")
        self._ss_buffers = (work, sqlite, public)

    def cms_error(self) -> int:
        return int(self.cms.NET_ECMS_GetLastError())

    def alarm_error(self) -> int:
        return int(self.alarm.NET_EALARM_GetLastError())
