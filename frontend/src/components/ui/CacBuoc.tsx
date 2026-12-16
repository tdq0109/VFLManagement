import { Check } from 'lucide-react';
import { cn } from '@/lib/utils';

/* Thanh các bước của một quy trình nhiều bước (nhập Excel: Chọn tệp nguồn → Ghép dữ liệu → Kiểm tra dữ liệu →
   Kết quả). Chỉ hiển thị; chuyển bước bằng các nút của màn. Bước đã qua có dấu ✓, bước hiện tại tô màu
   thương hiệu và mang aria-current="step". */

interface CacBuocProps {
  buoc: readonly string[];
  /** Chỉ số bước hiện tại, đếm từ 0. */
  hienTai: number;
  className?: string;
}

export function CacBuoc({ buoc, hienTai, className }: CacBuocProps) {
  return (
    <ol className={cn('flex flex-wrap items-center gap-x-2 gap-y-1 text-sm', className)}>
      {buoc.map((ten, i) => {
        const xong = i < hienTai;
        const dang = i === hienTai;
        return (
          <li key={ten} className="flex items-center gap-2" aria-current={dang ? 'step' : undefined}>
            {i > 0 ? <span className="h-px w-6 bg-line max-md:w-3" aria-hidden /> : null}
            <span
              className={cn(
                'grid h-6 w-6 shrink-0 place-items-center rounded-full text-xs font-semibold',
                dang ? 'bg-brand text-white' : xong ? 'bg-brand-soft text-brand-ink' : 'bg-pill-muted-bg text-muted',
              )}
            >
              {xong ? <Check className="h-3.5 w-3.5" aria-hidden /> : i + 1}
            </span>
            <span className={cn('whitespace-nowrap', dang ? 'font-semibold text-ink' : 'text-muted')}>{ten}</span>
          </li>
        );
      })}
    </ol>
  );
}
