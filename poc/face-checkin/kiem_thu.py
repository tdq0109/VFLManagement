"""Kiểm thử POC không cần webcam.

  .venv\\Scripts\\python.exe -m unittest kiem_thu -v

Phần máy trạng thái dùng khung giả lập. Phần mô hình chạy khi có ảnh mẫu OpenCV
(lena.jpg, messi5.jpg) trong thư mục ANH_MAU — tải từ github.com/opencv/opencv/tree/4.x/samples/data.
"""

from __future__ import annotations

import os
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

import numpy as np

from app import cau_hinh as ch
from app.kho import Kho
from app.nhan_dien import KetQuaKhung, KhuonMat
from app.phien import Phien

ANH_MAU = Path(os.environ.get("ANH_MAU", "anh-mau"))


def _vec(hat: int) -> np.ndarray:
    v = np.random.default_rng(hat).normal(size=128).astype(np.float32)
    return v / np.linalg.norm(v)


def _khung(vector=None, huong=0.0, that=3.0, hop=(200, 150, 160, 200), them_mat=False) -> KetQuaKhung:
    return KetQuaKhung(KhuonMat(hop, 0.95, huong, that, 300.0, 120.0, vector), 2 if them_mat else 1, them_mat)


class MayTrangThai(unittest.TestCase):
    def setUp(self) -> None:
        self.tam = tempfile.TemporaryDirectory()
        self.kho = Kho(Path(self.tam.name) / "kho.db")
        self.an = _vec(1)
        self.kho.luu("HV-1", "Nguyễn An", "101", self.an, 5)
        self.kho.luu("HV-2", "Trần Bình", None, _vec(2), 5)
        vua = mock.patch.object(ch, "GIU_YEN_GIAY", 0.0)  # khung giả lập chạy tức thì
        vua.start()
        self.addCleanup(vua.stop)

    def tearDown(self) -> None:
        self.kho._db.close()
        self.tam.cleanup()

    def _chay(self, p: Phien, *khung: KetQuaKhung) -> str:
        tin = ""
        for k in khung:
            tin = p.xu_ly(k, self.kho)
        return tin

    def test_chi_nhin_camera_la_xong(self) -> None:
        p = Phien()
        tin = self._chay(p, *[_khung(self.an)] * ch.SO_KHUNG_NHIN_THANG)
        self.assertEqual(p.buoc, "xong")
        self.assertEqual(p.ung_vien.ma, "HV-1")
        self.assertIn("Nguyễn An", tin)

    def test_hoi_lech_van_qua_nhung_quay_han_thi_khong(self) -> None:
        p = Phien()
        self._chay(p, *[_khung(self.an, huong=0.6)] * ch.SO_KHUNG_NHIN_THANG)
        self.assertEqual(p.buoc, "nhin-thang")
        self._chay(p, *[_khung(self.an, huong=0.25)] * ch.SO_KHUNG_NHIN_THANG)
        self.assertEqual(p.buoc, "xong")

    def test_nhin_chua_du_lau_thi_chua_xong(self) -> None:
        p = Phien()
        with mock.patch.object(ch, "GIU_YEN_GIAY", 1.0), mock.patch.object(time, "monotonic") as gio:
            gio.return_value = p.bat_dau
            self._chay(p, *[_khung(self.an)] * 5)  # đi ngang qua: nhiều khung nhưng chưa đủ thời gian
            self.assertEqual(p.buoc, "nhin-thang")
            gio.return_value = p.bat_dau + 1.1
            self._chay(p, _khung(self.an))
        self.assertEqual(p.buoc, "xong")

    def test_chua_co_ai_thi_khong_het_gio(self) -> None:
        p = Phien()
        with mock.patch.object(time, "monotonic") as gio:
            for _ in range(10):  # tổng cộng vượt xa THOI_GIAN_PHIEN_GIAY
                gio.return_value = p.bat_dau + 10
                self._chay(p, KetQuaKhung(None, 0, False))
        self.assertEqual(p.buoc, "nhin-thang")

    def test_lo_mot_khung_khong_lam_lai_nhung_roi_di_thi_lam_lai(self) -> None:
        trong = KetQuaKhung(None, 0, False)
        p = Phien()
        self._chay(p, _khung(self.an), trong, _khung(self.an))
        self.assertEqual(len(p.vectors), 2)
        self._chay(p, trong, trong, trong)
        self.assertEqual(p.vectors, [])

    @mock.patch.object(ch, "THU_THACH_QUAY", True)
    def test_bat_quay_dau_thi_du_luong(self) -> None:
        p = Phien(thu_thach="trai")
        self._chay(p, *[_khung(self.an)] * 3)
        self.assertEqual(p.buoc, "quay")
        self.assertEqual(p.ung_vien.ma, "HV-1")
        self._chay(p, _khung(huong=+0.6))  # > 0 = quay sang trái của khách
        self.assertEqual(p.buoc, "quay-lai")
        tin = self._chay(p, _khung(self.an))
        self.assertEqual(p.buoc, "xong")
        self.assertIn("Nguyễn An", tin)

    @mock.patch.object(ch, "THU_THACH_QUAY", True)
    def test_quay_sai_phia_khong_qua(self) -> None:
        p = Phien(thu_thach="phai")
        self._chay(p, *[_khung(self.an)] * 3, _khung(huong=+0.6))
        self.assertEqual(p.buoc, "quay")
        self._chay(p, _khung(huong=-0.6))
        self.assertEqual(p.buoc, "quay-lai")

    def test_nguoi_la_khong_nhan_ra(self) -> None:
        p = Phien()
        self._chay(p, *[_khung(_vec(99))] * 3)
        self.assertEqual((p.buoc, p.ly_do_that_bai), ("that-bai", "khong-nhan-ra"))

    def test_anh_gia_bi_tu_choi_khi_bat_nguong(self) -> None:
        p = Phien()
        with mock.patch.object(ch, "NGUONG_THAT", 0.0):
            self._chay(p, *[_khung(self.an, that=-2.0)] * ch.SO_KHUNG_GIA_DE_TU_CHOI)
        self.assertEqual((p.buoc, p.ly_do_that_bai), ("that-bai", "nghi-gia-mao"))

    def test_chua_bat_nguong_thi_chi_do(self) -> None:
        p = Phien()
        with mock.patch.object(ch, "NGUONG_THAT", None):
            self._chay(p, *[_khung(self.an, that=-2.0)] * 3)
        self.assertEqual(p.buoc, "xong")
        self.assertEqual(p.diem_that, [-2.0] * 3)

    @mock.patch.object(ch, "THU_THACH_QUAY", True)
    def test_doi_nguoi_sau_khi_quay_thi_lam_lai(self) -> None:
        p = Phien(thu_thach="trai")
        self._chay(p, *[_khung(self.an)] * 3, _khung(huong=+0.6))
        self._chay(p, _khung(_vec(2)))  # quay lại là mặt khác (cùng chỗ)
        self.assertEqual(p.buoc, "nhin-thang")

    @mock.patch.object(ch, "THU_THACH_QUAY", True)
    def test_mat_nhay_cho_thi_lam_lai(self) -> None:
        p = Phien(thu_thach="trai")
        self._chay(p, *[_khung(self.an)] * 3)
        self._chay(p, _khung(huong=+0.6, hop=(450, 150, 160, 200)))
        self.assertEqual(p.buoc, "nhin-thang")

    def test_hai_nguoi_thi_khong_chay(self) -> None:
        p = Phien()
        self._chay(p, *[_khung(self.an, them_mat=True)] * 5)
        self.assertEqual(p.buoc, "nhin-thang")

    def test_het_gio(self) -> None:
        p = Phien()
        with mock.patch.object(time, "monotonic", return_value=p.bat_dau + ch.THOI_GIAN_PHIEN_GIAY + 1):
            self._chay(p, _khung(self.an))
        self.assertEqual(p.ly_do_that_bai, "het-gio")

    def test_khop_doi_bien_cach(self) -> None:
        # Hai hội viên gần giống nhau: dù vượt ngưỡng vẫn không được nhận bừa.
        gan = self.an + 0.05 * _vec(3)
        self.kho.luu("HV-3", "Nguyễn Anh", None, gan / np.linalg.norm(gan), 5)
        p = Phien()
        self._chay(p, *[_khung(self.an)] * 3)
        self.assertEqual(p.ly_do_that_bai, "khong-nhan-ra")


