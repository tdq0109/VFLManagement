"""API của POC check-in khuôn mặt + trang kiosk.

Chạy:  .venv\\Scripts\\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8100
Mở:    http://localhost:8100   (trình duyệt chỉ cho dùng webcam trên localhost hoặc https)

POC không có đăng nhập — chạy máy riêng thì chỉ nghe 127.0.0.1; trên bản test chạy trong container,
không mở cổng (Dockerfile). Không đưa ra mạng công khai.
Màn check-in của ERP gọi qua frontend (/api/khuon-mat/* → FACE_URL, phải đăng nhập ERP), nên không cần
CORS; CORS chỉ còn cho trang gọi thẳng từ trình duyệt khi thử trên máy dev.
"""

from __future__ import annotations

import base64
import os
import threading
import time
from pathlib import Path

import numpy as np
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field

from . import cau_hinh as ch
from . import erp
from .kho import Kho
from .nhan_dien import BoNhanDien, giai_ma_anh
from .phien import Phien

TINH = Path(__file__).resolve().parent.parent / "static"

app = FastAPI(title="POC check-in khuôn mặt")
app.add_middleware(
    CORSMiddleware,
    allow_origins=os.environ.get("CORS_ORIGINS", "http://localhost:3000,http://localhost:3010").split(","),
    allow_methods=["GET", "POST", "DELETE"],
    allow_headers=["Content-Type"],
)
bo = BoNhanDien()
kho = Kho()
cac_phien: dict[str, Phien] = {}
khoa_phien = threading.Lock()
lan_check_in: dict[str, tuple[float, dict | None]] = {}  # mã hội viên -> (lúc nào, kết quả ERP)


def _anh(data_url: str) -> np.ndarray:
    try:
        anh = giai_ma_anh(base64.b64decode(data_url.split(",", 1)[-1]))
    except ValueError:
        anh = None
    if anh is None:
        raise HTTPException(400, "Ảnh không đọc được.")
    return anh


def _don_phien() -> None:
    gioi_han = time.monotonic() - 2 * ch.THOI_GIAN_PHIEN_GIAY
    for k in [k for k, p in cac_phien.items() if p.bat_dau < gioi_han]:
        del cac_phien[k]


@app.get("/")
def trang_kiosk() -> FileResponse:
    return FileResponse(TINH / "index.html")


@app.get("/api/trang-thai")
def trang_thai() -> dict:
    return {"soHoiVien": len(kho.danh_sach()), "erp": erp.da_cau_hinh(),
            "thuThachQuay": ch.THU_THACH_QUAY,
            "nguong": {"khop": ch.NGUONG_KHOP, "bienCach": ch.BIEN_CACH, "that": ch.NGUONG_THAT}}


# ── Check-in ──────────────────────────────────────────────────────────────

@app.post("/api/phien")
def mo_phien() -> dict:
    with khoa_phien:
        _don_phien()
        p = Phien()
        cac_phien[p.id] = p
    return {"id": p.id, "buoc": p.buoc, "thongDiep": "Nhìn vào camera để check-in"}


class Khung(BaseModel):
    anh: str


