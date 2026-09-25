'use client';

import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { giaBanCua, type DongSanPhamMan } from '../gia';
import { SAN_PHAM_STATUS_KHOA } from '../types';
import { DonGiaPhu, KhuyenMaiDangAp, NhomCon, PhamViClb, QuyCach } from './NhanSanPham';

/* Lưới thẻ — cùng dữ liệu với bảng nhưng đọc theo chiều dọc, hợp khi duyệt giá
   trên màn hẹp hoặc khi trình bày danh mục cho người ngoài bộ phận. */

interface Props {
  rows: DongSanPhamMan[];
  hienClb: boolean;
  activeId?: string | null;
  onOpen: (id: string) => void;
}

export function SanPhamGrid({ rows, hienClb, activeId, onOpen }: Props) {
  const t = useT();

  return (
    <div className="grid gap-2 p-3 sm:grid-cols-2 xl:grid-cols-3">
      {rows.map(({ sanPham: sp, ap }) => {
        const thue = sp.thueSuat ?? 0;
        return (
          <button
            key={sp.id}
            type="button"
            onClick={() => onOpen(sp.id)}
            className={cn(
              'flex flex-col gap-2 rounded-card border bg-surface p-3 text-left transition-colors',
              activeId === sp.id ? 'border-brand ring-1 ring-brand' : 'border-line hover:border-brand/40',
            )}
          >
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0">
                <p className="truncate text-sm font-semibold text-ink">{sp.ten}</p>
                <p className="mt-0.5 flex items-center gap-1.5 text-xs text-muted">
                  <span className="font-mono">{sp.maSanPham}</span>
                  <span aria-hidden>·</span>
                  <NhomCon sanPham={sp} />
                </p>
              </div>
              <Pill tone={sp.trangThai === 'dang-ban' ? 'ok' : 'default'}>
                {t(SAN_PHAM_STATUS_KHOA[sp.trangThai])}
              </Pill>
            </div>

            <div className="flex items-end justify-between gap-2">
              <div className="min-w-0">
                <p className="text-lg font-bold leading-6 tabular-nums text-ink">{money(giaBanCua(sp))}</p>
                <p className="truncate text-[11px] text-muted">
                  {thue > 0
                    ? t('sanPham.chuaVatLa', { soTien: money(sp.giaNiemYet) })
                    : t('sanPham.khongChiuThue')}
                </p>
              </div>
              <div className="shrink-0 text-right text-xs text-muted">
                <QuyCach sanPham={sp} className="block" />
                <DonGiaPhu sanPham={sp} className="block" />
              </div>
            </div>

            {ap.length > 0 || hienClb ? (
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted">
                {ap.length > 0 ? <KhuyenMaiDangAp sanPham={sp} ap={ap} /> : <span />}
                {hienClb ? <PhamViClb sanPham={sp} /> : null}
              </div>
            ) : null}
          </button>
        );
      })}
    </div>
  );
}
