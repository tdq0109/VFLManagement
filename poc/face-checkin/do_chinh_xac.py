"""Đo độ chính xác nhận diện trên dữ liệu mở, không cần webcam. Cách tải dữ liệu: xem README.

  .venv\\Scripts\\python.exe -m pip install pyarrow
  .venv\\Scripts\\python.exe do_chinh_xac.py

Hai phép đo, đều chạy qua đúng BoNhanDien.phan_tich của kiosk:
  lfw  6.000 cặp chuẩn của LFW, chia 10 phần — xem pipeline có đạt mức công bố của SFace không.
  clb  mô phỏng CLB trên ảnh người Việt: đăng ký 5 ảnh, so 1:N, người lạ là người chưa đăng ký.
Kèm hai đối chứng trên LFW (cắt sát mặt; mô phỏng CLB) để tách ảnh hưởng của dữ liệu khỏi mô hình.

Vector được lưu đệm trong data/do-chinh-xac/ nên chạy lại không phải tính lại.
"""

from __future__ import annotations

import io
import json
import unicodedata
from collections import defaultdict
from pathlib import Path

import cv2
import numpy as np

from app import cau_hinh as ch
from app.nhan_dien import BoNhanDien, giai_ma_anh

GOC = Path(__file__).resolve().parent / "data" / "do-chinh-xac"
SO_LAN_CHIA = 20
TY_LE_NGUOI_LA = 0.24
SO_ANH_DANG_KY = 5
NGUONG_QUET = np.round(np.arange(0.30, 0.621, 0.02), 2)
BIEN_QUET = (0.0, 0.03, 0.06, 0.10)
GIONG_HET = 0.95  # cùng người mà giống tới mức này là cùng một tấm ảnh
MOI_NGUOI_TOI_DA = 40  # LFW lệch nặng (một người 530 ảnh); giới hạn cho giống bộ tiếng Việt
# Nhãn khác nhau nhưng là một người — vector mẫu giống nhau > 0,96, xác nhận bằng tên.
BI_DANH = {"ca sĩ Soobin Hoàng Sơn": "ca sĩ Soobin", "ca sĩ Vũ Cát Tường": "ca sĩ Cát Tường",
           "ca sĩ Vanh Leg": "ca sĩ Leg"}


def _trich(bo: BoNhanDien, anh: np.ndarray, them_vien: bool) -> tuple[np.ndarray, float, bool] | None:
    kq = bo.phan_tich(anh, True)
    if kq.mat is None and them_vien:  # ảnh cắt sát mặt: bộ tìm mặt cần thấy chút nền xung quanh
        vien = anh.shape[0] // 4
        kq = bo.phan_tich(cv2.copyMakeBorder(anh, vien, vien, vien, vien, cv2.BORDER_REPLICATE), True)
    if kq.mat is None:
        return None
    return kq.mat.vector, kq.mat.huong, kq.co_mat_thu_hai


def _dem_vao(duong: Path, cac_anh, them_vien: bool) -> dict:
    """cac_anh: danh sách hàm trả bytes của ảnh. Lưu đệm vector, không lưu ảnh."""
    if duong.exists():
        d = np.load(duong, allow_pickle=False)
        return {k: d[k] for k in d.files}
    bo = BoNhanDien()
    vec, huong, hai_mat, tim_thay = [], [], [], []
    for i, doc in enumerate(cac_anh):
        kq = _trich(bo, giai_ma_anh(doc()), them_vien)
        tim_thay.append(kq is not None)
        vec.append(kq[0] if kq else np.zeros(128, np.float32))
        huong.append(kq[1] if kq else 0.0)
        hai_mat.append(kq[2] if kq else False)
        if (i + 1) % 1000 == 0:
            print(f"  {duong.stem}: {i + 1}/{len(cac_anh)}", flush=True)
    d = {"vec": np.array(vec), "huong": np.array(huong), "hai_mat": np.array(hai_mat),
         "tim_thay": np.array(tim_thay)}
    np.savez(duong, **d)
    return d


# ── LFW ───────────────────────────────────────────────────────────────────

def _phan_bo(x: np.ndarray) -> dict:
    return {"tb": round(float(x.mean()), 3), "p5": round(float(np.percentile(x, 5)), 3),
            "p50": round(float(np.percentile(x, 50)), 3), "p95": round(float(np.percentile(x, 95)), 3)}


