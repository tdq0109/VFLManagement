import type { BuocPheu, LeadStage, LeadTomTat, LoaiTapThu, LocNhanh } from './types';

/* Luật của Lead Flow — hàm thuần, không React, không t().

   Page / Báo cáo Data → 1 Lead mới → 2 Sale take care → 3 Đã book hẹn →
   4 Đã lên CLB → 5 Trial Club / PT → 6 Done MBS/PT | Không đăng ký → 7 Đổ về MBS.

   Ngoài luồng chính: lost từ bất kỳ bước đang mở nào; walk-in đi thẳng
   new → visited. Đây là bản sao để ẩn/hiện nút — DB (CHECK constraint + view
   v_lead_funnel) và .NET mới là nơi chặn thật. */

export const STAGES: readonly LeadStage[] = [
  'new',
  'caring',
  'booked',
  'visited',
  'trial_club',
  'trial_pt',
  'won',
  'lost',
];

/** Giá trị lọc "chưa giao sale" gửi lên API ở tham số saleId. */
export const SALE_CHUA_GIAO = '__none';

export function dangMo(stage: LeadStage): boolean {
  return stage !== 'won' && stage !== 'lost';
}

/** Bảy bước của sơ đồ, theo đúng thứ tự vẽ. `stages` là các giá trị DB thuộc bước. */
export interface BuocFlow {
  so: number;
  buoc: BuocPheu;
  stages: readonly LeadStage[];
  /** Khoá i18n tên bước và mô tả ngắn. */
  nhanKhoa: string;
  moTaKhoa: string;
}

export const BUOC_FLOW: readonly BuocFlow[] = [
  { so: 1, buoc: 'new', stages: ['new'], nhanKhoa: 'lead.buoc.new', moTaKhoa: 'lead.buoc.newMoTa' },
  { so: 2, buoc: 'caring', stages: ['caring'], nhanKhoa: 'lead.buoc.caring', moTaKhoa: 'lead.buoc.caringMoTa' },
  { so: 3, buoc: 'booked', stages: ['booked'], nhanKhoa: 'lead.buoc.booked', moTaKhoa: 'lead.buoc.bookedMoTa' },
  { so: 4, buoc: 'visited', stages: ['visited'], nhanKhoa: 'lead.buoc.visited', moTaKhoa: 'lead.buoc.visitedMoTa' },
  { so: 5, buoc: 'trial', stages: ['trial_club', 'trial_pt'], nhanKhoa: 'lead.buoc.trial', moTaKhoa: 'lead.buoc.trialMoTa' },
  { so: 6, buoc: 'won', stages: ['won', 'lost'], nhanKhoa: 'lead.buoc.ketQua', moTaKhoa: 'lead.buoc.ketQuaMoTa' },
  { so: 7, buoc: 'mbs', stages: ['won'], nhanKhoa: 'lead.buoc.mbs', moTaKhoa: 'lead.buoc.mbsMoTa' },
];

/** Số thứ tự bước (1–7) mà lead đang đứng. lost tính ở bước 6. */
export function soBuocCua(lead: Pick<LeadTomTat, 'stage' | 'laHoiVien'>): number {
  switch (lead.stage) {
    case 'new':
      return 1;
    case 'caring':
      return 2;
    case 'booked':
      return 3;
    case 'visited':
      return 4;
    case 'trial_club':
    case 'trial_pt':
      return 5;
    case 'won':
      return lead.laHoiVien ? 7 : 6;
    case 'lost':
      return 6;
  }
}

/** Lead có thuộc một nhóm bước trên phễu không. */
export function thuocBuoc(lead: Pick<LeadTomTat, 'stage' | 'laHoiVien'>, buoc: BuocPheu): boolean {
  switch (buoc) {
    case 'trial':
      return lead.stage === 'trial_club' || lead.stage === 'trial_pt';
    case 'mbs':
      return lead.stage === 'won' && lead.laHoiVien;
    default:
      return lead.stage === buoc;
  }
}

/** Các bước chuyển hợp lệ. booked → caring là khi khách vắng / huỷ hẹn. */
const CHUYEN: Record<LeadStage, readonly LeadStage[]> = {
  new: ['caring', 'visited', 'lost'],
  caring: ['booked', 'visited', 'lost'],
  booked: ['visited', 'caring', 'lost'],
  visited: ['trial_club', 'trial_pt', 'won', 'lost'],
  trial_club: ['trial_pt', 'won', 'lost'],
  trial_pt: ['won', 'lost'],
  won: [],
  lost: [],
};

export function chuyenDuoc(tu: LeadStage, den: LeadStage): boolean {
  return CHUYEN[tu].includes(den);
}

