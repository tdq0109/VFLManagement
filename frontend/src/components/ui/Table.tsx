'use client';

import {
  useEffect,
  useRef,
  type HTMLAttributes,
  type TdHTMLAttributes,
  type ThHTMLAttributes,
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
   - `Th sapXep onSapXep`: bấm tiêu đề cột để sắp xếp, có mũi tên và aria-sort.
   - Điện thoại (<768px) — MẶC ĐỊNH mỗi dòng thành một thẻ (`theTrenDienThoai`, tắt bằng
     `theTrenDienThoai={false}` cho bảng dạng lưới / ma trận phải giữ cột, vd. ma trận quyền, lịch).
     Nhãn từng ô tự lấy từ chữ tiêu đề cột cùng vị trí (tính cả colSpan); `Td nhan="…"` để ghi đè.
     Cột tiêu đề thẻ = cột có `Th tieuDeThe` (thường là tên), không có thì cột đầu có chữ tiêu đề;
     cột tiêu đề rỗng đứng trước nó (ô chọn) nằm ở góc phải thẻ.
     Cột tiêu đề rỗng sau đó (nút thao tác) nằm cuối thẻ, căn phải. Ô không cần: `Td anTrenThe`.
     Ô trải hết hàng (colSpan = số cột: dòng trống, dòng tổng) giữ nguyên một khối.
     Hàng tiêu đề ẩn trên điện thoại nên không bấm sắp xếp được — màn cần thì thêm ô chọn sắp xếp
     riêng cho điện thoại. CSS ở `globals.css` (`.bang-the`). */

/** Gắn data-nhan / data-the cho từng ô theo tiêu đề cột — để CSS `.bang-the` vẽ thẻ. */
function ganNhanThe(bang: HTMLTableElement) {
  const hang = bang.tHead?.rows[bang.tHead.rows.length - 1];
  if (!hang) return;
  const tieuDe: string[] = [];
  let cotChon = -1;
  for (const o of Array.from(hang.cells)) {
    const chu = (o.textContent ?? '').trim();
    if (o.hasAttribute('data-tieu-de-the') && cotChon < 0) cotChon = tieuDe.length;
    for (let i = 0; i < o.colSpan; i++) tieuDe.push(chu);
  }
  const cotTieuDe = cotChon >= 0 ? cotChon : Math.max(0, tieuDe.findIndex((c) => c !== ''));
  for (const than of Array.from(bang.tBodies).concat(bang.tFoot ? [bang.tFoot as HTMLTableSectionElement] : [])) {
    for (const tr of Array.from(than.rows)) {
      let cot = 0;
      for (const o of Array.from(tr.cells)) {
        const nhanTay = o.hasAttribute('data-nhan') && !o.hasAttribute('data-nhan-tu-dong');
        if (o.colSpan >= tieuDe.length) o.setAttribute('data-the', 'ca-dong');
        else if (cot === cotTieuDe) o.setAttribute('data-the', 'tieu-de');
        else if (cot < cotTieuDe && !tieuDe[cot] && !nhanTay) o.setAttribute('data-the', 'chon');
        else if (!nhanTay && !tieuDe[cot]) o.setAttribute('data-the', 'thao-tac');
        else o.removeAttribute('data-the');
        if (!nhanTay) {
          const chu = tieuDe[cot];
          if (chu && o.getAttribute('data-the') === null) {
            o.setAttribute('data-nhan', chu);
            o.setAttribute('data-nhan-tu-dong', '');
          } else if (o.hasAttribute('data-nhan-tu-dong')) {
            o.removeAttribute('data-nhan');
            o.removeAttribute('data-nhan-tu-dong');
          }
        }
        cot += o.colSpan;
      }
    }
  }
}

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
  /** Điện thoại (<768px): mỗi dòng thành một thẻ. Mặc định bật; `false` cho bảng lưới / ma trận. */
  theTrenDienThoai?: boolean;
  /** Lớp thêm cho khung cuộn bọc bảng — vd. bảng lấp đầy một cửa sổ: `h-full max-h-none`. */
  khungClassName?: string;
}

export function Table({ className, dinhTieuDe, dinhCotDau, theTrenDienThoai = true, khungClassName, ...props }: TableProps) {
  const ref = useRef<HTMLTableElement>(null);
  useEffect(() => {
    const bang = ref.current;
    if (!theTrenDienThoai || !bang) return;
    ganNhanThe(bang);
    /* Dòng mới (tải trang sau, lọc) và tiêu đề đổi ngôn ngữ: gắn lại. Chỉ nghe thêm/bớt nút,
       nên việc tự gắn thuộc tính ở trên không gọi lại chính nó. */
    const nghe = new MutationObserver(() => ganNhanThe(bang));
    nghe.observe(bang, { childList: true, subtree: true, characterData: true });
    return () => nghe.disconnect();
  }, [theTrenDienThoai]);

  return (
    <div
      className={cn(
        'w-full overflow-x-auto',
        /* Điện thoại: cả trang cuộn, không lồng thêm khung cuộn dọc trong bảng. */
        dinhTieuDe && 'max-h-[calc(100dvh-12rem)] overflow-y-auto max-md:max-h-none',
        khungClassName,
      )}
    >
      <table
        ref={ref}
        className={cn(
          'w-full border-collapse text-left text-sm text-ink',
          theTrenDienThoai && 'bang-the',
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
  /** Điện thoại: cột này làm dòng tiêu đề của thẻ (thường là tên). */
  tieuDeThe?: boolean;
}

export function Th({ className, align = 'left', sapXep, onSapXep, tieuDeThe, children, ...props }: ThProps) {
  const ariaSort = onSapXep ? (sapXep === 'tang' ? 'ascending' : sapXep === 'giam' ? 'descending' : 'none') : undefined;
  const Mui = sapXep === 'tang' ? ArrowUp : sapXep === 'giam' ? ArrowDown : ChevronsUpDown;
  return (
    <th
      aria-sort={ariaSort}
      data-tieu-de-the={tieuDeThe ? '' : undefined}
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
  nhan,
  anTrenThe,
  ...props
}: TdHTMLAttributes<HTMLTableCellElement> & {
  align?: Align;
  /** Nhãn của ô khi bảng `theTrenDienThoai` hiện thành thẻ (thường trùng tiêu đề cột). */
  nhan?: string;
  /** Bảng `theTrenDienThoai`: không hiện ô này trong thẻ trên điện thoại. */
  anTrenThe?: boolean;
}) {
  return (
    <td
      data-nhan={nhan}
      data-an-the={anTrenThe ? '' : undefined}
      className={cn('border-b border-line px-3 py-2 align-middle', ALIGN[align], className)}
      {...props}
    />
  );
}