@unittest.skipUnless((ANH_MAU / "lena.jpg").exists(), "thiếu ảnh mẫu")
class MoHinh(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        import cv2
        from app.nhan_dien import BoNhanDien
        cls.cv2, cls.bo = cv2, BoNhanDien()
        cls.lena = cv2.imread(str(ANH_MAU / "lena.jpg"))
        cls.messi = cv2.imread(str(ANH_MAU / "messi5.jpg"))

    def test_cung_nguoi_giong_khac_nguoi_khac(self) -> None:
        a = self.bo.phan_tich(self.lena, True).mat
        b = self.bo.phan_tich(self.cv2.convertScaleAbs(self.cv2.resize(self.lena, None, fx=.8, fy=.8),
                                                       alpha=.8, beta=-10), True).mat
        c = self.bo.phan_tich(self.messi, True).mat
        self.assertGreater(float(a.vector @ b.vector), ch.NGUONG_KHOP)
        self.assertLess(float(a.vector @ c.vector), ch.NGUONG_KHOP)

    def test_lat_anh_thi_doi_dau_huong(self) -> None:
        a = self.bo.phan_tich(self.lena, False).mat
        b = self.bo.phan_tich(self.cv2.flip(self.lena, 1), False).mat
        self.assertLess(a.huong * b.huong, 0)

    def test_khong_co_mat(self) -> None:
        kq = self.bo.phan_tich(np.full((480, 640, 3), 128, np.uint8), True)
        self.assertIsNone(kq.mat)


if __name__ == "__main__":
    unittest.main()
