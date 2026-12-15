import type { GiaTriHoSo, HoSoMoRong } from './types';

/* Hồ sơ mở rộng của khách (Progressive Profile, theo CRM v14) — hàm thuần: danh
   sách ô, nhóm hiển thị, lựa chọn và cách tính % đầy đủ. Các ô này nằm chung form
   Hồ sơ khách (HoSoKhach.tsx), lưu cùng một nút.

   Hai mốc đầy đủ (chỉ để nhắc — backend không chặn bước nào):
     Báo giá  — đạt ≥ 85% ô bước 1 + 2
     Tập thử  — đạt ≥ 85% ô bước 1 + 2 + 3 VÀ đủ ba ô đồng ý
   Ô đã đánh dấu "Không áp dụng" (dữ liệu cũ từ API) tính như đã điền.

   Khoá ô phải khớp whitelist ở LeadHoSoMoRong.java. Nhãn: lead.hsmr.o.<khoá>.
   Lựa chọn của ô chọn lưu nguyên chữ (như CRM v14) để lịch sử thay đổi đọc
   được ngay; riêng Giới tính lưu mã nam / nu / khac vào cột customers.gender. */

export type Buoc = 1 | 2 | 3;
export type KieuO = 'text' | 'textarea' | 'select' | 'number' | 'date' | 'consent';
/** Nhóm trên form: nhuCau nằm trong nhóm Nhu cầu (luôn mở); ba nhóm còn lại
    thu gọn mặc định để form ngắn. */
export type NhomO = 'nhuCau' | 'caNhan' | 'thoiQuen' | 'tapThu';

export interface OHoSo {
  khoa: string;
  buoc: Buoc;
  nhom: NhomO;
  kieu: KieuO;
  /** Ô chọn: giá trị lưu. Nhãn = chính giá trị, trừ Giới tính (dịch qua i18n). */
  luaChon?: readonly string[];
  /** Có khoá gợi ý lead.hsmr.goiY.<khoá> (placeholder). */
  goiY?: boolean;
}

/* Thứ tự trong mỗi nhóm = thứ tự hiện trên form. */
export const O_HO_SO: readonly OHoSo[] = [
  // Nhu cầu — cùng nhóm với Quan tâm / Mục tiêu / Ngân sách
  { khoa: 'vanDe', buoc: 1, nhom: 'nhuCau', kieu: 'text', goiY: true },
  { khoa: 'thoiDiemBatDau', buoc: 1, nhom: 'nhuCau', kieu: 'text', goiY: true },
  // Cá nhân
  { khoa: 'gioiTinh', buoc: 1, nhom: 'caNhan', kieu: 'select', luaChon: ['nam', 'nu', 'khac'] },
  { khoa: 'namSinh', buoc: 1, nhom: 'caNhan', kieu: 'number', goiY: true },
  /* The contract requires the full date of birth (HoSoKhachService), so it sits next to the birth
     year in the always-reached Personal group instead of the collapsed pre-trial group. Still
     step 3, so the completeness percentages do not move. */
  { khoa: 'ngaySinh', buoc: 3, nhom: 'caNhan', kieu: 'date' },
  { khoa: 'quocTich', buoc: 1, nhom: 'caNhan', kieu: 'select', luaChon: ['Việt Nam', 'Nước ngoài'] },
  { khoa: 'khuVuc', buoc: 1, nhom: 'caNhan', kieu: 'text', goiY: true },
  { khoa: 'ngheNghiep', buoc: 2, nhom: 'caNhan', kieu: 'text', goiY: true },
  { khoa: 'congTy', buoc: 2, nhom: 'caNhan', kieu: 'text', goiY: true },
  { khoa: 'lichLamViec', buoc: 2, nhom: 'caNhan', kieu: 'text', goiY: true },
  { khoa: 'kenhLienHe', buoc: 2, nhom: 'caNhan', kieu: 'select', luaChon: ['Zalo', 'Gọi điện', 'Email', 'SMS'] },
  // Thói quen tập
  {
    khoa: 'tinhTrangTap',
    buoc: 2,
    nhom: 'thoiQuen',
    kieu: 'select',
    luaChon: ['Chưa từng tập', 'Đã nghỉ một thời gian', 'Đang tập không đều', 'Đang tập đều'],
  },
  { khoa: 'loiSong', buoc: 2, nhom: 'thoiQuen', kieu: 'select', luaChon: ['Ngồi nhiều', 'Đứng nhiều', 'Di chuyển nhiều', 'Hỗn hợp'] },
  { khoa: 'tungTapO', buoc: 2, nhom: 'thoiQuen', kieu: 'text', goiY: true },
  { khoa: 'banTapCung', buoc: 2, nhom: 'thoiQuen', kieu: 'select', luaChon: ['Có', 'Không', 'Chưa rõ'] },
  { khoa: 'nguoiGioiThieu', buoc: 2, nhom: 'thoiQuen', kieu: 'text', goiY: true },
  { khoa: 'soThichKhac', buoc: 2, nhom: 'thoiQuen', kieu: 'text', goiY: true },
  { khoa: 'ghiChuTuVan', buoc: 2, nhom: 'thoiQuen', kieu: 'textarea', goiY: true },
  // Trước buổi tập thử
  { khoa: 'sucKhoe', buoc: 3, nhom: 'tapThu', kieu: 'text', goiY: true },
  { khoa: 'benhLy', buoc: 3, nhom: 'tapThu', kieu: 'text', goiY: true },
  { khoa: 'nguoiLienHeKhanCap', buoc: 3, nhom: 'tapThu', kieu: 'text', goiY: true },
  { khoa: 'sdtKhanCap', buoc: 3, nhom: 'tapThu', kieu: 'text', goiY: true },
  { khoa: 'dongYDieuKhoan', buoc: 3, nhom: 'tapThu', kieu: 'consent' },
  { khoa: 'dongYDuLieu', buoc: 3, nhom: 'tapThu', kieu: 'consent' },
];