@app.post("/api/phien/{phien_id}/khung")
def gui_khung(phien_id: str, khung: Khung) -> dict:
    p = cac_phien.get(phien_id)
    if p is None:
        raise HTTPException(404, "Phiên không còn — mở phiên mới.")
    bat_dau = time.perf_counter()
    kq = bo.phan_tich(_anh(khung.anh), tinh_vector=p.can_vector())
    thong_diep = p.xu_ly(kq, kho)
    tra = {
        "buoc": p.buoc, "thongDiep": thong_diep, "lyDo": p.ly_do_that_bai,
        "hop": kq.mat.hop if kq.mat else None,
        "doCheck": {"huong": round(kq.mat.huong, 3), "diemThat": round(kq.mat.diem_that, 3),
                    "doNet": round(kq.mat.do_net, 1), "doSang": round(kq.mat.do_sang, 1),
                    "diemThatTb": round(float(np.mean(p.diem_that)), 3) if p.diem_that else None,
                    "chongGia": "chan" if ch.NGUONG_THAT is not None else "chi-do",
                    "diemKhop": round(p.diem_khop, 3), "ms": round((time.perf_counter() - bat_dau) * 1000)}
        if kq.mat else None,
    }
    if p.buoc == "xong" and p.ung_vien is not None:
        hv = p.ung_vien
        tra["hoiVien"] = {"ma": hv.ma, "hoTen": hv.ho_ten, "khachIdErp": hv.khach_id_erp}
        cu = lan_check_in.get(hv.ma)
        if cu is not None and time.monotonic() - cu[0] < ch.CHO_CHECK_IN_LAI_GIAY:
            # Khách vẫn đứng đó: hiện lại kết quả cũ, không tính thêm một lượt vào cửa.
            tra["lapLai"] = True
            if cu[1] is not None:
                tra["erp"] = cu[1]
        elif erp.da_cau_hinh() and hv.khach_id_erp:
            tra["erp"] = erp.vao_cua(hv.khach_id_erp, p.id)
        lan_check_in[hv.ma] = (time.monotonic(), tra.get("erp"))
    if p.ket_thuc:
        cac_phien.pop(phien_id, None)
    return tra


# ── Đăng ký khuôn mặt ─────────────────────────────────────────────────────

class DangKy(BaseModel):
    ma: str = Field(min_length=1, max_length=40)
    hoTen: str = Field(min_length=1, max_length=120)
    khachIdErp: str | None = None
    # Luật BVDLCN 91/2025: dữ liệu sinh trắc là dữ liệu nhạy cảm — cần đồng ý rõ ràng, riêng.
    dongY: bool
    anh: list[str] = Field(min_length=3, max_length=10)


@app.post("/api/dang-ky")
def dang_ky(dk: DangKy) -> dict:
    if not dk.dongY:
        raise HTTPException(400, "Khách chưa đồng ý cho xử lý dữ liệu khuôn mặt.")
    # Đăng ký làm trước mặt lễ tân, nên chống giả chỉ chặn khi đã bật NGUONG_THAT; luôn trả
    # điểm từng ảnh để đo trên camera thật.
    vectors, loi, so_do = [], [], []
    for i, a in enumerate(dk.anh, 1):
        kq = bo.phan_tich(_anh(a), tinh_vector=True)
        m = kq.mat
        so_do.append({"anh": i, "diemThat": round(m.diem_that, 2), "huong": round(m.huong, 3),
                      "mat": f"{m.hop[2]}x{m.hop[3]}", "doSang": round(m.do_sang)} if m else {"anh": i})
        if m is None:
            loi.append(f"ảnh {i}: không thấy mặt")
        elif kq.so_mat > 1 and kq.co_mat_thu_hai:
            loi.append(f"ảnh {i}: có nhiều người")
        elif min(m.hop[2], m.hop[3]) < 90:
            loi.append(f"ảnh {i}: mặt quá nhỏ")
        elif abs(m.huong) > ch.NHIN_THANG:
            loi.append(f"ảnh {i}: chưa nhìn thẳng")
        elif ch.NGUONG_THAT is not None and m.diem_that < ch.NGUONG_THAT:
            loi.append(f"ảnh {i}: nghi ảnh giả")
        else:
            vectors.append(m.vector)
    if len(vectors) < 3:
        raise HTTPException(422, {"thongBao": "Cần ít nhất 3 ảnh đạt: " + "; ".join(loi), "soDo": so_do})

    tb = np.mean(vectors, axis=0)
    tb /= max(float(np.linalg.norm(tb)), 1e-9)
    # Các ảnh phải cùng một người — chặn đăng ký lẫn mặt.
    lech = min(float(v @ tb) for v in vectors)
    if lech < ch.NGUONG_KHOP:
        raise HTTPException(422, {"thongBao": "Các ảnh không giống nhau đủ — chụp lại, chỉ một người.",
                                  "soDo": so_do})
    trung = kho.khop(tb, bo_qua_ma=dk.ma.strip())
    if trung.hoi_vien is not None and trung.diem >= ch.NGUONG_TRUNG:
        raise HTTPException(409, {"thongBao": f"Khuôn mặt này đã đăng ký cho {trung.hoi_vien.ho_ten} "
                                              f"({trung.hoi_vien.ma}).", "soDo": so_do})
    kho.luu(dk.ma.strip(), dk.hoTen.strip(), (dk.khachIdErp or "").strip() or None, tb, len(vectors))
    return {"ma": dk.ma.strip(), "soMau": len(vectors), "boQua": loi, "soDo": so_do}


