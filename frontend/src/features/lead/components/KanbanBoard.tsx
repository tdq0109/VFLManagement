'use client';

import { useMemo } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { BUOC_FLOW, thuocBuoc, TONG_STAGE } from '../flow';
import type { BuocPheu, LeadTomTat } from '../types';
import { LeadCard } from './LeadCard';
import { TONG_CLASS } from './NhanLead';

/* Kiểu xem Kanban: mỗi cột là một bước của Lead Flow. Bước 6 tách hai cột
   Done / Không đăng ký; lead Done đã về MBS mang nhãn MBS ngay trên thẻ nên
   không cần cột riêng cho bước 7.

   Không kéo-thả để đổi bước: mỗi lần chuyển bước cần bằng chứng (lịch hẹn,
   lượt đến, buổi tập thử, hợp đồng) nên phải đi qua form trong chi tiết. */

const COT: readonly { buoc: BuocPheu; so: number; nhanKhoa: string }[] = [
  ...BUOC_FLOW.filter((b) => b.so <= 5).map((b) => ({ buoc: b.buoc, so: b.so, nhanKhoa: b.nhanKhoa })),
  { buoc: 'won', so: 6, nhanKhoa: 'lead.stage.won' },
  { buoc: 'lost', so: 6, nhanKhoa: 'lead.stage.lost' },
];

const TONG_COT: Record<BuocPheu, keyof typeof TONG_CLASS> = {
  new: TONG_STAGE.new,
  caring: TONG_STAGE.caring,
  booked: TONG_STAGE.booked,
  visited: TONG_STAGE.visited,
  trial: TONG_STAGE.trial_club,
  won: 'ok',
  lost: 'bad',
  mbs: 'ok',
};

interface Props {
  leads: LeadTomTat[];
  now: Date;
  activeId: string | null;
  hienClb: boolean;
  onOpen: (id: string) => void;
}

export function KanbanBoard({ leads, now, activeId, hienClb, onOpen }: Props) {
  const t = useT();

  const theoCot = useMemo(
    () => COT.map((c) => ({ ...c, leads: leads.filter((l) => thuocBuoc(l, c.buoc)) })),
    [leads],
  );

  return (
    <div className="flex gap-3 overflow-x-auto p-3">
      {theoCot.map((c) => {
        const tone = TONG_CLASS[TONG_COT[c.buoc]];
        return (
          <section
            key={c.buoc}
            aria-label={t(c.nhanKhoa)}
            className="flex w-[264px] shrink-0 flex-col rounded-card border border-line bg-bg/70"
          >
            <header className={cn('flex items-center justify-between gap-2 rounded-t-card border-t-2 px-3 py-2', tone.vien)}>
              <div className="flex min-w-0 items-center gap-1.5">
                <span className="inline-flex h-4 w-4 shrink-0 items-center justify-center rounded-full bg-ink text-[10px] font-bold text-white">
                  {c.so}
                </span>
                <h3 className="truncate text-xs font-bold uppercase tracking-wide text-ink">{t(c.nhanKhoa)}</h3>
              </div>
              <span className="rounded-full bg-surface px-2 py-0.5 text-xs font-semibold tabular-nums text-muted">
                {c.leads.length}
              </span>
            </header>
            <div className="flex max-h-[calc(100vh-360px)] min-h-[120px] flex-col gap-2 overflow-y-auto px-2 pb-2">
              {c.leads.length === 0 ? (
                <p className="rounded-control border border-dashed border-line py-6 text-center text-xs text-muted">
                  {t('lead.kanban.trong')}
                </p>
              ) : (
                c.leads.map((l) => (
                  <LeadCard
                    key={l.id}
                    lead={l}
                    now={now}
                    active={activeId === l.id}
                    hienClb={hienClb}
                    hienStage={c.buoc === 'trial' || c.buoc === 'won'}
                    onOpen={() => onOpen(l.id)}
                  />
                ))
              )}
            </div>
          </section>
        );
      })}
    </div>
  );
}
