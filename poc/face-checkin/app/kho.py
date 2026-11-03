"""Kho vector khuôn mặt (SQLite). Chỉ lưu vector 128 chiều — KHÔNG lưu ảnh.

Bản thật thay bằng bảng trong Postgres của ERP, vector mã hoá khi lưu, gắn với bản ghi đồng ý
loại `biometric`; rút đồng ý / thôi làm hội viên thì xoá vector.
"""

from __future__ import annotations

import sqlite3
import threading
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

import numpy as np

DUONG_DAN = Path(__file__).resolve().parent.parent / "data" / "kho.db"


@dataclass
class HoiVien:
    ma: str
    ho_ten: str
    khach_id_erp: str | None
    so_mau: int
    dong_y_luc: str


@dataclass
class KetQuaKhop:
    hoi_vien: HoiVien | None
    diem: float  # cosine với người giống nhất
    diem_nhi: float  # cosine với người giống thứ hai — để kiểm biên cách


class Kho:
    def __init__(self, duong_dan: Path = DUONG_DAN) -> None:
        duong_dan.parent.mkdir(parents=True, exist_ok=True)
        self._db = sqlite3.connect(str(duong_dan), check_same_thread=False)
        self._khoa = threading.Lock()
        self._db.execute("""create table if not exists hoi_vien (
            ma text primary key, ho_ten text not null, khach_id_erp text,
            vector blob not null, so_mau integer not null,
            dong_y_luc text not null, tao_luc text not null)""")
        self._db.commit()
        self._nap()

    def _nap(self) -> None:
        dong = self._db.execute(
            "select ma, ho_ten, khach_id_erp, so_mau, dong_y_luc, vector from hoi_vien order by ma").fetchall()
        self._ds = [HoiVien(*d[:5]) for d in dong]
        self._ma_tran = (np.stack([np.frombuffer(d[5], np.float32) for d in dong])
                         if dong else np.zeros((0, 128), np.float32))

    def danh_sach(self) -> list[HoiVien]:
        return list(self._ds)

    def luu(self, ma: str, ho_ten: str, khach_id_erp: str | None, vector: np.ndarray, so_mau: int) -> None:
        bay_gio = datetime.now(timezone.utc).isoformat(timespec="seconds")
        with self._khoa:
            self._db.execute(
                "insert or replace into hoi_vien values (?, ?, ?, ?, ?, ?, ?)",
                (ma, ho_ten, khach_id_erp, vector.astype(np.float32).tobytes(), so_mau, bay_gio, bay_gio))
            self._db.commit()
            self._nap()

    def xoa(self, ma: str) -> bool:
        with self._khoa:
            n = self._db.execute("delete from hoi_vien where ma = ?", (ma,)).rowcount
            self._db.commit()
            self._nap()
        return n > 0

    def khop(self, vector: np.ndarray, bo_qua_ma: str | None = None) -> KetQuaKhop:
        """1:N — so với cả kho. Vài nghìn hội viên một CLB thì nhân ma trận là đủ nhanh."""
        if len(self._ds) == 0:
            return KetQuaKhop(None, 0.0, 0.0)
        diem = self._ma_tran @ vector
        if bo_qua_ma is not None:
            diem = np.where([h.ma == bo_qua_ma for h in self._ds], -1.0, diem)
        thu_tu = np.argsort(-diem)
        nhi = float(diem[thu_tu[1]]) if len(thu_tu) > 1 else 0.0
        return KetQuaKhop(self._ds[thu_tu[0]], float(diem[thu_tu[0]]), nhi)

    def vector_cua(self, ma: str) -> np.ndarray | None:
        for i, h in enumerate(self._ds):
            if h.ma == ma:
                return self._ma_tran[i]
        return None