# ── So 1:1 (nhân viên tự chấm công trên điện thoại) ───────────────────────

# Ảnh selfie trên điện thoại cầm tay: mặt thường to, nhưng camera trước một số máy cho khung nhỏ.
CANH_MAT_SO_SANH = 60


class SoSanh(BaseModel):
    # Ảnh hồ sơ đã đăng ký trong ERP (face_profile_photos) và các khung vừa chụp. Không lưu lại gì.
    mau: list[str] = Field(min_length=1, max_length=5)
    anh: list[str] = Field(min_length=1, max_length=5)


@app.post("/api/so-sanh")
def so_sanh(ss: SoSanh) -> dict:
    """Backend ERP gọi (không qua trình duyệt): các khung vừa chụp có cùng người với ảnh hồ sơ không.

    Khớp khi ít nhất min(2, số khung) khung đạt NGUONG_KHOP với vector trung bình của ảnh hồ sơ.
    lyDo (khi không khớp): khong-thay-mat | nhieu-nguoi | mat-qua-nho | nghi-gia | khong-khop.
    """
    mau = []
    for a in ss.mau:
        kq = bo.phan_tich(_anh(a), tinh_vector=True)
        if kq.mat is not None:
            mau.append(kq.mat.vector)
    if not mau:
        raise HTTPException(422, "Ảnh hồ sơ không thấy khuôn mặt — đăng ký lại khuôn mặt.")
    tb = np.mean(mau, axis=0)
    tb /= max(float(np.linalg.norm(tb)), 1e-9)

    diem, ly_do = [], None
    for a in ss.anh:
        kq = bo.phan_tich(_anh(a), tinh_vector=True)
        m = kq.mat
        if m is None:
            ly_do = "khong-thay-mat"
        elif kq.co_mat_thu_hai:
            ly_do = "nhieu-nguoi"
        elif min(m.hop[2], m.hop[3]) < CANH_MAT_SO_SANH:
            ly_do = "mat-qua-nho"
        elif ch.NGUONG_THAT is not None and m.diem_that < ch.NGUONG_THAT:
            ly_do = "nghi-gia"
        else:
            diem.append(float(m.vector @ tb))
    dat = sum(d >= ch.NGUONG_KHOP for d in diem)
    khop = dat >= min(2, len(ss.anh))
    return {"khop": khop, "diem": round(max(diem), 3) if diem else None, "soKhungDat": dat,
            "lyDo": None if khop else (ly_do if not diem else "khong-khop")}


@app.get("/api/hoi-vien")
def danh_sach() -> list[dict]:
    return [{"ma": h.ma, "hoTen": h.ho_ten, "khachIdErp": h.khach_id_erp, "soMau": h.so_mau,
             "dongYLuc": h.dong_y_luc} for h in kho.danh_sach()]


@app.delete("/api/hoi-vien/{ma}")
def xoa(ma: str) -> dict:
    if not kho.xoa(ma):
        raise HTTPException(404, "Không có hội viên này.")
    return {"daXoa": ma}
