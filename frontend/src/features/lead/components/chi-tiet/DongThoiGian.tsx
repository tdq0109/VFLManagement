'use client';

import { useMemo, useState } from 'react';
import {
  ArrowRight,
  BadgeCheck,
  CalendarClock,
  Dumbbell,
  FileSignature,
  ListChecks,
  MapPin,
  Pencil,
  Phone,
  UserCheck,
  type LucideIcon,
} from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import { dangMo } from '../../flow';
import { daQua } from '../../thoiGian';
import type { LeadChiTiet, LoaiSuKien, SuKienLead } from '../../types';
import { StagePill } from '../NhanLead';
import { GhiChamSocForm, ICON_HD } from './GhiChamSocForm';

/* Dòng thời gian của lead + ô ghi hoạt động chăm sóc (lead_activities).
   Đây là nơi sale làm việc nhiều nhất ở bước 2, nên ô ghi nằm trên cùng. */

const ICON: Record<LoaiSuKien, LucideIcon> = {
  stage: ArrowRight,
  'hoat-dong': Phone,
  'phu-trach': UserCheck,
  'lich-hen': CalendarClock,
  'den-clb': MapPin,
  'tap-thu': Dumbbell,
  'hop-dong': FileSignature,
  'hoi-vien': BadgeCheck,
  'ho-so': Pencil,
  viec: ListChecks,
};

function dichThamSo(p?: Record<string, string | number>): Record<string, string | number> | undefined {
  if (!p) return p;
  const out: Record<string, string | number> = { ...p };
  if (typeof out.luc === 'string') out.luc = fmtDateTime(out.luc);
  return out;
}

export function DongThoiGian({ lead, now }: { lead: LeadChiTiet; now: Date }) {
  const t = useT();
  const [chiChamSoc, setChiChamSoc] = useState(false);

  const ds = useMemo(() => {
    const sorted = [...lead.suKien].sort((a, b) => Date.parse(b.luc) - Date.parse(a.luc));
    return chiChamSoc ? sorted.filter((e) => e.loai === 'hoat-dong') : sorted;
  }, [lead.suKien, chiChamSoc]);

  return (
    <div className="space-y-4">
      <GhiChamSocForm lead={lead} gon />

      <div className="flex items-center justify-between">
        <h3 className="text-sm font-semibold text-ink">{t('lead.tl.tieuDe')}</h3>
        <label className="flex items-center gap-1.5 text-xs text-muted">
          <input type="checkbox" className="h-3.5 w-3.5 accent-brand" checked={chiChamSoc} onChange={(e) => setChiChamSoc(e.target.checked)} />
          {t('lead.tl.chiChamSoc')}
        </label>
      </div>

      {ds.length === 0 ? (
        <div className="py-6 text-center text-sm text-muted">
          <p>{t('lead.tl.trong')}</p>
          {dangMo(lead.stage) ? <p className="mt-1 text-xs">{t('lead.tl.trongGoiY')}</p> : null}
        </div>
      ) : (
        <ol className="relative space-y-3 border-l border-line pl-5">
          {ds.map((e) => (
            <DongSuKien key={e.id} e={e} now={now} />
          ))}
        </ol>
      )}
    </div>
  );
}

function DongSuKien({ e, now }: { e: SuKienLead; now: Date }) {
  const t = useT();
  const Icon = e.loai === 'hoat-dong' && e.loaiHoatDong ? ICON_HD[e.loaiHoatDong] : ICON[e.loai];
  const qua = daQua(e.luc, now);
  const laStage = e.loai === 'stage';

  return (
    <li className="relative">
      <span
        className={cn(
          'absolute -left-[31px] top-0 inline-flex h-5 w-5 items-center justify-center rounded-full border bg-surface',
          laStage ? 'border-brand text-brand' : e.loai === 'hoi-vien' ? 'border-ok text-ok' : 'border-line text-muted',
        )}
      >
        <Icon className="h-3 w-3" aria-hidden />
      </span>
      <div className="flex flex-wrap items-center gap-1.5 text-sm text-ink">
        {laStage && e.denStage ? (
          e.tuStage ? (
            <>
              <StagePill stage={e.tuStage} />
              <ArrowRight className="h-3 w-3 text-muted" aria-hidden />
              <StagePill stage={e.denStage} />
            </>
          ) : (
            <>
              <span className="font-medium">{t('lead.tl.taoLead')}</span>
              <StagePill stage={e.denStage} />
            </>
          )
        ) : null}
        {e.loai === 'hoat-dong' && e.loaiHoatDong ? (
          <span className="font-medium">
            {t(`lead.hd.${e.loaiHoatDong}`)}
            {e.ketQua ? <span className="font-normal text-muted"> · {t(`lead.kq.${e.ketQua}`)}</span> : null}
          </span>
        ) : null}
        {e.moTaKhoa ? <span className={laStage ? 'text-muted' : 'font-medium'}>{t(e.moTaKhoa, dichThamSo(e.moTaThamSo))}</span> : null}
      </div>
      {e.noiDung ? (
        <p className="mt-1 whitespace-pre-line rounded-control bg-bg px-2.5 py-1.5 text-sm text-ink">{e.noiDung}</p>
      ) : null}
      <p className="mt-0.5 text-[11px] text-muted" title={fmtDateTime(e.luc)}>
        {e.nguoiThucHien ? `${e.nguoiThucHien} · ` : ''}
        {t(qua.khoa, qua.thamSo)}
      </p>
    </li>
  );
}