export const BUOC: readonly Buoc[] = [1, 2, 3];
/** Ba nhóm thu gọn, theo thứ tự hiện. */
export const NHOM_THU_GON: readonly Exclude<NhomO, 'nhuCau'>[] = ['caNhan', 'thoiQuen', 'tapThu'];
export const NGUONG_DAT = 85;

const KHOA_HO_SO = new Set(O_HO_SO.map((o) => o.khoa));
const NHOM_CUA = new Map(O_HO_SO.map((o) => [o.khoa, o.nhom]));

/** Khoá thuộc hồ sơ mở rộng (khác các ô hồ sơ cơ bản). */
export function laOHoSoMoRong(khoa: string): boolean {
  return KHOA_HO_SO.has(khoa);
}

export function nhomCua(khoa: string): NhomO | undefined {
  return NHOM_CUA.get(khoa);
}

/** Ô hồ sơ cơ bản cũng tính vào %. Nhãn: lead.ls.<khoá>. */
/** Đủ để tính % đầy đủ — LeadChiTiet thoả sẵn; form Tiếp nhận lead dựng từ các ô đang gõ. */
export interface DuLieuDayDu {
  khachHang: { hoTen?: string; soDienThoai?: string; email?: string };
  nguon?: unknown;
  locationId?: string | null;
  quanTam?: readonly string[];
  mucTieu?: readonly string[];
  nganSachThang?: number | null;
  hoSoMoRong?: HoSoMoRong;
}

type OCoBan = { khoa: string; buoc: Buoc; co: (lead: DuLieuDayDu) => boolean };

const O_CO_BAN: readonly OCoBan[] = [
  { khoa: 'hoTen', buoc: 1, co: (l) => Boolean(l.khachHang.hoTen?.trim()) },
  { khoa: 'soDienThoai', buoc: 1, co: (l) => Boolean(l.khachHang.soDienThoai) },
  { khoa: 'nguon', buoc: 1, co: (l) => Boolean(l.nguon) },
  { khoa: 'email', buoc: 2, co: (l) => Boolean(l.khachHang.email) },
  { khoa: 'clb', buoc: 2, co: (l) => Boolean(l.locationId) },
  { khoa: 'quanTam', buoc: 2, co: (l) => Boolean(l.quanTam?.length) },
  { khoa: 'mucTieu', buoc: 2, co: (l) => Boolean(l.mucTieu?.length) },
  { khoa: 'nganSachThang', buoc: 2, co: (l) => Boolean(l.nganSachThang) },
];

export const DONG_Y = ['dongYDieuKhoan', 'dongYDuLieu'] as const;

export interface MucThieu {
  khoa: string;
  /** true = ô cơ bản (tên, SĐT, email…), false = ô hồ sơ mở rộng. */
  coBan: boolean;
}

export interface Cong {
  phanTram: number;
  dat: boolean;
  thieu: MucThieu[];
}

export function coGiaTri(v: GiaTriHoSo | undefined): boolean {
  return v !== undefined && v !== null && String(v).trim() !== '';
}

/** % đầy đủ tới hết bước `den` (gồm các bước trước). */
function tinhCong(lead: DuLieuDayDu, hs: HoSoMoRong, den: Buoc): Cong {
  const thieu: MucThieu[] = [];
  let tong = 0;
  let du = 0;
  for (const o of O_CO_BAN) {
    if (o.buoc > den) continue;
    tong += 1;
    if (o.co(lead)) du += 1;
    else thieu.push({ khoa: o.khoa, coBan: true });
  }
  for (const o of O_HO_SO) {
    if (o.buoc > den) continue;
    tong += 1;
    if (coGiaTri(hs.giaTri[o.khoa]) || hs.khongApDung[o.khoa]) du += 1;
    else thieu.push({ khoa: o.khoa, coBan: false });
  }
  const phanTram = tong === 0 ? 100 : Math.round((du / tong) * 100);
  let dat = phanTram >= NGUONG_DAT;
  if (den === 3 && DONG_Y.some((k) => !coGiaTri(hs.giaTri[k]))) dat = false;
  return { phanTram, dat, thieu };
}

export function tinhDayDu(lead: DuLieuDayDu): { baoGia: Cong; dungThu: Cong } {
  const hs = lead.hoSoMoRong ?? { giaTri: {}, khongApDung: {} };
  return { baoGia: tinhCong(lead, hs, 2), dungThu: tinhCong(lead, hs, 3) };
}

/** Nhãn i18n của một khoá ô (ô mở rộng hoặc ô cơ bản) — dùng cho lịch sử và chip thiếu. */
export function khoaNhan(khoa: string): string {
  return laOHoSoMoRong(khoa) ? `lead.hsmr.o.${khoa}` : `lead.ls.${khoa}`;
}

/** Giá trị đang lưu → chuỗi cho ô nhập (consent không dùng). */
export function sangChuoi(v: GiaTriHoSo | undefined): string {
  return v === undefined || v === null ? '' : String(v);
}
