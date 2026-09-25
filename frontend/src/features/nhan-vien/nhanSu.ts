/* Hàm thuần dùng chung cho màn Nhân sự. */

/** Khoá i18n tên thứ: 0 = Chủ nhật, 1..6 = Thứ 2..Thứ 7 (khớp employees.default_off_dow). */
export const THU: readonly number[] = [1, 2, 3, 4, 5, 6, 0];
export const thuKhoa = (d: number): string => `nhanSu.thu.${d}`;

/** Tháng hiện tại 'YYYY-MM' theo giờ máy. */
export function thangNay(now = new Date()): string {
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}

/** Hôm nay 'YYYY-MM-DD' theo giờ máy. */
export function homNay(now = new Date()): string {
  return `${thangNay(now)}-${String(now.getDate()).padStart(2, '0')}`;
}

/** Số có dấu phẩy thập phân kiểu Việt (26 / 25,5). */
export function soNgay(n: number): string {
  return Number.isInteger(n) ? String(n) : n.toLocaleString('vi-VN', { maximumFractionDigits: 1 });
}

/** Tải một bảng xuống thành CSV (UTF-8 có BOM để Excel đọc đúng tiếng Việt). */
export function xuatCsv(tenFile: string, cot: string[], dong: (string | number | null | undefined)[][]): void {
  const oCsv = (v: string | number | null | undefined) => {
    const s = v === null || v === undefined ? '' : String(v);
    return /[",\n;]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  const noiDung = [cot, ...dong].map((r) => r.map(oCsv).join(',')).join('\r\n');
  const blob = new Blob(['﻿' + noiDung], { type: 'text/csv;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = tenFile.endsWith('.csv') ? tenFile : `${tenFile}.csv`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

/** Tìm không dấu theo tên / biệt danh / mã / SĐT. */
export function khopTim(q: string, ...truong: (string | undefined)[]): boolean {
  const bo = (s: string) =>
    s.toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/đ/g, 'd');
  const k = bo(q.trim());
  if (!k) return true;
  return truong.some((t) => t !== undefined && bo(t).includes(k));
}
