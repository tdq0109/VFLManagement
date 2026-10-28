import { normalize } from '@/lib/format/text';
import type { TaoTenantInput } from './types';

/* Hàm thuần cho form tạo doanh nghiệp: gợi ý mã, sinh mật khẩu, kiểm tra
   trước khi gửi (cùng luật với TenantAdminService.java — backend vẫn kiểm lại). */

export const MA_TENANT = /^[A-Z0-9][A-Z0-9_-]{1,29}$/;
export const MA_CLB = /^[A-Z0-9][A-Z0-9_-]{0,29}$/;
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** "Trial Gym Sài Gòn" → "TRIAL-GYM-SAI-GON" (tối đa 30 ký tự). */
export function goiYMa(ten: string): string {
  return normalize(ten)
    .toUpperCase()
    .replace(/[^A-Z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 30)
    .replace(/-+$/g, '');
}

/** Chuẩn hoá mã người dùng gõ: chữ in hoa, bỏ ký tự lạ. */
export function chuanMa(v: string): string {
  return v.toUpperCase().replace(/[^A-Z0-9_-]/g, '').slice(0, 30);
}

/** Mật khẩu 12 ký tự, có chữ hoa, chữ thường và số; bỏ ký tự dễ nhầm (0/O, 1/l/I). */
export function taoMatKhau(): string {
  const hoa = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
  const thuong = 'abcdefghijkmnpqrstuvwxyz';
  const so = '23456789';
  const tatCa = hoa + thuong + so;
  const ngauNhien = (n: number) => {
    const a = new Uint32Array(n);
    crypto.getRandomValues(a);
    return Array.from(a);
  };
  const [h, t, s, ...con] = ngauNhien(12);
  const kyTu = [
    hoa[(h ?? 0) % hoa.length],
    thuong[(t ?? 0) % thuong.length],
    so[(s ?? 0) % so.length],
    ...con.map((x) => tatCa[x % tatCa.length]),
  ];
  // Xáo để ba ký tự bắt buộc không luôn nằm đầu.
  const tron = ngauNhien(kyTu.length);
  return kyTu
    .map((c, i) => ({ c, k: tron[i] ?? 0 }))
    .sort((a, b) => a.k - b.k)
    .map((x) => x.c)
    .join('');
}

export function loiMatKhau(mk: string): string | null {
  if (mk.length < 8) return 'tenant.loi.matKhauNgan';
  if (!/[A-Za-z]/.test(mk) || !/\d/.test(mk)) return 'tenant.loi.matKhauChuSo';
  return null;
}

/** Lỗi theo field (khoá i18n) — cùng tên field với ProblemDetails của backend. */
export function kiemTao(v: TaoTenantInput): Record<string, string> {
  const loi: Record<string, string> = {};
  if (v.ten.trim().length < 2) loi.ten = 'tenant.loi.ten';
  if (!MA_TENANT.test(v.ma)) loi.ma = 'tenant.loi.ma';
  if (v.dungThu && (!v.soNgayDungThu || v.soNgayDungThu < 1 || v.soNgayDungThu > 365)) {
    loi.soNgayDungThu = 'tenant.loi.soNgay';
  }
  const daCo = new Set<string>();
  v.clb.forEach((c, i) => {
    if (!MA_CLB.test(c.ma)) loi[`clb.${i}.ma`] = 'tenant.loi.maClb';
    else if (daCo.has(c.ma)) loi[`clb.${i}.ma`] = 'tenant.loi.trungMaClb';
    daCo.add(c.ma);
    if (!c.ten.trim()) loi[`clb.${i}.ten`] = 'tenant.loi.tenClb';
  });
  if (!v.quanTri.hoTen.trim()) loi['quanTri.hoTen'] = 'tenant.loi.hoTen';
  if (!EMAIL.test(v.quanTri.email.trim())) loi['quanTri.email'] = 'tenant.loi.email';
  const mk = loiMatKhau(v.quanTri.matKhau);
  if (mk) loi['quanTri.matKhau'] = mk;
  return loi;
}
