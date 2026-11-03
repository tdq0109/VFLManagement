"""Một lượt check-in tại kiosk: máy trạng thái chạy ở SERVER, kiosk chỉ gửi khung hình.

    nhin-thang ──(nhìn thẳng đủ GIU_YEN_GIAY → nhận ra hội viên)──▶ xong

Chỉ khi bật THU_THACH_QUAY mới có thêm bước quay đầu (chặn được ảnh tĩnh):

    nhin-thang ──(nhận ra hội viên)────────────────────────────────▶ quay
    quay       ──(quay đầu đúng phía thử thách ngẫu nhiên)────────▶ quay-lai
    quay-lai   ──(nhìn thẳng lại, vẫn đúng người đó)──────────────▶ xong

MiniFAS chấm từng khung nhưng chỉ chặn khi đã đặt NGUONG_THAT. Mất mặt hoặc mặt "nhảy" chỗ giữa
chừng thì làm lại từ đầu — để không ghép khung của hai người vào một lượt.

Kiosk không bao giờ tự quyết: nó chỉ hiển thị thông điệp server trả về.
"""

from __future__ import annotations

import random
import secrets
import time
from dataclasses import dataclass, field

import numpy as np

from . import cau_hinh as ch
from .kho import HoiVien, Kho
from .nhan_dien import KetQuaKhung

THONG_DIEP_QUAY = {"trai": "Quay mặt sang TRÁI của bạn", "phai": "Quay mặt sang PHẢI của bạn"}


def _iou(a: tuple[int, int, int, int], b: tuple[int, int, int, int]) -> float:
    ax2, ay2, bx2, by2 = a[0] + a[2], a[1] + a[3], b[0] + b[2], b[1] + b[3]
    rong = max(0, min(ax2, bx2) - max(a[0], b[0]))
    cao = max(0, min(ay2, by2) - max(a[1], b[1]))
    giao = rong * cao
    hop = a[2] * a[3] + b[2] * b[3] - giao
    return giao / hop if hop > 0 else 0.0


