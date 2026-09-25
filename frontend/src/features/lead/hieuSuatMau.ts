import { congDon, kyTruocCua, phanTramChiTieu, soNgayConLai, trungBinh } from './hieuSuat';
import type {
  ChiSoHieuSuat,
  DanhMucLead,
  DoanhSoTuan,
  HieuSuatCuaToi,
  HieuSuatLead,
  HieuSuatNguoiBan,
  HieuSuatParams,
  NhanVienRutGon,
  VaiTroBan,
} from './types';

/* Bộ giả lập GET /lead/hieu-suat — chỉ dùng tới khi backend có endpoint thật
   (xem hieuSuatApi trong api.ts). XOÁ tệp này khi đã nối API.

   Người bán lấy từ danh mục thật (sale → SALE, HLV → PT) để bấm một người vẫn
   lọc đúng danh sách lead. Số liệu sinh theo id + kỳ nên ổn định giữa các lần
   tải, không nhảy lung tung mỗi 30 giây. */

function hat(chuoi: string): () => number {
  let h = 2166136261;
  for (let i = 0; i < chuoi.length; i++) {
    h ^= chuoi.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return () => {
    h = Math.imul(h ^ (h >>> 15), 2246822507);
    h = Math.imul(h ^ (h >>> 13), 3266489909);
    h ^= h >>> 16;
    return (h >>> 0) / 4294967296;
  };
}

function trongKhoang(r: () => number, min: number, max: number): number {
  return min + (max - min) * r();
}

function sinhChiSo(id: string, ky: string, vaiTro: VaiTroBan): ChiSoHieuSuat {
  const r = hat(`${id}|${ky}`);
  const leadNhan = Math.round(vaiTro === 'PT' ? trongKhoang(r, 25, 50) : trongKhoang(r, 55, 95));
  const daLienHe = Math.round(leadNhan * trongKhoang(r, 0.82, 0.96));
  const daBookHen = Math.round(daLienHe * trongKhoang(r, 0.38, 0.6));
  const daLenClb = Math.round(daBookHen * trongKhoang(r, 0.55, 0.82));
  const tapThu = Math.round(daLenClb * trongKhoang(r, 0.65, 0.85));
  const chot = Math.round(tapThu * trongKhoang(r, 0.55, 0.82));
  const giaTb = Math.round(trongKhoang(r, vaiTro === 'PT' ? 12 : 9.5, vaiTro === 'PT' ? 15 : 12.5) * 10) / 10;
  const doanhSoDaThu = Math.round(chot * giaTb * 10) * 100_000;
  const chiTieu = (vaiTro === 'PT' ? 150 : Math.round(trongKhoang(r, 18, 20)) * 10) * 1_000_000;
  return {
    leadNhan,
    daLienHe,
    daBookHen,
    daLenClb,
    tapThu,
    chot,
    phanHoiTbPhut: Math.round(trongKhoang(r, 8, 32)),
    doanhSoDaThu,
    soHopDong: chot,
    chiTieu,
    quaHanChamSoc: Math.floor(trongKhoang(r, 0, 13)),
  };
}

function kyTruocGiam(c: ChiSoHieuSuat, id: string, ky: string): ChiSoHieuSuat {
  const r = hat(`truoc|${id}|${ky}`);
  const k = trongKhoang(r, 0.8, 1.05);
  const n = (x: number) => Math.round(x * k);
  return {
    ...c,
    leadNhan: n(c.leadNhan),
    daLienHe: n(c.daLienHe),
    daBookHen: n(c.daBookHen),
    daLenClb: n(c.daLenClb),
    tapThu: n(c.tapThu),
    chot: Math.round(c.chot * k * 0.92),
    soHopDong: Math.round(c.soHopDong * k * 0.92),
    doanhSoDaThu: Math.round((c.doanhSoDaThu * k * 0.9) / 100_000) * 100_000,
    phanHoiTbPhut: c.phanHoiTbPhut === null ? null : Math.round(c.phanHoiTbPhut * trongKhoang(r, 0.8, 1.1)),
  };
}

export function hieuSuatMau(p: HieuSuatParams, danhMuc?: Pick<DanhMucLead, 'sale' | 'hlv'>): HieuSuatLead {
  const nguoi = new Map<string, { nv: NhanVienRutGon; vaiTro: VaiTroBan }>();
  for (const nv of danhMuc?.sale ?? []) nguoi.set(nv.id, { nv, vaiTro: 'SALE' });
  for (const nv of danhMuc?.hlv ?? []) if (!nguoi.has(nv.id)) nguoi.set(nv.id, { nv, vaiTro: 'PT' });

  const ds = [...nguoi.values()].filter(
    ({ nv, vaiTro }) => (!p.vaiTro || vaiTro === p.vaiTro) && (!p.locationId || nv.locationId === p.locationId),
  );

  const kyTruoc = kyTruocCua(p.ky);
  const nguoiBan: HieuSuatNguoiBan[] = ds.map(({ nv, vaiTro }) => ({
    nguoiBanId: nv.id,
    hoTen: nv.hoTen,
    vaiTro,
    locationId: nv.locationId,
    ...sinhChiSo(nv.id, p.ky, vaiTro),
  }));
  const truoc = nguoiBan.map((n) => kyTruocGiam(n, n.nguoiBanId, p.ky));

  return {
    ky: p.ky,
    kyTruoc,
    soNgayConLai: soNgayConLai(p.ky),
    tongDoi: congDon(nguoiBan),
    tongDoiKyTruoc: congDon(truoc),
    nguoiBan,
    duLieuMau: true,
  };
}

/** Bộ giả lập GET /lead/hieu-suat/cua-toi. Người gọi không có trong danh mục
    (id tài khoản khác id nhân viên) thì vẫn sinh số theo id tài khoản. */
export function hieuSuatCuaToiMau(
  toi: { id: string; hoTen: string },
  p: HieuSuatParams,
  danhMuc?: Pick<DanhMucLead, 'sale' | 'hlv'>,
  now = new Date(),
): HieuSuatCuaToi {
  const doi = hieuSuatMau({ ky: p.ky, locationId: p.locationId }, danhMuc);
  let cuaToi = doi.nguoiBan.find((n) => n.nguoiBanId === toi.id);
  if (!cuaToi) {
    const laPt = danhMuc?.hlv.some((h) => h.id === toi.id) ?? false;
    const vaiTro: VaiTroBan = laPt ? 'PT' : 'SALE';
    cuaToi = { nguoiBanId: toi.id, hoTen: toi.hoTen, vaiTro, locationId: p.locationId ?? '', ...sinhChiSo(toi.id, p.ky, vaiTro) };
  }
  const caDoi = doi.nguoiBan.some((n) => n.nguoiBanId === toi.id) ? doi.nguoiBan : [...doi.nguoiBan, cuaToi];
  const xep = [...caDoi].sort((a, b) => (phanTramChiTieu(b) ?? -1) - (phanTramChiTieu(a) ?? -1));

  return {
    ky: p.ky,
    kyTruoc: doi.kyTruoc,
    soNgayConLai: doi.soNgayConLai,
    cuaToi,
    cuaToiKyTruoc: kyTruocGiam(cuaToi, cuaToi.nguoiBanId, p.ky),
    trungBinhDoi: trungBinh(caDoi),
    theoTuan: chiaTuan(cuaToi.nguoiBanId, p.ky, cuaToi.doanhSoDaThu, now),
    hang: { viTri: xep.findIndex((n) => n.nguoiBanId === toi.id) + 1, tongSo: xep.length },
    duLieuMau: true,
  };
}

/** Chia doanh số của kỳ thành các tuần 1–7, 8–14, 15–21, 22–cuối tháng. */
function chiaTuan(id: string, ky: string, tong: number, now: Date): DoanhSoTuan[] {
  const [y, m] = ky.split('-').map(Number) as [number, number];
  const soNgay = new Date(y, m, 0).getDate();
  const r = hat(`tuan|${id}|${ky}`);
  const moc = [1, 8, 15, 22];
  const hom = now.getFullYear() === y && now.getMonth() + 1 === m ? now.getDate() : now < new Date(y, m - 1, 1) ? 0 : soNgay;
  const tuan = moc.filter((d) => d <= Math.max(hom, 1));
  const w = tuan.map((d, i) => {
    const cuoi = i === moc.length - 1 ? soNgay : d + 6;
    const soNgayDaQua = Math.max(0, Math.min(cuoi, hom) - d + 1);
    return trongKhoang(r, 0.7, 1.3) * soNgayDaQua;
  });
  const tongW = w.reduce((a, b) => a + b, 0) || 1;
  const pad = (n: number) => String(n).padStart(2, '0');
  return tuan.map((d, i) => {
    const cuoi = i === moc.length - 1 ? soNgay : d + 6;
    return {
      tuan: i + 1,
      tuNgay: `${ky}-${pad(d)}`,
      denNgay: `${ky}-${pad(cuoi)}`,
      doanhSo: Math.round(((w[i] ?? 0) / tongW) * tong / 100_000) * 100_000,
      dangDienRa: hom >= d && hom <= cuoi && hom < soNgay,
    };
  });
}
