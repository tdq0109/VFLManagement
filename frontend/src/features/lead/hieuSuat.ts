import type { ChiSoHieuSuat, HieuSuatNguoiBan } from './types';

/* Phép tính của phần Hiệu suất bán hàng — hàm thuần, không React, không t().

   Backend chỉ trả số đếm; mọi tỉ lệ tính ở đây để màn Quản lý và màn "Hiệu
   suất của tôi" (sau này) chia cùng một cách. Định nghĩa chỉ số: xem tài liệu
   claude/dashboard-hieu-suat-backend.md trong project. */

/** a ÷ b, null khi mẫu bằng 0 (hiện "—" thay vì 0%). */
export function tiLe(tu: number, mau: number): number | null {
  return mau > 0 ? tu / mau : null;
}

/** 0.1667 → "16,7%". */
export function phanTram(v: number | null, soLe = 0): string {
  if (v === null || !Number.isFinite(v)) return '—';
  return `${(v * 100).toLocaleString('vi-VN', { minimumFractionDigits: soLe, maximumFractionDigits: soLe })}%`;
}

/** Chênh lệch điểm phần trăm giữa hai tỉ lệ: +0.012 → 1,2 điểm. */
export function chenhDiem(nay: number | null, truoc: number | null): number | null {
  return nay === null || truoc === null ? null : (nay - truoc) * 100;
}

/** 775_400_000 → "775 tr". Dùng cho ô chỉ số, không dùng cho chứng từ. */
export function trieu(v: number | null): string {
  if (v === null || !Number.isFinite(v)) return '—';
  const tr = v / 1_000_000;
  return `${tr.toLocaleString('vi-VN', { maximumFractionDigits: tr >= 100 ? 0 : 1 })} tr`;
}

export function phanTramChiTieu(c: Pick<ChiSoHieuSuat, 'doanhSoDaThu' | 'chiTieu'>): number | null {
  return c.chiTieu ? c.doanhSoDaThu / c.chiTieu : null;
}

/** Tháng hiện tại theo giờ máy, dạng 'YYYY-MM'. */
export function kyHienTai(now = new Date()): string {
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}

export function kyTruocCua(ky: string): string {
  const [y, m] = ky.split('-').map(Number) as [number, number];
  const d = new Date(y, m - 2, 1);
  return kyHienTai(d);
}

/** Số ngày còn lại của kỳ tính từ hôm nay; kỳ đã qua = 0, kỳ chưa tới = cả tháng. */
export function soNgayConLai(ky: string, now = new Date()): number {
  const [y, m] = ky.split('-').map(Number) as [number, number];
  const cuoi = new Date(y, m, 0);
  const dau = new Date(y, m - 1, 1);
  if (now > cuoi) return 0;
  if (now < dau) return cuoi.getDate();
  return cuoi.getDate() - now.getDate();
}

/** Cộng dồn chỉ số của nhiều người thành số của đội. Phản hồi TB lấy bình
    quân gia quyền theo số lead nhận. */
export function congDon(ds: readonly ChiSoHieuSuat[]): ChiSoHieuSuat {
  let tongPhut = 0;
  let coPhanHoi = 0;
  let chiTieu = 0;
  let coChiTieu = false;
  const t: ChiSoHieuSuat = {
    leadNhan: 0, daLienHe: 0, daBookHen: 0, daLenClb: 0, tapThu: 0, chot: 0,
    phanHoiTbPhut: null, doanhSoDaThu: 0, soHopDong: 0, chiTieu: null, quaHanChamSoc: 0,
  };
  for (const c of ds) {
    t.leadNhan += c.leadNhan;
    t.daLienHe += c.daLienHe;
    t.daBookHen += c.daBookHen;
    t.daLenClb += c.daLenClb;
    t.tapThu += c.tapThu;
    t.chot += c.chot;
    t.doanhSoDaThu += c.doanhSoDaThu;
    t.soHopDong += c.soHopDong;
    t.quaHanChamSoc += c.quaHanChamSoc;
    if (c.phanHoiTbPhut !== null) {
      tongPhut += c.phanHoiTbPhut * c.leadNhan;
      coPhanHoi += c.leadNhan;
    }
    if (c.chiTieu !== null) {
      chiTieu += c.chiTieu;
      coChiTieu = true;
    }
  }
  t.phanHoiTbPhut = coPhanHoi > 0 ? Math.round(tongPhut / coPhanHoi) : null;
  t.chiTieu = coChiTieu ? chiTieu : null;
  return t;
}

