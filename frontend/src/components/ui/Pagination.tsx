'use client';

import { useState, type RefObject } from 'react';
import { ChevronLeft, ChevronRight, ChevronsLeft, ChevronsRight } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { Button } from './Button';

/* Điều hướng trang. `page` đếm từ 1 (CHUAN_UI.md §5).

   Props cũ (page, pageCount, onPageChange) giữ nguyên nghĩa — màn chỉ truyền
   chừng đó vẫn chạy, chỉ đổi cách vẽ. Truyền thêm để có đủ chuẩn:
   - `tongSo` + `kichThuoc`: hiện "41–60 / 1.234";
   - `onKichThuoc`: ô chọn 20 / 50 / 100 dòng mỗi trang;
   - `cuonToi`: đổi trang thì cuộn về đầu vùng này (thường là khung bảng).

   Ẩn hẳn khi chỉ một trang và không còn gì để chọn.

   Điện thoại (<768px): chỉ còn ‹ trang hiện tại › — bỏ đầu/cuối, các ô số khác và "Đến trang". */

export const KICH_THUOC_TRANG = [20, 50, 100] as const;

interface PaginationProps {
  page: number;
  pageCount: number;
  onPageChange: (page: number) => void;
  className?: string;
  /** Tổng số bản ghi (khớp bộ lọc). */
  tongSo?: number;
  /** Số dòng mỗi trang đang dùng. */
  kichThuoc?: number;
  /** Có thì hiện ô chọn số dòng mỗi trang. */
  onKichThuoc?: (kichThuoc: number) => void;
  /** Đổi trang thì cuộn tới đầu phần tử này. */
  cuonToi?: RefObject<HTMLElement | null>;
}

const SO = new Intl.NumberFormat('vi-VN');

/** Các ô số trang: luôn có trang đầu, cuối, trang hiện tại ± 1; chỗ trống thành "…". */
export function cacOTrang(trang: number, tong: number): (number | '…')[] {
  if (tong <= 7) return Array.from({ length: tong }, (_, i) => i + 1);
  const giu = new Set([1, tong, trang - 1, trang, trang + 1]);
  if (trang <= 3) [2, 3, 4].forEach((n) => giu.add(n));
  if (trang >= tong - 2) [tong - 3, tong - 2, tong - 1].forEach((n) => giu.add(n));
  const so = [...giu].filter((n) => n >= 1 && n <= tong).sort((a, b) => a - b);
  const ra: (number | '…')[] = [];
  so.forEach((n, i) => {
    const truoc = so[i - 1];
    if (truoc !== undefined && n - truoc > 1) ra.push('…');
    ra.push(n);
  });
  return ra;
}

export function Pagination({
  page,
  pageCount,
  onPageChange,
  className,
  tongSo,
  kichThuoc,
  onKichThuoc,
  cuonToi,
}: PaginationProps) {
  const t = useT();
  const [denTrang, setDenTrang] = useState('');

  const coChonKichThuoc = onKichThuoc !== undefined && tongSo !== undefined && tongSo > KICH_THUOC_TRANG[0];
  if (pageCount <= 1 && !coChonKichThuoc) return null;

  const tong = Math.max(pageCount, 1);
  const trang = Math.min(Math.max(page, 1), tong);

  function den(p: number) {
    const dich = Math.min(Math.max(Math.trunc(p), 1), tong);
    if (dich === trang) return;
    onPageChange(dich);
    cuonToi?.current?.scrollIntoView({ block: 'start' });
  }

  const tu = tongSo !== undefined && kichThuoc ? Math.min((trang - 1) * kichThuoc + 1, tongSo) : null;
  const denSo = tongSo !== undefined && kichThuoc ? Math.min(trang * kichThuoc, tongSo) : null;

  return (
    <div className={cn('flex flex-wrap items-center justify-between gap-x-4 gap-y-2 text-sm text-muted', className)}>
      <div className="flex flex-wrap items-center gap-3">
        <span className="tabular-nums">
          {tongSo !== undefined && tu !== null && denSo !== null
            ? t('phanTrang.hienThi', { tu: SO.format(tu), den: SO.format(denSo), tong: SO.format(tongSo) })
            : t('nen.trang', { trang, tong })}
        </span>
        {coChonKichThuoc ? (
          <select
            aria-label={t('phanTrang.soDongMoiTrang')}
            value={kichThuoc ?? KICH_THUOC_TRANG[0]}
            onChange={(e) => onKichThuoc(Number(e.target.value))}
            className="field h-8 w-auto py-0 pr-8 text-xs max-xl:h-10"
          >
            {KICH_THUOC_TRANG.map((n) => (
              <option key={n} value={n}>
                {t('phanTrang.soDong', { so: n })}
              </option>
            ))}
          </select>
        ) : null}
      </div>

      {tong > 1 ? (
        <nav aria-label={t('phanTrang.dieuHuong')} className="flex flex-wrap items-center gap-1">
          <Button variant="ghost" size="icon" className="max-md:hidden" aria-label={t('phanTrang.trangDau')} disabled={trang <= 1} onClick={() => den(1)}>
            <ChevronsLeft className="h-4 w-4" aria-hidden />
          </Button>
          <Button variant="ghost" size="icon" aria-label={t('phanTrang.trangTruoc')} disabled={trang <= 1} onClick={() => den(trang - 1)}>
            <ChevronLeft className="h-4 w-4" aria-hidden />
          </Button>
          {cacOTrang(trang, tong).map((o, i) =>
            o === '…' ? (
              <span key={`cach-${i}`} className="px-1 max-md:hidden" aria-hidden>
                …
              </span>
            ) : (
              <Button
                key={o}
                variant={o === trang ? 'primary' : 'ghost'}
                size="sm"
                aria-label={t('phanTrang.trangSo', { so: o })}
                aria-current={o === trang ? 'page' : undefined}
                onClick={() => den(o)}
                className={cn('min-w-8 px-2 tabular-nums max-xl:min-w-10', o !== trang && 'max-md:hidden')}
              >
                {o}
              </Button>
            ),
          )}
          <Button variant="ghost" size="icon" aria-label={t('phanTrang.trangSau')} disabled={trang >= tong} onClick={() => den(trang + 1)}>
            <ChevronRight className="h-4 w-4" aria-hidden />
          </Button>
          <Button variant="ghost" size="icon" className="max-md:hidden" aria-label={t('phanTrang.trangCuoi')} disabled={trang >= tong} onClick={() => den(tong)}>
            <ChevronsRight className="h-4 w-4" aria-hidden />
          </Button>
          {tong > 7 ? (
            <label className="ml-2 flex items-center gap-1.5 text-xs max-md:hidden">
              {t('phanTrang.denTrang')}
              <input
                type="text"
                inputMode="numeric"
                data-enter="rieng"
                value={denTrang}
                onChange={(e) => setDenTrang(e.target.value.replace(/\D/g, ''))}
                onKeyDown={(e) => {
                  if (e.key !== 'Enter' || e.nativeEvent.isComposing) return;
                  e.preventDefault();
                  if (denTrang) den(Number(denTrang));
                  setDenTrang('');
                }}
                className="field h-8 w-14 py-0 text-center text-xs tabular-nums max-xl:h-10"
              />
            </label>
          ) : null}
        </nav>
      ) : null}
    </div>
  );
}
