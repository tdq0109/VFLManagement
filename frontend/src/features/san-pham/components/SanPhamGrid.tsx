'use client';

import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { BIEN_MONG, bienGia, giaBanCua, type DongSanPhamMan } from '../gia';
import { SAN_PHAM_STATUS_KHOA } from '../types';
import { CanhBaoPills, DonGiaPhu, NhomCon, PhamViClb, QuyCach } from './NhanSanPham';

/* Lưới thẻ — cùng dữ liệu với bảng nhưng đọc theo chiều dọc, hợp khi duyệt giá
   trên màn hẹp hoặc khi trình bày danh mục cho người ngoài bộ phận.

   Thanh giá dưới mỗi thẻ vẽ đúng tỉ lệ giá sàn trên giá niêm yết: phần tô là
   khoảng còn được phép giảm, hết phần tô là chạm sàn. Nhìn một cái thấy ngay
   món nào gần như không còn chỗ giảm. */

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
      {rows.map(({ sanPham: sp, ap, giaTotNhat, canhBao }) => {
        const reNhat = ap.find((x) => !x.duoiGiaSan);
        /* Chỉ để tô thanh dư địa. Không hiện thành số: giá sàn LÀ mức bán thấp
           nhất, phần trăm của nó đã nằm ở cột Ưu đãi tối đa. */
        const duDia = bienGia(sp);
        const tiLeSan = sp.giaNiemYet > 0 ? Math.min(100, (sp.giaSan / sp.giaNiemYet) * 100) : 0;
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
                {reNhat ? (
                  <p className="text-xs font-semibold tabular-nums text-ok">
                    {t('sanPham.conLai', {
                      soTien: money(Math.round(giaTotNhat * (1 + thue))),
                    })}{' '}
                    <span className="font-mono font-normal text-muted">{reNhat.khuyenMai.ma}</span>
                  </p>
                ) : null}
              </div>
              <div className="shrink-0 text-right text-xs text-muted">
                <QuyCach sanPham={sp} className="block" />
                <DonGiaPhu sanPham={sp} className="block" />
              </div>
            </div>

            <div className="h-1.5 w-full overflow-hidden rounded-full bg-bg" aria-hidden>
              <div
                className={cn(
                  'h-full rounded-full',
                  duDia !== null && duDia < BIEN_MONG ? 'bg-warn' : 'bg-brand',
                )}
                style={{ width: `${tiLeSan}%` }}
              />
            </div>

            {hienClb ? (
              <div className="flex flex-wrap items-center justify-end gap-2 text-xs text-muted">
                <PhamViClb sanPham={sp} />
              </div>
            ) : null}

            <CanhBaoPills canhBao={canhBao} bo={['ngung-ban']} />
          </button>
        );
      })}
    </div>
  );
}