/** Trung bình một người: cộng dồn rồi chia số người (làm tròn số đếm). */
export function trungBinh(ds: readonly ChiSoHieuSuat[]): ChiSoHieuSuat {
  const t = congDon(ds);
  const n = Math.max(1, ds.length);
  const chia = (x: number) => Math.round(x / n);
  return {
    ...t,
    leadNhan: chia(t.leadNhan),
    daLienHe: chia(t.daLienHe),
    daBookHen: chia(t.daBookHen),
    daLenClb: chia(t.daLenClb),
    tapThu: chia(t.tapThu),
    chot: chia(t.chot),
    doanhSoDaThu: Math.round(t.doanhSoDaThu / n),
    soHopDong: chia(t.soHopDong),
    chiTieu: t.chiTieu === null ? null : Math.round(t.chiTieu / n),
    quaHanChamSoc: chia(t.quaHanChamSoc),
  };
}

/** Các bước của phễu cá nhân, theo thứ tự. `tu` là số của bước, tỉ lệ tính so
    với bước ngay trước. */
export const BUOC_PHEU_CA_NHAN = ['leadNhan', 'daLienHe', 'daBookHen', 'daLenClb', 'tapThu', 'chot'] as const;
export type BuocPheuCaNhan = (typeof BUOC_PHEU_CA_NHAN)[number];

/** Bước mà người này chuyển đổi kém đội nhất (chênh âm lớn nhất, tính bằng
    điểm %). null = tốt hơn hoặc bằng đội ở mọi bước. */
export function buocYeuNhat(toi: ChiSoHieuSuat, doi: ChiSoHieuSuat): { buoc: BuocPheuCaNhan; chenh: number } | null {
  let kq: { buoc: BuocPheuCaNhan; chenh: number } | null = null;
  for (let i = 1; i < BUOC_PHEU_CA_NHAN.length; i++) {
    const b = BUOC_PHEU_CA_NHAN[i] as BuocPheuCaNhan;
    const truoc = BUOC_PHEU_CA_NHAN[i - 1] as BuocPheuCaNhan;
    const d = chenhDiem(tiLe(toi[b], toi[truoc]), tiLe(doi[b], doi[truoc]));
    if (d !== null && d < -0.5 && (kq === null || d < kq.chenh)) kq = { buoc: b, chenh: d };
  }
  return kq;
}

/** Còn thiếu bao nhiêu để đạt chỉ tiêu, và ước bao nhiêu hợp đồng nữa theo
    giá trị TB của chính người đó. null khi chưa đặt chỉ tiêu. */
export function conThieu(c: ChiSoHieuSuat): { tien: number; hopDong: number } | null {
  if (!c.chiTieu) return null;
  const tien = Math.max(0, c.chiTieu - c.doanhSoDaThu);
  const tb = c.soHopDong > 0 ? c.doanhSoDaThu / c.soHopDong : null;
  return { tien, hopDong: tien === 0 ? 0 : tb ? Math.ceil(tien / tb) : 0 };
}

export type SapXepHieuSuat = 'chiTieu' | 'doanhSo' | 'tiLeChot' | 'quaHan';

export const SAP_XEP_HIEU_SUAT: readonly SapXepHieuSuat[] = ['chiTieu', 'doanhSo', 'tiLeChot', 'quaHan'];

/** Xếp người bán, cao trước. Người chưa có chỉ tiêu xuống cuối khi xếp theo %. */
export function sapXepNguoiBan(ds: readonly HieuSuatNguoiBan[], theo: SapXepHieuSuat): HieuSuatNguoiBan[] {
  const giaTri = (n: HieuSuatNguoiBan): number => {
    switch (theo) {
      case 'chiTieu':
        return phanTramChiTieu(n) ?? -1;
      case 'doanhSo':
        return n.doanhSoDaThu;
      case 'tiLeChot':
        return tiLe(n.chot, n.leadNhan) ?? -1;
      case 'quaHan':
        return n.quaHanChamSoc;
    }
  };
  return [...ds].sort((a, b) => giaTri(b) - giaTri(a));
}

/** Mức cảnh báo theo % chỉ tiêu, dùng tô thanh tiến độ. */
export function mucChiTieu(pct: number | null): 'ok' | 'brand' | 'bad' | 'none' {
  if (pct === null) return 'none';
  if (pct >= 0.9) return 'ok';
  if (pct >= 0.65) return 'brand';
  return 'bad';
}

/** Ngưỡng tô màu: phản hồi chậm hơn mục tiêu, quá hạn nhiều. */
export const MUC_TIEU_PHAN_HOI_PHUT = 15;
export const NGUONG_QUA_HAN = 5;