def _cat_sat(bo: BoNhanDien, duong: Path) -> bytes:
    """Cắt sát mặt rồi đưa về 160×160 như bộ tiếng Việt, để biết riêng kiểu cắt làm giảm bao nhiêu."""
    anh = giai_ma_anh(duong.read_bytes())
    m = bo.phan_tich(anh, False).mat
    if m is not None:
        x, y, w, h = m.hop
        anh = anh[max(0, y):y + h, max(0, x):x + w]
    return cv2.imencode(".jpg", cv2.resize(anh, (160, 160)), [cv2.IMWRITE_JPEG_QUALITY, 90])[1].tobytes()


def do_lfw(cat_sat: bool = False) -> dict:
    goc = GOC / "lfw"
    dong = (goc / "pairs.txt").read_text().splitlines()
    so_phan, moi_loai = (int(x) for x in dong[0].split())
    cap = []
    for d in dong[1:]:
        p = d.split("\t")
        cap.append(((p[0], int(p[1])), (p[0], int(p[2])), True) if len(p) == 3
                   else ((p[0], int(p[1])), (p[2], int(p[3])), False))
    ten = sorted({a for x in cap for a in x[:2]})
    chi_so = {a: i for i, a in enumerate(ten)}
    duong = [goc / "lfw_funneled" / n / f"{n}_{k:04d}.jpg" for n, k in ten]
    if cat_sat:
        bo = BoNhanDien()
        d = _dem_vao(GOC / "vector_lfw_cat_sat.npz", [lambda p=p: _cat_sat(bo, p) for p in duong], True)
    else:
        d = _dem_vao(GOC / "vector_lfw.npz", [p.read_bytes for p in duong], False)

    a = np.array([chi_so[x[0]] for x in cap])
    b = np.array([chi_so[x[1]] for x in cap])
    cung = np.array([x[2] for x in cap])
    du = d["tim_thay"][a] & d["tim_thay"][b]
    diem = np.sum(d["vec"][a] * d["vec"][b], axis=1)
    diem[~du] = -1.0  # không thấy mặt thì tính là "không khớp" — đúng như kiosk xử lý
    phan = np.repeat(np.arange(so_phan), 2 * moi_loai)

    luoi = np.arange(-0.2, 0.9, 0.005)
    chinh_xac, nguong_chon = [], []
    for k in range(so_phan):
        hoc = phan != k
        tot = luoi[int(np.argmax([np.mean((diem[hoc] >= t) == cung[hoc]) for t in luoi]))]
        nguong_chon.append(float(tot))
        chinh_xac.append(float(np.mean((diem[~hoc] >= tot) == cung[~hoc])))

    def tai(t: float) -> dict:
        return {"chinhXac": round(float(np.mean((diem >= t) == cung)), 4),
                "boSotNguoiThat": round(float(np.mean(diem[cung] < t)), 4),
                "nhanNham": round(float(np.mean(diem[~cung] >= t)), 4)}

    return {"soAnh": len(ten), "khongThayMat": int((~d["tim_thay"]).sum()), "capBiMatMat": int((~du).sum()),
            "diemCungNguoi": _phan_bo(diem[cung]), "diemKhacNguoi": _phan_bo(diem[~cung]),
            "chinhXac10Phan": round(float(np.mean(chinh_xac)), 4), "doLech": round(float(np.std(chinh_xac)), 4),
            "nguongTotTb": round(float(np.mean(nguong_chon)), 3),
            "taiNguong": {str(t): tai(t) for t in (0.363, ch.NGUONG_KHOP, ch.NGUONG_TRUNG)}}


# ── Mô phỏng CLB ──────────────────────────────────────────────────────────

def _doc_viet() -> tuple[list[str], list]:
    import pyarrow.parquet as pq
    bang = pq.read_table(GOC / "viet" / "train.parquet")
    anh = [x["bytes"] for x in bang["image"].to_pylist()]
    return bang["label"].to_pylist(), [lambda b=b: b for b in anh]


def _bo_trung(vec: np.ndarray, nhan: np.ndarray, con: np.ndarray) -> np.ndarray:
    """Bỏ ảnh trùng trong cùng một người — ảnh đăng ký trùng ảnh thử sẽ làm kết quả đẹp giả."""
    giu = con.copy()
    for n in np.unique(nhan):
        cs = np.flatnonzero((nhan == n) & con)
        diem = vec[cs] @ vec[cs].T
        for i in range(len(cs)):
            if giu[cs[i]] and np.any(diem[i, :i][giu[cs[:i]]] >= GIONG_HET):
                giu[cs[i]] = False
    return giu