/** session_kind quyết định stage sau buổi tập thử. */
export function stageTapThu(loai: LoaiTapThu): LeadStage {
  return loai === 'pt' ? 'trial_pt' : 'trial_club';
}

/** Tông màu của stage, ánh xạ sang token Tailwind ở StagePill. */
export type TongStage = 'neutral' | 'brand' | 'info' | 'warn' | 'violet' | 'ok' | 'bad';

export const TONG_STAGE: Record<LeadStage, TongStage> = {
  new: 'neutral',
  caring: 'brand',
  booked: 'info',
  visited: 'warn',
  trial_club: 'violet',
  trial_pt: 'violet',
  won: 'ok',
  lost: 'bad',
};

/* ---------- Kiểm tra lệch dữ liệu (v_lead_funnel) ---------- */

/** Trả danh sách khoá i18n mô tả chỗ stage không khớp bằng chứng thực tế.
    Rỗng là khớp. Mỗi khoá tương ứng một kiểm tra của migration. */
export function kiemTraLech(lead: LeadTomTat): string[] {
  const loi: string[] = [];
  switch (lead.stage) {
    case 'booked':
      if (!lead.lichHen) loi.push('lead.lech.bookedKhongCoHen');
      break;
    case 'visited':
      if (!lead.luotDen) loi.push('lead.lech.visitedKhongCoLuotDen');
      break;
    case 'trial_club':
    case 'trial_pt':
      if (!lead.tapThu) loi.push('lead.lech.trialKhongCoBuoi');
      else if (stageTapThu(lead.tapThu.loai) !== lead.stage) loi.push('lead.lech.trialSaiLoai');
      break;
    case 'won':
      if (!lead.hopDong) loi.push('lead.lech.wonKhongCoHopDong');
      if (!lead.laHoiVien) loi.push('lead.lech.wonChuaVeMbs');
      break;
    case 'lost':
      if (!lead.lyDoKhongDangKy) loi.push('lead.lech.lostKhongLyDo');
      break;
    default:
      break;
  }
  return loi;
}

/* ---------- Lọc nhanh ---------- */

function cungNgay(a: Date, b: Date): boolean {
  return (
    a.getFullYear() === b.getFullYear() &&
    a.getMonth() === b.getMonth() &&
    a.getDate() === b.getDate()
  );
}

export function quaHanChamSoc(lead: LeadTomTat, now: Date): boolean {
  if (!dangMo(lead.stage) || !lead.henChamSocLuc) return false;
  return new Date(lead.henChamSocLuc).getTime() < now.getTime();
}

export function coHenHomNay(lead: LeadTomTat, now: Date): boolean {
  if (lead.stage === 'booked' && lead.lichHen?.trangThai === 'scheduled') {
    if (cungNgay(new Date(lead.lichHen.batDau), now)) return true;
  }
  if (
    (lead.stage === 'trial_club' || lead.stage === 'trial_pt') &&
    lead.tapThu?.trangThai === 'booked' &&
    cungNgay(new Date(lead.tapThu.batDau), now)
  ) {
    return true;
  }
  return false;
}

export function khopLocNhanh(lead: LeadTomTat, loc: LocNhanh, now: Date): boolean {
  switch (loc) {
    case 'chua-co-so':
      return dangMo(lead.stage) && !lead.khachHang.coSo;
    case 'chua-giao-sale':
      return dangMo(lead.stage) && !lead.saleId;
    case 'qua-han':
      return quaHanChamSoc(lead, now);
    case 'hen-hom-nay':
      return coHenHomNay(lead, now);
    case 'lech-du-lieu':
      return kiemTraLech(lead).length > 0;
  }
}

export const LOC_NHANH: readonly LocNhanh[] = [
  'hen-hom-nay',
  'qua-han',
  'chua-giao-sale',
  'chua-co-so',
  'lech-du-lieu',
];

/* ---------- Kiểm tra form ---------- */

/** ck_customers_has_contact: phải có SĐT hoặc Facebook. Trả khoá lỗi hoặc null. */
export function loiLienHe(soDienThoai?: string, facebookUrl?: string, facebookPsid?: string): string | null {
  const coSo = Boolean(soDienThoai?.trim());
  const coFb = Boolean(facebookUrl?.trim() || facebookPsid?.trim());
  return coSo || coFb ? null : 'lead.loi.canLienHe';
}

/** SĐT Việt Nam: 10 số bắt đầu bằng 0 (cho phép dấu cách/chấm khi gõ). */
export function chuanHoaSdt(input: string): string {
  return input.replace(/[\s.\-()]/g, '');
}

export function loiSdt(input?: string): string | null {
  if (!input?.trim()) return null;
  return /^0\d{9}$/.test(chuanHoaSdt(input)) ? null : 'lead.loi.sdtSai';
}