@dataclass
class Phien:
    id: str = field(default_factory=lambda: secrets.token_urlsafe(12))
    thu_thach: str = field(default_factory=lambda: random.choice(["trai", "phai"]))
    bat_dau: float = field(default_factory=time.monotonic)
    buoc: str = "nhin-thang"
    vectors: list[np.ndarray] = field(default_factory=list)
    bat_dau_giu: float | None = None
    so_khung_khong_mat: int = 0
    so_khung_gia: int = 0
    diem_that: list[float] = field(default_factory=list)  # để đo/chỉnh ngưỡng, kể cả khi chưa bật chặn
    hop_truoc: tuple[int, int, int, int] | None = None
    ung_vien: HoiVien | None = None
    diem_khop: float = 0.0
    ly_do_that_bai: str | None = None

    @property
    def ket_thuc(self) -> bool:
        return self.buoc in ("xong", "that-bai")

    def can_vector(self) -> bool:
        return self.buoc in ("nhin-thang", "quay-lai")

    def _that_bai(self, ma: str) -> None:
        self.buoc, self.ly_do_that_bai = "that-bai", ma

    def _lam_lai(self) -> None:
        self.buoc, self.vectors, self.ung_vien, self.hop_truoc = "nhin-thang", [], None, None
        self.bat_dau_giu = None

    def _xong(self) -> str:
        self.buoc = "xong"
        return f"Xin chào {self.ung_vien.ho_ten}!"

    def xu_ly(self, kq: KetQuaKhung, kho: Kho) -> str:
        """Nhận một khung đã phân tích, đổi trạng thái, trả thông điệp cho khách."""
        if self.ket_thuc:
            return ""
        if time.monotonic() - self.bat_dau > ch.THOI_GIAN_PHIEN_GIAY:
            self._that_bai("het-gio")
            return "Hết thời gian. Vui lòng thử lại."

        mat = kq.mat
        if mat is None:
            # Lỡ một hai khung (mờ, che tay) lúc đang nhìn thì bỏ qua; mất hẳn là người đã đi.
            self.so_khung_khong_mat += 1
            if self.buoc != "nhin-thang" or self.so_khung_khong_mat >= 3:
                self._lam_lai()
                self.bat_dau = time.monotonic()  # chưa có ai đứng trước camera thì chưa tính giờ
            return "Nhìn vào camera để check-in"
        self.so_khung_khong_mat = 0
        if kq.co_mat_thu_hai:
            self._lam_lai()
            return "Chỉ một người đứng trước camera"
        if self.hop_truoc is not None and _iou(self.hop_truoc, mat.hop) < 0.2:
            self._lam_lai()  # mặt nhảy chỗ: có thể đã đổi người / đổi ảnh
            self.hop_truoc = mat.hop
            return "Giữ yên khuôn mặt trong khung"
        self.hop_truoc = mat.hop

        if min(mat.hop[2], mat.hop[3]) < 90:
            return "Lại gần camera hơn"
        if mat.do_sang < ch.DO_SANG_TOI_THIEU:
            return "Khuôn mặt quá tối — đứng ra chỗ sáng hơn"
        if mat.do_net < ch.DO_NET_TOI_THIEU:
            return "Ảnh bị nhoè — đứng yên một chút"

        # Chống giả (khi đã bật NGUONG_THAT) chấm ở mọi bước, nhưng mặt nghiêng làm MiniFAS kém
        # (>30°), nên ở bước "quay" chỉ đếm khi gần như nhìn thẳng.
        if abs(mat.huong) <= ch.DA_QUAY:
            self.diem_that.append(mat.diem_that)
        if ch.NGUONG_THAT is not None and abs(mat.huong) <= ch.DA_QUAY:
            if mat.diem_that < ch.NGUONG_THAT:
                self.so_khung_gia += 1
                if self.so_khung_gia >= ch.SO_KHUNG_GIA_DE_TU_CHOI:
                    self._that_bai("nghi-gia-mao")
                    return "Không xác nhận được người thật. Mời gặp lễ tân."
                return "Đang kiểm tra…"
            self.so_khung_gia = 0

        if self.buoc == "nhin-thang":
            if abs(mat.huong) > ch.NHIN_CAMERA or mat.vector is None:
                return "Nhìn thẳng vào camera"
            self.vectors.append(mat.vector)
            if self.bat_dau_giu is None:
                self.bat_dau_giu = time.monotonic()
            if (len(self.vectors) < ch.SO_KHUNG_NHIN_THANG
                    or time.monotonic() - self.bat_dau_giu < ch.GIU_YEN_GIAY):
                return "Giữ yên…"
            tb = np.mean(self.vectors, axis=0)
            tb /= max(float(np.linalg.norm(tb)), 1e-9)
            k = kho.khop(tb)
            self.diem_khop = k.diem
            if k.hoi_vien is None or k.diem < ch.NGUONG_KHOP or k.diem - k.diem_nhi < ch.BIEN_CACH:
                self._that_bai("khong-nhan-ra")
                return "Chưa nhận ra bạn. Mời quét QR hoặc gặp lễ tân."
            self.ung_vien = k.hoi_vien
            if not ch.THU_THACH_QUAY:
                return self._xong()
            self.buoc = "quay"
            return THONG_DIEP_QUAY[self.thu_thach]

        if self.buoc == "quay":
            dung_phia = mat.huong > ch.DA_QUAY if self.thu_thach == "trai" else mat.huong < -ch.DA_QUAY
            sai_phia = mat.huong < -ch.DA_QUAY if self.thu_thach == "trai" else mat.huong > ch.DA_QUAY
            if dung_phia:
                self.buoc = "quay-lai"
                return "Tốt. Nhìn thẳng lại vào camera"
            if sai_phia:
                return "Quay sang phía còn lại"
            return THONG_DIEP_QUAY[self.thu_thach]

        # quay-lai: nhìn thẳng lại và phải vẫn là người vừa nhận ra.
        if abs(mat.huong) > ch.NHIN_THANG or mat.vector is None:
            return "Nhìn thẳng lại vào camera"
        mau = kho.vector_cua(self.ung_vien.ma) if self.ung_vien else None
        if mau is None or float(mau @ mat.vector) < ch.NGUONG_KHOP:
            self._lam_lai()
            return "Khuôn mặt thay đổi — làm lại từ đầu"
        return self._xong()
