import type { BuocPheu, DanhMucLead, LeadStage, LeadStageLichSu, LeadTomTat, LocNhanh, NguoiPhuTrach } from './types';

/* Luật giai đoạn Lead theo SRS v1.0 (mục 6.4, CRM-10, BR-41) — hàm thuần, không React, không t().

   1 Mới → 2 Đã giao → 3 Đang liên hệ → 4 Đã hẹn → 5 Đã đến CLB → 6 Trải nghiệm →
   7 Đang tư vấn → 8 Thành công | Không thành công → 9 Đổ về MBS.

   - Được chuyển tới BẤT KỲ giai đoạn chưa đóng phía sau, không cần đi lần lượt.
   - Lùi duy nhất: Đã hẹn → Đang liên hệ khi huỷ hẹn / khách không đến (hệ thống tự làm).
   - Thành công chỉ do hệ thống đặt khi khoản thu đầu tiên được xác nhận.
   - Không thành công từ mọi giai đoạn chưa đóng, có lý do.

   Đây là bản sao để ẩn/hiện nút — DB (ck_leads_stage, V31) và backend (LeadFlow.java)
   mới là nơi chặn thật. */

export const STAGES: readonly LeadStage[] = [
  'new',
  'assigned',
  'contacted',
  'appointment',
  'visited',
  'trial',
  'consulting',
  'won',
  'lost',
];

/** Bảy giai đoạn chưa đóng, theo thứ tự. */
export const STAGES_MO: readonly LeadStage[] = STAGES.slice(0, 7);

/** Giá trị lọc "chưa giao sale" gửi lên API ở tham số saleId. */
export const SALE_CHUA_GIAO = '__none';

export function dangMo(stage: LeadStage): boolean {
  return stage !== 'won' && stage !== 'lost';
}

/** Lịch sử trước V31 còn giá trị cũ — quy về giai đoạn SRS tương ứng. */
export function chuanHoaStage(stage: LeadStageLichSu): LeadStage {
  switch (stage) {
    case 'caring':
      return 'contacted';
    case 'booked':
      return 'appointment';
    case 'trial_club':
    case 'trial_pt':
      return 'trial';
    default:
      return stage;
  }
}

/** Chín bước của sơ đồ, theo đúng thứ tự vẽ. `stages` là các giá trị DB thuộc bước. */
export interface BuocFlow {
  so: number;
  buoc: BuocPheu;
  stages: readonly LeadStage[];
  /** Khoá i18n tên bước và mô tả ngắn. */
  nhanKhoa: string;
  moTaKhoa: string;
}

/** Bước gộp Thành công / Không thành công, và bước Đổ về MBS. */
export const SO_BUOC_KET_QUA = 8;
export const SO_BUOC_MBS = 9;
export const TONG_BUOC = 9;

const buocDon = (so: number, stage: LeadStage): BuocFlow => ({
  so,
  buoc: stage,
  stages: [stage],
  nhanKhoa: `lead.buoc.${stage}`,
  moTaKhoa: `lead.buoc.${stage}MoTa`,
});

export const BUOC_FLOW: readonly BuocFlow[] = [
  ...STAGES_MO.map((s, i) => buocDon(i + 1, s)),
  { so: SO_BUOC_KET_QUA, buoc: 'won', stages: ['won', 'lost'], nhanKhoa: 'lead.buoc.ketQua', moTaKhoa: 'lead.buoc.ketQuaMoTa' },
  { so: SO_BUOC_MBS, buoc: 'mbs', stages: ['won'], nhanKhoa: 'lead.buoc.mbs', moTaKhoa: 'lead.buoc.mbsMoTa' },
];

/** Số thứ tự bước (1–9) mà lead đang đứng. lost tính ở bước 8. */
export function soBuocCua(lead: { stage: LeadStageLichSu; laHoiVien: boolean }): number {
  const stage = chuanHoaStage(lead.stage);
  switch (stage) {
    case 'won':
      return lead.laHoiVien ? SO_BUOC_MBS : SO_BUOC_KET_QUA;
    case 'lost':
      return SO_BUOC_KET_QUA;
    default:
      return STAGES_MO.indexOf(stage) + 1;
  }
}

/** Lead có thuộc một nhóm bước trên phễu không. */
export function thuocBuoc(lead: Pick<LeadTomTat, 'stage' | 'laHoiVien'>, buoc: BuocPheu): boolean {
  if (buoc === 'mbs') return lead.stage === 'won' && lead.laHoiVien;
  return lead.stage === buoc;
}

