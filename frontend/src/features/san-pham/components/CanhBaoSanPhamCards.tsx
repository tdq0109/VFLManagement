'use client';

import { AlertTriangle, Lock, MoveDown, PauseCircle, X } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { CANH_BAO_ORDER, type CanhBaoSanPham, type TongQuanSanPham } from '../types';

/* "Cần xử lý" của danh mục — bốn thẻ lọc nhanh kèm số đếm, đọc từ trái sang là
   đúng thứ tự việc phải làm:

   1. Chưa đặt giá sàn — sản phẩm đang bán mà không có mức chặn dưới; nhân viên
      giảm bao nhiêu cũng được. Chỉ Giám đốc trở lên đặt được, nên thẻ này là
      lời nhắc gửi lên.
   2. Khuyến mãi phá sàn — chương trình đang chạy kéo giá xuống dưới sàn.
   3. Biên mỏng — khoảng giữa giá niêm yết và giá sàn dưới 15%.
   4. Ngừng bán — vẫn nằm trong danh mục, không xoá, để hợp đồng cũ còn tra được.

   Cả bốn đều đọc được từ chính danh mục và bảng giá. Thẻ "chưa bán được" từng
   nằm ở đây rồi bỏ: nó cần doanh số, mà doanh số thuộc màn Báo cáo & thống kê. */

const CAU_HINH: Record<CanhBaoSanPham, { icon: LucideIcon; tone: string; so: string }> = {
  'chua-gia-san': { icon: Lock, tone: 'text-bad bg-pill-bad-bg', so: 'text-bad' },
  'km-pha-san': { icon: AlertTriangle, tone: 'text-bad bg-pill-bad-bg', so: 'text-bad' },
  'bien-mong': { icon: MoveDown, tone: 'text-warn bg-pill-warn-bg', so: 'text-warn' },
  'ngung-ban': { icon: PauseCircle, tone: 'text-muted bg-pill-muted-bg', so: 'text-muted' },
};

interface Props {
  tongQuan?: TongQuanSanPham;
  active?: CanhBaoSanPham;
  onChon: (canhBao: CanhBaoSanPham | undefined) => void;
}

export function CanhBaoSanPhamCards({ tongQuan, active, onChon }: Props) {
  const t = useT();

  return (
    <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
      {CANH_BAO_ORDER.map((k) => {
        const c = CAU_HINH[k];
        const Icon = c.icon;
        const so = tongQuan?.canhBao?.[k] ?? 0;
        const dangChon = active === k;
        return (
          <button
            key={k}
            type="button"
            aria-pressed={dangChon}
            onClick={() => onChon(dangChon ? undefined : k)}
            className={cn(
              'flex items-center gap-2.5 rounded-card border bg-surface px-3 py-2 text-left transition-colors',
              dangChon ? 'border-brand ring-1 ring-brand' : 'border-line hover:border-brand/40',
              so === 0 && !dangChon && 'opacity-60',
            )}
          >
            <span className={cn('inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-control', c.tone)}>
              <Icon className="h-4 w-4" aria-hidden />
            </span>
            <span className="min-w-0 flex-1">
              <span className="block truncate text-xs font-semibold text-ink">
                {t(`sanPham.canhBao.${k}`)}
              </span>
              <span className="block truncate text-[11px] text-muted">
                {t(`sanPham.canhBao.${k}.goiY`)}
              </span>
            </span>
            <span className={cn('text-xl font-bold tabular-nums', so > 0 ? c.so : 'text-muted')}>{so}</span>
            {dangChon ? <X className="h-3.5 w-3.5 shrink-0 text-muted" aria-label={t('sanPham.boLoc.bo')} /> : null}
          </button>
        );
      })}
    </div>
  );
}
