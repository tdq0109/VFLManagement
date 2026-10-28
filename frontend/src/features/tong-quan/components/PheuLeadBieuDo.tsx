import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { phanTramCot } from '../tong-quan';
import type { PheuLead } from '../types';

/* Phễu Lead 9 giai đoạn (RPT-04): mỗi giai đoạn một thanh ngang, dài theo số
   lead so với giai đoạn đông nhất. Thuần trình bày; thứ tự giai đoạn do
   backend trả (đúng thứ tự SRS), component không tự xếp lại. */

export function PheuLeadBieuDo({ data }: { data: PheuLead }) {
  const t = useT();
  if (data.taoTrongKy === 0) {
    return <p className="py-8 text-center text-sm text-muted">{t('tongQuan.chuaCoLead')}</p>;
  }
  const dinh = data.giaiDoan.reduce((m, g) => (g.soLead > m ? g.soLead : m), 0);

  return (
    <ul className="space-y-1.5">
      {data.giaiDoan.map((g) => (
        <li key={g.giaiDoan} className="flex items-center gap-2 text-sm">
          <span className="w-32 shrink-0 truncate text-muted">{t(`lead.stage.${g.giaiDoan}`)}</span>
          <span className="relative h-4 min-w-0 flex-1 rounded-sm bg-brand-tint">
            <span
              className={cn(
                'absolute inset-y-0 left-0 rounded-sm',
                g.giaiDoan === 'won' ? 'bg-ok' : g.giaiDoan === 'lost' ? 'bg-bad' : 'bg-brand',
              )}
              style={{ width: `${phanTramCot(g.soLead, dinh)}%` }}
            />
          </span>
          <span className="w-10 shrink-0 text-right font-semibold tabular-nums text-ink">{g.soLead}</span>
        </li>
      ))}
    </ul>
  );
}
