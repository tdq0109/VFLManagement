"""Cầu nối tuỳ chọn sang ERP: nhận ra hội viên xong thì gọi đúng lệnh vào cửa của quầy lễ tân.

POST {ERP_URL}/api/v1/check-in/vao-cua  {khachId, locationId, quyen: null, idempotencyKey}

ERP vẫn là nơi quyết định cho vào hay không (CHK-02..06: gói, giờ, CLB, trùng lượt) — kiosk chỉ
thay bước "lễ tân tìm khách". Bỏ trống ERP_URL thì POC chỉ hiện kết quả nhận diện.

POC dùng token của một tài khoản lễ tân (ERP_TOKEN) vì ERP chưa có khái niệm "thiết bị".
Bản thật cần tài khoản thiết bị riêng theo CLB — không dùng token người thật trên kiosk.
"""

from __future__ import annotations

import json
import os
import urllib.error
import urllib.request

ERP_URL = os.environ.get("ERP_URL", "").rstrip("/")
ERP_TOKEN = os.environ.get("ERP_TOKEN", "")
ERP_LOCATION_ID = os.environ.get("ERP_LOCATION_ID", "")


def da_cau_hinh() -> bool:
    return bool(ERP_URL and ERP_TOKEN and ERP_LOCATION_ID)


def vao_cua(khach_id: str, idempotency_key: str) -> dict:
    than = json.dumps({"khachId": khach_id, "locationId": ERP_LOCATION_ID, "quyen": None,
                       "idempotencyKey": f"face-{idempotency_key}"}).encode()
    yeu_cau = urllib.request.Request(
        f"{ERP_URL}/api/v1/check-in/vao-cua", data=than, method="POST",
        headers={"Content-Type": "application/json", "Authorization": f"Bearer {ERP_TOKEN}"})
    try:
        with urllib.request.urlopen(yeu_cau, timeout=10) as r:
            return json.loads(r.read())
    except urllib.error.HTTPError as e:
        return {"ketQua": "loi", "lyDo": f"ERP trả {e.code}: {e.read()[:300].decode(errors='replace')}"}
    except OSError as e:
        return {"ketQua": "loi", "lyDo": f"Không gọi được ERP: {e}"}
