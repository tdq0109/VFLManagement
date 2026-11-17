import type {
  HTMLAttributes,
  TdHTMLAttributes,
  ThHTMLAttributes,
} from 'react';
import { ArrowDown, ArrowUp, ChevronsUpDown } from 'lucide-react';
import { cn } from '@/lib/utils';

/* Bảng biểu mật độ cao cho người vận hành. `align="right"` tự bật `tabular-nums`
   để cột tiền thẳng hàng — quy ước trong lộ trình bàn giao.

   Tuỳ chọn (CHUAN_UI.md §5):
   - `dinhTieuDe`: bảng dài cuộn trong khung cao vừa màn, hàng tiêu đề đứng yên.
     (Tiêu đề không thể dính theo cuộn TRANG vì khung đã cuộn ngang; nên khung tự
     cuộn dọc.)
   - `dinhCotDau`: bảng rộng (≥8 cột) cuộn ngang mà cột đầu (tên) vẫn thấy.
   - `Th sapXep onSapXep`: bấm tiêu đề cột để sắp xếp, có mũi tên và aria-sort. */

type Align = 'left' | 'right' | 'center';

const ALIGN: Record<Align, string> = {
  left: '',
  right: 'text-right tabular-nums',
  center: 'text-center',
};

interface TableProps extends HTMLAttributes<HTMLTableElement> {
  /** Hàng tiêu đề đứng yên; khung bảng cao tối đa vừa màn và tự cuộn dọc. */
  dinhTieuDe?: boolean;
  /** Cột đầu đứng yên khi cuộn ngang. */
  dinhCotDau?: boolean;
}

export function Table({ className, dinhTieuDe, dinhCotDau, ...props }: TableProps) {
  return (
    <div
      className={cn(
        'w-full overflow-x-auto',
        dinhTieuDe && 'max-h-[calc(100dvh-12rem)] overflow-y-auto',
      )}
    >
      <table
        className={cn(
          'w-full border-collapse text-left text-sm text-ink',
          dinhTieuDe && '[&_thead_th]:sticky [&_thead_th]:top-0 [&_thead_th]:z-[2] [&_thead_th]:bg-surface',
          dinhCotDau &&
            '[&_tr>*:first-child]:sticky [&_tr>*:first-child]:left-0 [&_tr>*:first-child]:z-[1] [&_tr>*:first-child]:bg-surface',
          dinhTieuDe && dinhCotDau && '[&_thead_tr>*:first-child]:z-[3]',
          className,
        )}
        {...props}
      />
    </div>
  );
}

export type HuongSapXep = 'tang' | 'giam';

interface ThProps extends ThHTMLAttributes<HTMLTableCellElement> {
  align?: Align;
  /** Cột đang sắp xếp theo hướng nào; undefined / null = không sắp theo cột này. */
  sapXep?: HuongSapXep | null;
  /** Có thì tiêu đề cột bấm được để sắp xếp. Màn tự quyết vòng tăng → giảm → bỏ. */
  onSapXep?: () => void;
}

export function Th({ className, align = 'left', sapXep, onSapXep, children, ...props }: ThProps) {
  const ariaSort = onSapXep ? (sapXep === 'tang' ? 'ascending' : sapXep === 'giam' ? 'descending' : 'none') : undefined;
  const Mui = sapXep === 'tang' ? ArrowUp : sapXep === 'giam' ? ArrowDown : ChevronsUpDown;
  return (
    <th
      aria-sort={ariaSort}
      className={cn(
        'border-b border-line px-3 py-2 text-xs font-semibold uppercase tracking-wide text-muted',
        ALIGN[align],
        className,
      )}
      {...props}
    >
      {onSapXep ? (
        <button
          type="button"
          onClick={onSapXep}
          className={cn(
            'inline-flex items-center gap-1 uppercase tracking-wide hover:text-ink max-xl:min-h-8',
            align === 'right' && 'flex-row-reverse',
            sapXep && 'text-ink',
          )}
        >
          {children}
          <Mui className={cn('h-3.5 w-3.5 shrink-0', !sapXep && 'opacity-50')} aria-hidden />
        </button>
      ) : (
        children
      )}
    </th>
  );
}

export function Td({
  className,
  align = 'left',
  ...props
}: TdHTMLAttributes<HTMLTableCellElement> & { align?: Align }) {
  return (
    <td
      className={cn('border-b border-line px-3 py-2 align-middle', ALIGN[align], className)}
      {...props}
    />
  );
}
