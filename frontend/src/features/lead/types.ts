export type GiaiDoanLead =
  | 'moi'
  | 'dang-cham'
  | 'hen-trai-nghiem'
  | 'da-den'
  | 'bao-gia'
  | 'thanh-cong'
  | 'that-bai';

export type NguonLead =
  | 'facebook'
  | 'tiktok'
  | 'walk-in'
  | 'hotline'
  | 'gioi-thieu'
  | 'google'
  | 'khac';

export type MucDoUuTien = 'nong' | 'am' | 'lanh';

export type HinhThucTuVan =
  | 'cuoc-goi'
  | 'tin-nhan'
  | 'gap-truc-tiep'
  | 'inbody'
  | 'ghi-chu';

export type KetQuaLienHe =
  | 'nghe-may'
  | 'khong-nghe'
  | 'ban'
  | 'sai-so'
  | 'hen-lai';

export type LocThongMinh =
  | 'tat-ca'
  | 'thieu-sdt'
  | 'nguoi-30-ngay'
  | 'chua-gan-clb'
  | 'chua-gan-nv'
  | 'trung-lap';

export interface NhatKyChamSoc {
  id: string;
  leadId: string;
  thoiDiem: string;
  nhanVienTen: string;
  hinhThuc: HinhThucTuVan;
  ketQua?: KetQuaLienHe;
  chieu?: 'inbound' | 'outbound';
  noiDung: string;
  henLaiLuc?: string;
}

export interface LichHenLead {
  thoiDiem: string;
  noiDung: string;
  hoanThanh?: boolean;
}

export interface ViecCanLam {
  id: string;
  tieuDe: string;
  hoanThanh: boolean;
  ngayTao?: string;
}

export interface ProgressiveProfile {
  baoGiaPct: number;
  dungThuPct: number;
  sanSangBaoGia: boolean;
}

export interface Lead {
  id: string;
  hoTen: string;
  sdt: string;
  email?: string;
  gioiTinh?: 'nam' | 'nu' | 'khac';
  nguon: NguonLead;
  nguonText?: string;
  giaiDoan: GiaiDoanLead;
  giaiDoanText?: string;
  uuTien: MucDoUuTien;
  nhuCau: string;
  nganSachUocTinh?: number;
  gioTapMongMuon?: string;
  locationId: string;
  clbTen?: string;
  vung?: string;
  nhanVienPhuTrachId?: string;
  nhanVienPhuTrachTen?: string;
  lichHenTiepTheo?: LichHenLead;
  viecKe?: string;
  diem?: number | string;
  progressiveProfile?: ProgressiveProfile;
  viecCanLam?: ViecCanLam[];
  version?: string;
  nhatKy: NhatKyChamSoc[];
  taoLuc: string;
  capNhatLuc: string;
  lyDoThatBai?: string;
}

export interface BoLocLead {
  search?: string;
  nguon?: NguonLead;
  giaiDoan?: GiaiDoanLead;
  locationId?: string;
  nhanVienId?: string;
  vung?: string;
  tuNgay?: string;
  denNgay?: string;
  uuTien?: MucDoUuTien;
  locThongMinh?: LocThongMinh;
  cheDoXem?: 'danh-sach' | 'lo-trinh';
}

export interface GiaiDoanInfo {
  id: GiaiDoanLead;
  label: string;
  colorTone: 'brand' | 'ok' | 'warn' | 'bad' | 'neutral';
  pillBg: string;
  pillFg: string;
  badgeDot: string;
}

export const GIAI_DOAN_LIST: readonly GiaiDoanInfo[] = [
  {
    id: 'moi',
    label: 'Lead mới',
    colorTone: 'neutral',
    pillBg: 'bg-slate-100',
    pillFg: 'text-slate-700',
    badgeDot: 'bg-slate-400',
  },
  {
    id: 'dang-cham',
    label: 'Đang chăm sóc',
    colorTone: 'brand',
    pillBg: 'bg-brand-soft',
    pillFg: 'text-brand-ink',
    badgeDot: 'bg-brand',
  },
  {
    id: 'hen-trai-nghiem',
    label: 'Hẹn trải nghiệm',
    colorTone: 'warn',
    pillBg: 'bg-pill-warn-bg',
    pillFg: 'text-pill-warn-fg',
    badgeDot: 'bg-warn',
  },
  {
    id: 'da-den',
    label: 'Đã đến CLB',
    colorTone: 'brand',
    pillBg: 'bg-pill-bg',
    pillFg: 'text-pill-fg',
    badgeDot: 'bg-sky-500',
  },
  {
    id: 'bao-gia',
    label: 'Đàm phán / Báo giá',
    colorTone: 'warn',
    pillBg: 'bg-amber-100',
    pillFg: 'text-amber-800',
    badgeDot: 'bg-amber-500',
  },
  {
    id: 'thanh-cong',
    label: 'Chốt (Won)',
    colorTone: 'ok',
    pillBg: 'bg-pill-ok-bg',
    pillFg: 'text-pill-ok-fg',
    badgeDot: 'bg-ok',
  },
  {
    id: 'that-bai',
    label: 'Đóng / Thất bại',
    colorTone: 'bad',
    pillBg: 'bg-pill-bad-bg',
    pillFg: 'text-pill-bad-fg',
    badgeDot: 'bg-bad',
  },
];

export const NGUON_LABELS: Record<NguonLead, { label: string; badgeClass: string }> = {
  facebook: { label: 'Facebook Ads', badgeClass: 'bg-blue-50 text-blue-700 border-blue-200' },
  tiktok: { label: 'TikTok', badgeClass: 'bg-zinc-100 text-zinc-800 border-zinc-300' },
  'walk-in': { label: 'Khách vãng lai tại club', badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  hotline: { label: 'Hotline / Zalo', badgeClass: 'bg-teal-50 text-teal-700 border-teal-200' },
  'gioi-thieu': { label: 'Giới thiệu từ hội viên', badgeClass: 'bg-purple-50 text-purple-700 border-purple-200' },
  google: { label: 'Google', badgeClass: 'bg-orange-50 text-orange-700 border-orange-200' },
  khac: { label: 'Nguồn khác', badgeClass: 'bg-gray-50 text-gray-700 border-gray-200' },
};
