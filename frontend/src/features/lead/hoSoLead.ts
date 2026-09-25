import type { DanhMucLead } from './types';

/* Danh mục cho các trường hồ sơ lead: Quan tâm, Mục tiêu. Hàm thuần.

   Nguồn ưu tiên: danhMuc.quanTam / danhMuc.mucTieu do backend trả (GET
   /lead/danh-muc). Chưa có thì Quan tâm lùi về danhMuc.dichVu (id thật, để
   vẫn ghi được cột dichVuQuanTamId cũ), rồi mới tới danh sách dựng sẵn dưới
   đây. Danh sách dựng sẵn chỉ để màn chạy được trong lúc chờ backend — khi
   backend có danh mục thì bỏ. */

export interface MucDanhMuc {
  ma: string;
  ten: string;
}

const QUAN_TAM_MAC_DINH: readonly MucDanhMuc[] = [
  { ma: 'pt', ten: 'Huấn luyện cá nhân (PT)' },
  { ma: 'pilates', ten: 'Pilates' },
  { ma: 'wellness-recovery', ten: 'Wellness & Recovery' },
  { ma: 'dinh-duong', ten: 'Dinh dưỡng' },
  { ma: 'biohacking-longevity', ten: 'Biohacking & Longevity' },
  { ma: 'alpha-scan', ten: 'Đo & đánh giá cơ thể (Alpha Scan)' },
  { ma: 'a-kid-lab', ten: 'Chương trình trẻ em (The A Kid Lab)' },
];

const MUC_TIEU_MAC_DINH: readonly MucDanhMuc[] = [
  { ma: 'giam-can', ten: 'Giảm cân / giảm mỡ' },
  { ma: 'tang-co', ten: 'Tăng cơ / cải thiện vóc dáng' },
  { ma: 'tu-the', ten: 'Cải thiện tư thế (đau lưng, cổ vai gáy)' },
  { ma: 'suc-khoe-tong-quat', ten: 'Sức khỏe tổng quát / giảm stress' },
  { ma: 'hieu-suat-the-thao', ten: 'Tăng hiệu suất thể thao' },
  { ma: 'longevity', ten: 'Sống khỏe dài lâu (Longevity)' },
];

/** Các lựa chọn Quan tâm, kèm cờ `laDichVu` = giá trị là id dịch vụ thật. */
export function danhMucQuanTam(dm?: DanhMucLead): { muc: readonly MucDanhMuc[]; laDichVu: boolean } {
  if (dm?.quanTam?.length) return { muc: dm.quanTam, laDichVu: false };
  if (dm?.dichVu.length) return { muc: dm.dichVu.map((d) => ({ ma: d.id, ten: d.ten })), laDichVu: true };
  return { muc: QUAN_TAM_MAC_DINH, laDichVu: false };
}

export function danhMucMucTieu(dm?: DanhMucLead): readonly MucDanhMuc[] {
  return dm?.mucTieu?.length ? dm.mucTieu : MUC_TIEU_MAC_DINH;
}

/** Email bỏ trống thì hợp lệ; có thì phải đúng dạng tối thiểu a@b.c. */
export function loiEmail(input?: string): string | null {
  if (!input?.trim()) return null;
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(input.trim()) ? null : 'lead.loi.emailSai';
}

/** Hai danh sách có cùng phần tử không (không tính thứ tự). */
export function cungTapHop(a: readonly string[], b: readonly string[]): boolean {
  return a.length === b.length && a.every((x) => b.includes(x));
}
