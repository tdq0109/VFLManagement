"""Phân tích một khung hình: tìm mặt (YuNet), hướng đầu, chống ảnh giả (MiniFAS), vector (SFace).

Mọi thứ chạy CPU, không lưu ảnh: khung hình vào, chỉ con số và vector đi ra.
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort

THU_MUC_MO_HINH = Path(__file__).resolve().parent.parent / "models"

# Mặt nhỏ hơn mức này thì cả chống giả lẫn nhận diện đều kém (MiniFAS cần mặt >= 64 px).
CANH_MAT_TOI_THIEU = 90


@dataclass
class KhuonMat:
    hop: tuple[int, int, int, int]  # x, y, w, h
    diem_tim: float
    # Hướng đầu trái/phải ước từ 5 điểm mốc: (mũi - giữa hai mắt) / khoảng cách hai mắt.
    # Ảnh KHÔNG lật gương: > 0 là khách quay sang TRÁI của chính họ, < 0 là sang phải.
    huong: float
    # Hiệu logit thật - giả của MiniFAS; >= 0 là "thật" ở ngưỡng mặc định 0.5.
    diem_that: float
    do_net: float  # phương sai Laplacian của vùng mặt — thấp là ảnh nhoè
    do_sang: float  # độ sáng trung bình vùng mặt, 0..255
    vector: np.ndarray | None = None  # 128 chiều, đã chuẩn hoá; chỉ tính khi được yêu cầu


@dataclass
class KetQuaKhung:
    mat: KhuonMat | None
    so_mat: int
    # Có mặt thứ hai đủ lớn (>= 50% diện tích mặt chính): có thể là người khác chen vào.
    co_mat_thu_hai: bool


class BoNhanDien:
    def __init__(self, thu_muc: Path = THU_MUC_MO_HINH) -> None:
        self._tim = cv2.FaceDetectorYN.create(
            str(thu_muc / "face_detection_yunet_2023mar.onnx"), "", (320, 320), 0.8, 0.3, 20)
        self._nhan = cv2.FaceRecognizerSF.create(str(thu_muc / "face_recognition_sface_2021dec.onnx"), "")
        tuy_chon = ort.SessionOptions()
        tuy_chon.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        self._gia = ort.InferenceSession(str(thu_muc / "antispoof_minifas_128.onnx"), tuy_chon,
                                         providers=["CPUExecutionProvider"])
        self._ten_vao_gia = self._gia.get_inputs()[0].name

    def phan_tich(self, anh_bgr: np.ndarray, tinh_vector: bool) -> KetQuaKhung:
        cao, rong = anh_bgr.shape[:2]
        self._tim.setInputSize((rong, cao))
        _, mats = self._tim.detect(anh_bgr)
        if mats is None or len(mats) == 0:
            return KetQuaKhung(None, 0, False)

        dien_tich = mats[:, 2] * mats[:, 3]
        thu_tu = np.argsort(-dien_tich)
        chinh = mats[thu_tu[0]]
        co_mat_thu_hai = len(mats) > 1 and dien_tich[thu_tu[1]] >= 0.5 * dien_tich[thu_tu[0]]

        x, y, w, h = (int(round(v)) for v in chinh[:4])
        moc = chinh[4:14].reshape(5, 2)  # mắt phải, mắt trái, mũi, khoé miệng phải, trái
        giua_mat = (moc[0] + moc[1]) / 2
        khoang_mat = max(float(np.linalg.norm(moc[1] - moc[0])), 1.0)
        huong = float((moc[2][0] - giua_mat[0]) / khoang_mat)

        vung = anh_bgr[max(0, y):max(0, y) + h, max(0, x):max(0, x) + w]
        xam = cv2.cvtColor(vung, cv2.COLOR_BGR2GRAY) if vung.size else np.zeros((1, 1), np.uint8)

        mat = KhuonMat(
            hop=(x, y, w, h),
            diem_tim=float(chinh[14]),
            huong=huong,
            diem_that=self._diem_that(anh_bgr, (x, y, w, h)),
            do_net=float(cv2.Laplacian(xam, cv2.CV_64F).var()),
            do_sang=float(xam.mean()),
        )
        if tinh_vector:
            can = self._nhan.alignCrop(anh_bgr, chinh)
            v = self._nhan.feature(can).flatten().astype(np.float32)
            mat.vector = v / max(float(np.linalg.norm(v)), 1e-9)
        return KetQuaKhung(mat, len(mats), bool(co_mat_thu_hai))

    def _diem_that(self, anh_bgr: np.ndarray, hop: tuple[int, int, int, int]) -> float:
        """Đúng tiền xử lý lúc huấn luyện MiniFAS: nới hộp 1.5x, vuông, viền phản chiếu, RGB, 128, /255."""
        x, y, w, h = hop
        canh = int(max(w, h) * 1.5)
        cx, cy = x + w / 2, y + h / 2
        x0, y0 = int(cx - canh / 2), int(cy - canh / 2)
        cao, rong = anh_bgr.shape[:2]
        cat = anh_bgr[max(0, y0):min(cao, y0 + canh), max(0, x0):min(rong, x0 + canh)]
        if cat.size == 0:
            return -99.0
        cat = cv2.copyMakeBorder(cat, max(0, -y0), max(0, y0 + canh - cao), max(0, -x0),
                                 max(0, x0 + canh - rong), cv2.BORDER_REFLECT_101)
        cat = cv2.cvtColor(cat, cv2.COLOR_BGR2RGB)
        noi_suy = cv2.INTER_LANCZOS4 if cat.shape[0] < 128 else cv2.INTER_AREA
        cat = cv2.resize(cat, (128, 128), interpolation=noi_suy)
        dau_vao = (cat.transpose(2, 0, 1).astype(np.float32) / 255.0)[None]
        logit = self._gia.run(None, {self._ten_vao_gia: dau_vao})[0][0]
        return float(logit[0] - logit[1])


def giai_ma_anh(du_lieu: bytes) -> np.ndarray | None:
    anh = cv2.imdecode(np.frombuffer(du_lieu, np.uint8), cv2.IMREAD_COLOR)
    return anh
