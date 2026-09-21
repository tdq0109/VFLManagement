'use client';

import { AlertTriangle, MessageCircle, Phone, StickyNote, Users } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { kiemTraLech } from '../flow';
import { daQua } from '../thoiGian';
import type { LeadTomTat, LoaiHoatDong } from '../types';
import { LienHe, NguonBadge, SaleTen, StagePill, ViecKeTiepText } from './NhanLead';

/* Thẻ lead trên bảng Kanban. */

const ICON_HD: Record<LoaiHoatDong, typeof Phone> = {
  call: Phone,
  message: MessageCircle,
  meeting: Users,
  note: StickyNote,
};

interface Props {
  lead: LeadTomTat;
  now: Date;
  active: boolean;
  hienClb: boolean;
  hienStage: boolean;
  onOpen: () => void;
}

export function LeadCard({ lead, now, active, hienClb, hienStage, onOpen }: Props) {
  const t = useT();
  const lech = kiemTraLech(lead);
  const hd = lead.hoatDongGanNhat;
  const HdIcon = hd ? ICON_HD[hd.loai] : null;

  return (
    <button
      type="button"
      onClick={onOpen}
      className={cn(
        'w-full rounded-control border bg-surface p-2.5 text-left shadow-sm transition-colors',
        active ? 'border-brand ring-1 ring-brand' : 'border-line hover:border-brand/50',
        lead.stage === 'lost' && 'opacity-75',
      )}
    >
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <div className="truncate text-sm font-semibold text-ink">{lead.khachHang.hoTen}</div>
          <div className="truncate text-[11px] text-muted">
            {lead.khachHang.maKhach}
            {hienClb || !lead.locationId ? ` · ${lead.locationTen ?? t('lead.chuaGanClb')}` : ''}
          </div>
        </div>
        {lech.length ? (
          <span title={lech.map((k) => t(k)).join(' · ')} className="shrink-0">
            <AlertTriangle className="h-4 w-4 text-bad" aria-hidden />
            <span className="sr-only">{lech.map((k) => t(k)).join(' · ')}</span>
          </span>
        ) : null}
      </div>

      {hienStage ? <StagePill stage={lead.stage} laHoiVien={lead.laHoiVien} className="mt-1.5" /> : null}

      <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
        <LienHe khach={lead.khachHang} gon />
        <NguonBadge nguon={lead.nguon} />
      </div>

      {lead.nhuCau ? <p className="mt-1.5 line-clamp-2 text-xs text-muted">{lead.nhuCau}</p> : null}

      <div className="mt-2 border-t border-line pt-1.5">
        <ViecKeTiepText lead={lead} now={now} className="block text-xs" />
        <div className="mt-1 flex items-center justify-between gap-2 text-[11px] text-muted">
          <SaleTen lead={lead} />
          {hd && HdIcon ? (
            <span className="inline-flex items-center gap-1 whitespace-nowrap">
              <HdIcon className="h-3 w-3" aria-hidden />
              {t(daQua(hd.luc, now).khoa, daQua(hd.luc, now).thamSo)}
            </span>
          ) : null}
        </div>
      </div>
    </button>
  );
}
