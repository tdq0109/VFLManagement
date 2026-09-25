'use client';

import { useState, type InputHTMLAttributes, type ReactNode } from 'react';
import { Download, Search } from 'lucide-react';
import { Button, Td } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { moneyInput, parseVnd } from '@/lib/format';
import { cn } from '@/lib/utils';
import { khopTim } from '../../nhanSu';
import type { NguoiRutGon } from '../../nhanSuTypes';

/* Mảnh dùng chung của khu Bảng lương.

   - ThanhCongCu: một hàng công cụ giống nhau ở mọi mục (Tháng · Tìm · nút riêng
     của mục · Xuất CSV). Trạng thái tháng / chuỗi tìm nằm ở BangLuongKhu nên đổi
     mục không mất; mỗi mục tự dựng thanh này để gắn đúng hàm xuất bảng nó đang
     hiện (BHXH là ảnh chụp hiện tại nên ẩn ô tháng).
   - ChonNho: nút bật nhỏ cho lựa chọn bên trong một mục (Bán hàng / Giảng dạy…).
   - SoTienCoDau: ô tiền nhận cả số âm (dòng khấu trừ trên phiếu lương) —
     MoneyInput định dạng lại ngay nên không gõ được dấu "-" đứng một mình. */

/** Props mà BangLuongKhu truyền cho từng mục để dựng thanh công cụ. */
export interface CongCuProps {
  onXuat?: () => void;
  coTheXuat?: boolean;
  anThang?: boolean;
  /** Nút riêng của mục, nằm trước "Xuất CSV". */
  them?: ReactNode;
}

export type DungCongCu = (p: CongCuProps) => ReactNode;

interface ThanhCongCuProps extends CongCuProps {
  thang: string;
  onThang: (v: string) => void;
  tim: string;
  onTim: (v: string) => void;
}

export function ThanhCongCu({ thang, onThang, tim, onTim, anThang, onXuat, coTheXuat = true, them }: ThanhCongCuProps) {
  const t = useT();
  return (
    <div className="flex flex-wrap items-center gap-2">
      {anThang ? null : (
        <label className="flex items-center gap-1.5 text-sm text-muted">
          {t('nhanSu.chung.thang')}
          <input
            type="month"
            value={thang}
            onChange={(e) => e.target.value && onThang(e.target.value)}
            className="field h-9 w-40 py-1.5 text-sm"
          />
        </label>
      )}
      <label className="relative min-w-[200px] flex-[1_1_240px] sm:max-w-sm">
        <span className="sr-only">{t('nhanSu.luong.tim')}</span>
        <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
        <input
          type="search"
          value={tim}
          onChange={(e) => onTim(e.target.value)}
          placeholder={t('nhanSu.luong.tim')}
          className="field h-9 py-1.5 pl-8 text-sm"
        />
      </label>
      <div className="ml-auto flex flex-wrap items-center gap-2">
        {them}
        {onXuat ? (
          <Button variant="ghost" size="sm" className="h-9" onClick={onXuat} disabled={!coTheXuat}>
            <Download className="h-4 w-4" aria-hidden />
            {t('nhanSu.chung.xuatCsv')}
          </Button>
        ) : null}
      </div>
    </div>
  );
}

export interface LuaChon<K extends string> {
  id: K;
  nhan: string;
}

/** Nút bật nhỏ (aria-pressed) — lựa chọn phụ bên trong một mục. */
export function ChonNho<K extends string>({
  muc,
  chon,
  onChon,
  ariaLabel,
}: {
  muc: readonly LuaChon<K>[];
  chon: K;
  onChon: (k: K) => void;
  ariaLabel: string;
}) {
  return (
    <div role="group" aria-label={ariaLabel} className="inline-flex flex-wrap rounded-control border border-line bg-surface p-0.5">
      {muc.map((m) => (
        <button
          key={m.id}
          type="button"
          aria-pressed={chon === m.id}
          onClick={() => onChon(m.id)}
          className={cn(
            'rounded-[8px] px-2.5 py-1 text-xs font-semibold transition-colors',
            chon === m.id ? 'bg-brand text-white' : 'text-muted hover:text-ink',
          )}
        >
          {m.nhan}
        </button>
      ))}
    </div>
  );
}

/** Lọc theo tên / mã / biệt danh (không dấu). */
export function khopNguoi(tim: string, nv: NguoiRutGon): boolean {
  return khopTim(tim, nv.hoTen, nv.maNhanVien, nv.bietDanh);
}

/** Ô tên trong bảng: họ tên đậm + biệt danh nhạt. */
export function TenNguoi({ nv, phu }: { nv: NguoiRutGon; phu?: ReactNode }) {
  return (
    <div className="min-w-0">
      <span className="font-semibold text-ink">{nv.hoTen}</span>
      {nv.bietDanh ? <span className="ml-1 text-xs text-muted">({nv.bietDanh})</span> : null}
      {phu}
    </div>
  );
}

/** Hàng báo "không ai khớp" khi chuỗi tìm lọc hết dòng. */
export function HangKhongKhop({ cot }: { cot: number }) {
  const t = useT();
  return (
    <tr>
      <Td colSpan={cot} className="py-8 text-center text-sm text-muted">
        {t('nhanSu.luong.khongKhop')}
      </Td>
    </tr>
  );
}

/** Tên file CSV: tiền tố + kỳ + CLB. */
export function tenFile(tienTo: string, ky: string | undefined, locationId: string | undefined): string {
  return [tienTo, ky, locationId ? `clb-${locationId}` : 'tat-ca-clb'].filter(Boolean).join('_');
}

export const tong = <T,>(ds: readonly T[], lay: (x: T) => number): number => ds.reduce((s, x) => s + lay(x), 0);

interface SoTienCoDauProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'type'> {
  value: number;
  onValueChange: (v: number) => void;
}

/** Ô tiền cho phép âm: giữ nguyên chữ đang gõ khi đang nhập, định dạng lại lúc rời ô. */
export function SoTienCoDau({ value, onValueChange, className, onBlur, ...props }: SoTienCoDauProps) {
  const [dangGo, setDangGo] = useState<string | null>(null);
  return (
    <input
      inputMode="numeric"
      className={cn('field text-right tabular-nums', value < 0 && 'text-bad', className)}
      value={dangGo ?? (value === 0 ? '' : moneyInput(value))}
      placeholder="0"
      onChange={(e) => {
        setDangGo(e.target.value);
        onValueChange(parseVnd(e.target.value));
      }}
      onBlur={(e) => {
        setDangGo(null);
        onBlur?.(e);
      }}
      {...props}
    />
  );
}
