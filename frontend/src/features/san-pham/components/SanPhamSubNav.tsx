'use client';

import { Check, CreditCard, Dumbbell, Layers, Receipt, ShoppingBasket, Tag, Ticket } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import type { ReactNode } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { LOAI_SAN_PHAM_KHOA, LOAI_SAN_PHAM_ORDER, type LoaiSanPham, type TongQuanSanPham } from '../types';

/* Thanh điều hướng của màn = đúng ba loại thẻ mà vận hành ghi trong sổ doanh
   số: MBS (thẻ hội viên), PT (gói huấn luyện viên riêng), Bán lẻ (vé ngày,
   combo, trị liệu).

   CHỌN ĐƯỢC NHIỀU NHÓM CÙNG LÚC — bấm thêm một ô là cộng dồn, bấm lại là bỏ.
   Câu hỏi thật của quản lý thường là "MBS và PT tháng này thế nào", không phải
   "chỉ MBS thôi"; ô đang chọn có dấu tích ở góc để không nhầm với ô đang trỏ.

   Số đếm lấy từ `/san-pham/tong-quan`, tức toàn danh mục chứ không phải trang
   đang xem — bấm lọc thì số không đổi. */

const ICON: Record<LoaiSanPham, LucideIcon> = {
  mbs: CreditCard,
  pt: Dumbbell,
  'ban-le': ShoppingBasket,
  'phi-dich-vu': Receipt,
  've-trai-nghiem': Ticket,
};

/* Vạch màu trên đầu mỗi ô — chỉ để mắt bắt nhóm nhanh, không mang nghĩa trạng
   thái. Token theo nghĩa, không viết mã màu ở đây. */
const VACH: Record<LoaiSanPham, string> = {
  mbs: 'bg-brand',
  pt: 'bg-alt',
  'ban-le': 'bg-warn',
  'phi-dich-vu': 'bg-muted',
  've-trai-nghiem': 'bg-ok',
};

interface Props {
  tongQuan?: TongQuanSanPham;
  loai: LoaiSanPham[];
  onChonLoai: (loai: LoaiSanPham[]) => void;
}

export function SanPhamSubNav({ tongQuan, loai, onChonLoai }: Props) {
  const t = useT();

  function bat(l: LoaiSanPham) {
    onChonLoai(loai.includes(l) ? loai.filter((x) => x !== l) : [...loai, l]);
  }

  return (
    <nav
      aria-label={t('sanPham.danhMuc.tieuDe')}
      className="rounded-card border border-line bg-surface shadow-card"
    >
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line px-4 py-2.5">
        <div className="flex items-center gap-2">
          <Layers className="h-4 w-4 text-brand" aria-hidden />
          <h2 className="text-sm font-bold text-ink">{t('sanPham.danhMuc.tieuDe')}</h2>
          <span className="text-xs text-muted">
            {tongQuan
              ? t('sanPham.danhMuc.dangBanTren', { dangBan: tongQuan.dangBan, tong: tongQuan.tong })
              : '…'}
          </span>
        </div>
        <div className="flex flex-wrap items-center gap-3 text-xs text-muted">
          <span className="inline-flex items-center gap-1 font-medium text-ink">
            <Tag className="h-3.5 w-3.5 text-brand" aria-hidden />
            {t('sanPham.danhMuc.kmDangChay')}{' '}
            <b className="tabular-nums">{tongQuan?.soKhuyenMaiDangChay ?? 0}</b>
          </span>
        </div>
      </div>

      <div className="flex items-stretch gap-1 overflow-x-auto p-2">
        <O
          active={loai.length === 0}
          onClick={() => onChonLoai([])}
          tieuDe={t('sanPham.danhMuc.tatCa')}
          so={tongQuan?.tong ?? 0}
          phu={tongQuan ? t('sanPham.danhMuc.soDangBan', { so: tongQuan.dangBan }) : undefined}
          className="min-w-[120px]"
        />
        <span className="mx-1 w-px shrink-0 self-stretch bg-line" aria-hidden />

        {LOAI_SAN_PHAM_ORDER.map((l) => {
          const o = tongQuan?.theoLoai?.[l];
          return (
            <O
              key={l}
              active={loai.includes(l)}
              onClick={() => bat(l)}
              tieuDe={t(LOAI_SAN_PHAM_KHOA[l])}
              icon={ICON[l]}
              vach={VACH[l]}
              so={o?.tong ?? 0}
              phu={o ? t('sanPham.danhMuc.soDangBan', { so: o.dangBan }) : undefined}
            />
          );
        })}
      </div>
    </nav>
  );
}

function O({
  active,
  onClick,
  tieuDe,
  so,
  phu,
  icon: Icon,
  vach,
  className,
}: {
  active: boolean;
  onClick: () => void;
  tieuDe: string;
  so: number;
  phu?: ReactNode;
  icon?: LucideIcon;
  vach?: string;
  className?: string;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={active}
      className={cn(
        'group relative flex min-w-[170px] flex-1 flex-col items-start rounded-control border px-2.5 py-2 text-left transition-colors',
        active
          ? 'border-brand bg-brand-soft ring-1 ring-brand'
          : 'border-transparent bg-bg/60 hover:border-line hover:bg-brand-tint',
        className,
      )}
    >
      {vach ? <span className={cn('absolute inset-x-2 top-0 h-0.5 rounded-full', vach)} aria-hidden /> : null}
      <span className="flex w-full items-center gap-1.5">
        {Icon ? <Icon className="h-3.5 w-3.5 shrink-0 text-muted" aria-hidden /> : null}
        <span
          title={tieuDe}
          className={cn(
            'truncate text-xs font-semibold',
            active ? 'text-brand-ink' : 'text-muted group-hover:text-ink',
          )}
        >
          {tieuDe}
        </span>
        {/* Dấu tích ở góc: ô đang CHỌN khác ô đang trỏ, và chọn được nhiều ô. */}
        {active ? (
          <span className="ml-auto inline-flex h-4 w-4 shrink-0 items-center justify-center rounded-[4px] bg-brand text-white">
            <Check className="h-3 w-3" aria-hidden />
          </span>
        ) : null}
      </span>
      <span className="mt-0.5 text-2xl font-bold leading-7 tabular-nums text-ink">{so}</span>
      {phu ? <span className="w-full truncate text-xs text-muted">{phu}</span> : null}
    </button>
  );
}