/** `den` là giai đoạn chưa đóng nằm sau `tu`. */
export function laSau(tu: LeadStage, den: LeadStage): boolean {
  return STAGES_MO.includes(den) && STAGES.indexOf(den) > STAGES.indexOf(tu);
}

/** Bước chuyển hợp lệ ở mức luật (gồm cả bước hệ thống tự làm). */
export function chuyenDuoc(tu: LeadStage, den: LeadStage): boolean {
  if (!dangMo(tu) || tu === den) return false;
  if (den === 'won' || den === 'lost') return true;
  if (tu === 'appointment' && den === 'contacted') return true;
  return laSau(tu, den);
}

/** Giai đoạn sale tự chuyển tới được (CRM-10): chưa đóng, phía sau giai đoạn hiện tại. */
export function giaiDoanChuyenTay(tu: LeadStage): LeadStage[] {
  return dangMo(tu) ? STAGES_MO.filter((s) => laSau(tu, s)) : [];
}

/** Tông màu của stage, ánh xạ sang token Tailwind ở StagePill. */
export type TongStage = 'neutral' | 'brand' | 'info' | 'warn' | 'violet' | 'ok' | 'bad';

export const TONG_STAGE: Record<LeadStage, TongStage> = {
  new: 'neutral',
  assigned: 'neutral',
  contacted: 'brand',
  appointment: 'info',
  visited: 'warn',
  trial: 'violet',
  consulting: 'brand',
  won: 'ok',
  lost: 'bad',
};

/* ---------- Kiểm tra lệch dữ liệu (v_lead_funnel) ---------- */

/** Trả danh sách khoá i18n mô tả chỗ stage không khớp bằng chứng thực tế.
    Rỗng là khớp. Mỗi khoá tương ứng một kiểm tra của migration. */
export function kiemTraLech(lead: LeadTomTat): string[] {
  const loi: string[] = [];
  switch (lead.stage) {
    case 'appointment':
      if (!lead.lichHen) loi.push('lead.lech.bookedKhongCoHen');
      break;
    case 'visited':
      if (!lead.luotDen) loi.push('lead.lech.visitedKhongCoLuotDen');
      break;
    case 'trial':
      /* CRM-08: vé trải nghiệm (vé gym / MBS) cũng là bằng chứng của bước này. */
      if (!lead.tapThu && !lead.coVeTraiNghiem) loi.push('lead.lech.trialKhongCoBuoi');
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

/** Hẹn tư vấn / buổi thử hôm nay của lead đang mở, ở bất kỳ giai đoạn nào (khớp backend). */
export function coHenHomNay(lead: LeadTomTat, now: Date): boolean {
  if (!dangMo(lead.stage)) return false;
  if (lead.lichHen?.trangThai === 'scheduled' && cungNgay(new Date(lead.lichHen.batDau), now)) return true;
  return lead.tapThu?.trangThai === 'booked' && cungNgay(new Date(lead.tapThu.batDau), now);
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

/** SĐT dạng lưu: bỏ dấu cách / chấm / gạch / ngoặc khi gõ. */
export function chuanHoaSdt(input: string): string {
  return input.replace(/[\s.\-()]/g, '');
}

export function loiSdt(input?: string): string | null {
  if (!input?.trim()) return null;
  return isValidPhone(chuanHoaSdt(input)) ? null : 'lead.loi.sdtSai';
}

/** Vietnamese number: 0 + 9 digits. Foreign number: optional +, then digits; no length cap beyond the 30-char column. */
export function isValidPhone(normalized: string): boolean {
  return /^(0\d{9}|\+?[1-9]\d{6,28})$/.test(normalized);
}

/** People a lead can be assigned to (Sale + PT). Falls back to the two separate lists when the server has no merged one. */
export function nguoiPhuTrachCua(danhMuc?: Pick<DanhMucLead, 'sale' | 'hlv' | 'phuTrach'>): NguoiPhuTrach[] {
  if (!danhMuc) return [];
  if (danhMuc.phuTrach) return danhMuc.phuTrach;
  const thay = new Set(danhMuc.sale.map((n) => `${n.id}@${n.locationId}`));
  return [
    ...danhMuc.sale.map((n) => ({ ...n, nhom: 'sale' as const })),
    ...danhMuc.hlv.filter((n) => !thay.has(`${n.id}@${n.locationId}`)).map((n) => ({ ...n, nhom: 'pt' as const })),
  ];
}
