"""Tải 3 mô hình ONNX của POC vào thư mục models/ (không đưa vào git).

Chỉ dùng mô hình có license cho phép thương mại:
  - YuNet (tìm mặt)          — OpenCV Zoo, MIT
  - SFace (vector khuôn mặt) — OpenCV Zoo, Apache 2.0
  - MiniFAS (chống ảnh giả)  — facenox/face-antispoof-onnx (bản INT8), Apache 2.0

KHÔNG thay bằng mô hình buffalo_l / antelopev2 của InsightFace: trọng số chỉ cho nghiên cứu.

Chạy:  .venv\\Scripts\\python.exe tai_mo_hinh.py
"""

import hashlib
import sys
import urllib.request
from pathlib import Path

THU_MUC = Path(__file__).parent / "models"

MO_HINH = {
    "face_detection_yunet_2023mar.onnx": (
        "https://huggingface.co/opencv/face_detection_yunet/resolve/main/face_detection_yunet_2023mar.onnx",
        "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4",
    ),
    "face_recognition_sface_2021dec.onnx": (
        "https://huggingface.co/opencv/face_recognition_sface/resolve/main/face_recognition_sface_2021dec.onnx",
        "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79",
    ),
    "antispoof_minifas_128.onnx": (
        "https://raw.githubusercontent.com/facenox/face-antispoof-onnx/main/models/best_model_quantized.onnx",
        "fde20585635cae62ed1d41796f76b6f8bc4b92cd91ec1cf0f1bc6485d2d587a9",
    ),
}


def sha256(p: Path) -> str:
    h = hashlib.sha256()
    with p.open("rb") as f:
        for khoi in iter(lambda: f.read(1 << 20), b""):
            h.update(khoi)
    return h.hexdigest()


def main() -> int:
    THU_MUC.mkdir(exist_ok=True)
    loi = 0
    for ten, (url, mong_doi) in MO_HINH.items():
        dich = THU_MUC / ten
        if not dich.exists():
            print(f"Tải {ten} …")
            urllib.request.urlretrieve(url, dich)
        thuc = sha256(dich)
        if mong_doi and thuc != mong_doi:
            print(f"  SAI SHA-256 {ten}: {thuc}")
            dich.unlink()
            loi += 1
        else:
            print(f"  {ten}  {dich.stat().st_size:>10,} B  sha256={thuc[:16]}…")
    return loi


if __name__ == "__main__":
    sys.exit(main())