def _mo_phong(vec, nhan, dk_duoc, thu_duoc, rng, gioi_han_kho=None) -> dict:
    """Một lần chia. Trả về, cho mỗi ảnh thử: có phải hội viên, đoán ai, điểm nhất, điểm nhì."""
    nguoi = [n for n in np.unique(nhan) if (nhan[dk_duoc] == n).sum() >= SO_ANH_DANG_KY + 1]
    rng.shuffle(nguoi)
    so_la = int(len(nguoi) * TY_LE_NGUOI_LA)
    la, hv = nguoi[:so_la], nguoi[so_la:]
    if gioi_han_kho:
        hv = hv[:gioi_han_kho]
    mau, ma_mau, dung_dk = [], [], set()
    for n in hv:
        cs = rng.choice(np.flatnonzero((nhan == n) & dk_duoc), SO_ANH_DANG_KY, replace=False)
        tb = vec[cs].mean(axis=0)
        mau.append(tb / np.linalg.norm(tb))
        ma_mau.append(n)
        dung_dk.update(cs.tolist())
    mau, ma_mau = np.array(mau), np.array(ma_mau)
    trong_phep_thu = set(hv) | set(la)
    thu = np.array([i for i in np.flatnonzero(thu_duoc) if i not in dung_dk and nhan[i] in trong_phep_thu])
    diem = vec[thu] @ mau.T
    thu_tu = np.argsort(-diem, axis=1)
    hang = np.arange(len(thu))
    return {"thu": thu, "laHv": np.isin(nhan[thu], hv), "doan": ma_mau[thu_tu[:, 0]],
            "nhat": diem[hang, thu_tu[:, 0]], "nhi": diem[hang, thu_tu[:, 1]], "that": nhan[thu],
            "kho": len(hv), "la": len(la)}


def _chi_so(ket: list[dict], t: float, bien: float) -> dict:
    tong = defaultdict(list)
    for k in ket:
        qua = (k["nhat"] >= t) & (k["nhat"] - k["nhi"] >= bien)
        hv = k["laHv"]
        dung = k["doan"] == k["that"]
        tong["nhanDung"].append(np.mean(qua[hv] & dung[hv]))
        tong["nhanNham"].append(np.mean(qua[hv] & ~dung[hv]))
        tong["khongNhanRa"].append(np.mean(~qua[hv]))
        tong["nguoiLaLot"].append(np.mean(qua[~hv]))
    return {k: round(float(np.mean(v)), 4) for k, v in tong.items()}


def _chay(vec, nhan, dk, thu, day_du: bool = True) -> dict:
    rng = np.random.default_rng(232002)
    ket = [_mo_phong(vec, nhan, dk, thu, rng) for _ in range(SO_LAN_CHIA)]
    ra = {"soHoiVien": ket[0]["kho"], "soNguoiLa": ket[0]["la"], "soAnhThu": int(np.mean([len(k["thu"]) for k in ket])),
          "hienTai": _chi_so(ket, ch.NGUONG_KHOP, ch.BIEN_CACH)}
    if day_du:
        ra["nguongBien"] = {f"{t}/{b}": _chi_so(ket, t, b) for t in (0.36, 0.42, 0.48, 0.54) for b in BIEN_QUET}
        ra["quetNguong"] = {str(t): _chi_so(ket, t, ch.BIEN_CACH) for t in NGUONG_QUET}
    return ra


def _theo_so_hoi_vien(vec, nhan, dk, thu) -> dict:
    ra = {}
    for n in (25, 50, 100, 170):
        rng = np.random.default_rng(232002)
        ket = [_mo_phong(vec, nhan, dk, thu, rng, gioi_han_kho=n) for _ in range(SO_LAN_CHIA)]
        ra[str(ket[0]["kho"])] = _chi_so(ket, ch.NGUONG_KHOP, ch.BIEN_CACH)
    return ra


