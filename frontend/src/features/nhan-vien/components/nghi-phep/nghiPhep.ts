/* Hàm thuần của khu Nghỉ & OFF: màu trạng thái đơn, tính ngày, gom theo tuần.
   Ngày luôn là chuỗi 'YYYY-MM-DD' giờ địa phương — không đi qua toISOString
   (xem lib/format/date.ts). */

import { mondayOf, toIsoDate } from '@/lib/format';
import { LOAI_PHEP, type LoaiNghi, type TrangThaiDon } from '../../nhanSuTypes';

export type ToneDon = 'default' | 'ok' | 'warn' | 'bad';

export const TONE_DON: Record<TrangThaiDon, ToneDon> = {
  requested: 'warn',
  approved: 'ok',
  rejected: 'bad',
  cancelled: 'default',
};

/** Mọi loại nghỉ, OFF tuần đứng đầu — dùng cho bộ lọc. */
export const LOAI_NGHI: readonly LoaiNghi[] = ['weekly_off', ...LOAI_PHEP];

/** 'YYYY-MM-DD' → Date 0h địa phương; null nếu không đọc được. */
export function docNgay(iso: string): Date | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso);
  if (!m) return null;
  const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  return Number.isNaN(d.getTime()) ? null : d;
}

/** Thứ trong tuần (0 = Chủ nhật) của một ngày; null nếu ngày hỏng. */
export function thuCua(iso: string): number | null {
  const d = docNgay(iso);
  return d ? d.getDay() : null;
}

/** Khoá tuần thứ Hai → Chủ nhật: ngày thứ Hai của tuần chứa `iso`. */
export function khoaTuan(iso: string): string {
  const d = docNgay(iso);
  return d ? toIsoDate(mondayOf(d)) : iso;
}

/** Số ngày tính cả hai đầu; null nếu thiếu hoặc đến trước từ. */
export function soNgayGiua(tu: string, den: string): number | null {
  const a = docNgay(tu);
  const b = docNgay(den);
  if (!a || !b) return null;
  const n = Math.round((b.getTime() - a.getTime()) / 86_400_000) + 1;
  return n >= 1 ? n : null;
}

/** Những ngày trong danh sách rơi vào cùng một tuần với ngày khác. */
export function ngayTrungTuan(ds: readonly string[]): Set<string> {
  const theoTuan = new Map<string, string[]>();
  for (const n of ds) {
    const k = khoaTuan(n);
    theoTuan.set(k, [...(theoTuan.get(k) ?? []), n]);
  }
  const trung = new Set<string>();
  for (const nhom of theoTuan.values()) if (nhom.length > 1) nhom.forEach((n) => trung.add(n));
  return trung;
}

/** Bỏ tiền tố "+1 · " / "−1 · " của nhãn loại công bù khi đã có cột ±. */
export function boTienToCong(nhan: string): string {
  return nhan.replace(/^[+−-]1\s·\s/, '');
}