def _do_nghieng(bo: BoNhanDien, anh: np.ndarray) -> float:
    """Độ nghiêng đầu sang vai (độ), chỉ dùng để chọn tập ảnh nhìn thẳng."""
    for vien in (0, anh.shape[0] // 4):
        a = cv2.copyMakeBorder(anh, vien, vien, vien, vien, cv2.BORDER_REPLICATE)
        bo._tim.setInputSize((a.shape[1], a.shape[0]))
        _, mats = bo._tim.detect(a)
        if mats is not None and len(mats):
            m = mats[int(np.argmax(mats[:, 2] * mats[:, 3]))]
            return float(np.degrees(np.arctan2(m[7] - m[5], m[6] - m[4])))
    return 180.0


def do_clb() -> dict:
    nhan_goc, cac_anh = _doc_viet()
    nhan_goc = np.array(nhan_goc)
    d = _dem_vao(GOC / "vector_viet.npz", cac_anh, True)
    vec, huong, hai_mat, tim_thay = d["vec"], d["huong"], d["hai_mat"], d["tim_thay"]
    # Nhãn trong dữ liệu không cùng dạng Unicode với chuỗi gõ tay, phải chuẩn hoá trước khi so.
    nfc = [unicodedata.normalize("NFC", n) for n in nhan_goc]
    nhan = np.array([BI_DANH.get(n, n) for n in nfc])
    assert len(set(nhan)) == len(set(nhan_goc)) - len(BI_DANH)

    duong_nghieng = GOC / "nghieng_viet.npy"
    if duong_nghieng.exists():
        nghieng = np.load(duong_nghieng)
    else:
        bo = BoNhanDien()
        nghieng = np.array([_do_nghieng(bo, giai_ma_anh(doc())) for doc in cac_anh])
        np.save(duong_nghieng, nghieng)

    con = _bo_trung(vec, nhan, tim_thay)
    # Ảnh lệch nhãn: khác hẳn phần còn lại của chính người đó — dữ liệu lấy từ web nên có sai sót.
    lech = np.zeros(len(nhan), bool)
    for n in np.unique(nhan):
        cs = np.flatnonzero((nhan == n) & con)
        if len(cs) < 5:
            continue
        tb = vec[cs].sum(axis=0, keepdims=True) - vec[cs]
        tb /= np.linalg.norm(tb, axis=1, keepdims=True)
        lech[cs[np.sum(vec[cs] * tb, axis=1) < 0.15]] = True

    ra = {"soAnh": len(nhan), "soNhanGoc": len(set(nhan_goc)), "soNguoi": len(set(nhan)),
          "khongThayMat": int((~tim_thay).sum()), "anhTrungBiBo": int((tim_thay & ~con).sum()),
          "anhNghiSaiNhan": int(lech.sum())}
    dk_loc = con & (np.abs(huong) <= ch.NHIN_THANG) & ~hai_mat
    thu_loc = con & (np.abs(huong) <= ch.NHIN_CAMERA) & ~hai_mat
    thang = con & ~lech & ~hai_mat & (np.abs(huong) <= 0.15) & (np.abs(nghieng) <= 10)
    ra["soAnhNhinThang"] = int(thang.sum())

    goc_con = _bo_trung(vec, nhan_goc, tim_thay)
    ra["nhanGoc"] = _chay(vec, nhan_goc, goc_con & (np.abs(huong) <= ch.NHIN_THANG) & ~hai_mat,
                          goc_con & (np.abs(huong) <= ch.NHIN_CAMERA) & ~hai_mat, False)
    ra["gopBiDanh"] = _chay(vec, nhan, dk_loc, thu_loc)
    ra["nhinThang"] = _chay(vec, nhan, thang, thang)
    ra["nhinThangTheoSoHoiVien"] = _theo_so_hoi_vien(vec, nhan, thang, thang)
    return ra


def do_clb_tren_lfw() -> dict:
    """Đối chứng: cùng cách mô phỏng nhưng trên LFW (ảnh chưa cắt sát, nhãn sạch hơn)."""
    goc = GOC / "lfw" / "lfw_funneled"
    duong = sorted(goc.glob("*/*.jpg"))
    nhan = np.array([p.parent.name for p in duong])
    d = _dem_vao(GOC / "vector_lfw_tat_ca.npz", [p.read_bytes for p in duong], False)
    vec, huong, hai_mat, tim_thay = d["vec"], d["huong"], d["hai_mat"], d["tim_thay"]
    con = _bo_trung(vec, nhan, tim_thay)
    rng = np.random.default_rng(232002)
    for n in np.unique(nhan):
        cs = np.flatnonzero((nhan == n) & con)
        if len(cs) > MOI_NGUOI_TOI_DA:
            con[rng.choice(cs, len(cs) - MOI_NGUOI_TOI_DA, replace=False)] = False
    dk = con & (np.abs(huong) <= ch.NHIN_THANG) & ~hai_mat
    thu = con & (np.abs(huong) <= ch.NHIN_CAMERA) & ~hai_mat
    return {"soAnh": len(duong), "kho": _chay(vec, nhan, dk, thu), "theoSoHoiVien": _theo_so_hoi_vien(vec, nhan, dk, thu)}


if __name__ == "__main__":
    ket_qua = {"lfw": do_lfw(), "lfwCatSat": do_lfw(cat_sat=True), "clbTrenLfw": do_clb_tren_lfw(), "clb": do_clb()}
    with io.open(GOC / "ket-qua.json", "w", encoding="utf-8") as f:
        json.dump(ket_qua, f, ensure_ascii=False, indent=1)
    print("Xong:", GOC / "ket-qua.json")
