'use client';

import type { ReactNode } from 'react';
import { ChevronRight, Database, Layers, MessagesSquare } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { BUOC_FLOW, TONG_STAGE } from '../flow';
import { phanTram, tiLe } from '../hieuSuat';
import type { BuocPheu, ChiSoHieuSuat, LeadStage, PheuLead } from '../types';
import { TONG_CLASS } from './NhanLead';

/* Thanh điều hướng của màn = chính sơ đồ Lead Flow.

   Mỗi ô là một bước (1–7) kèm số lead đang đứng ở bước đó; bấm để lọc danh
   sách. Bước 5 tách Club / PT, bước 6 tách Done / Không đăng ký, bước 7 đếm
   lead đã đổ về MBS và cảnh báo lead chốt rồi mà chưa về.

   Quản lý trở lên: `chuyenDoi` thay dòng mã stage ở bước 1–4 bằng số đã qua
   bước trong kỳ và tỉ lệ so với bước trước; `children` (HieuSuatBanHang) nằm
   ngay dưới hàng bước, cùng một khung. */

interface Props {
  pheu?: PheuLead;
  buoc?: BuocPheu;
  onChonBuoc: (buoc: BuocPheu | undefined) => void;
  /** Số chuyển đổi của đội trong kỳ — chỉ truyền cho Quản lý trở lên. */
  chuyenDoi?: ChiSoHieuSuat;
  children?: ReactNode;
}

function tongMo(p: PheuLead): number {
  const s = p.theoStage;
  return s.new + s.caring + s.booked + s.visited + s.trial_club + s.trial_pt;
}

export function LeadSubNav({ pheu, buoc, onChonBuoc, chuyenDoi, children }: Props) {
  const t = useT();
  const so = (stage: LeadStage) => pheu?.theoStage[stage] ?? 0;
  const tongAll = pheu ? Object.values(pheu.theoStage).reduce((a, b) => a + b, 0) : 0;
  const chuaVeMbs = so('won') - (pheu?.daVeMbs ?? 0);

  const c = chuyenDoi;
  const quaBuoc = (so: number, truoc: number) => t('lead.pheu.quaBuoc', { so, pct: phanTram(tiLe(so, truoc)) });
  const phuChuyenDoi: Partial<Record<BuocPheu, string>> = c
    ? {
        new: t('lead.pheu.nhan', { so: c.leadNhan }),
        caring: quaBuoc(c.daLienHe, c.leadNhan),
        booked: quaBuoc(c.daBookHen, c.daLienHe),
        visited: quaBuoc(c.daLenClb, c.daBookHen),
      }
    : {};

  const nguonPage = pheu?.theoNguon.find((n) => n.ma === 'PAGE')?.soLuong ?? 0;
  const nguonData = pheu?.theoNguon.find((n) => n.ma === 'DATA_REPORT')?.soLuong ?? 0;
  const nguonKhac = (pheu?.theoNguon ?? [])
    .filter((n) => n.ma !== 'PAGE' && n.ma !== 'DATA_REPORT')
    .reduce((a, n) => a + n.soLuong, 0);

  return (
    <nav aria-label={t('lead.pheu.tieuDe')} className="rounded-card border border-line bg-surface shadow-card">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line px-4 py-2.5">
        <div className="flex items-center gap-2">
          <Layers className="h-4 w-4 text-brand" aria-hidden />
          <h2 className="text-sm font-bold text-ink">{t('lead.pheu.tieuDe')}</h2>
          <span className="text-xs text-muted">
            {t('lead.pheu.dangMo', { so: pheu ? tongMo(pheu) : '…' })}
          </span>
        </div>
        <div className="flex flex-wrap items-center gap-3 text-xs text-muted">
          <span>{t('lead.pheu.nguonVao')}</span>
          <span className="inline-flex items-center gap-1 font-medium text-ink">
            <MessagesSquare className="h-3.5 w-3.5 text-brand" aria-hidden />
            {t('lead.nguon.page')} <b className="tabular-nums">{nguonPage}</b>
          </span>
          <span className="inline-flex items-center gap-1 font-medium text-ink">
            <Database className="h-3.5 w-3.5 text-brand" aria-hidden />
            {t('lead.nguon.data')} <b className="tabular-nums">{nguonData}</b>
          </span>
          {nguonKhac > 0 ? (
            <span className="font-medium text-ink">
              {t('lead.nguon.khac')} <b className="tabular-nums">{nguonKhac}</b>
            </span>
          ) : null}
        </div>
      </div>

      <div className="flex items-stretch gap-1 overflow-x-auto p-2">
        <O
          active={buoc === undefined}
          onClick={() => onChonBuoc(undefined)}
          tieuDe={t('lead.pheu.tatCa')}
          so={tongAll}
          className="min-w-[88px]"
        />

        {BUOC_FLOW.map((b) => {
          const mui =
            b.so > 1 ? (
              <ChevronRight key={`m-${b.so}`} className="h-4 w-4 shrink-0 self-center text-muted/50" aria-hidden />
            ) : (
              <span key="m-0" className="mx-1 w-px shrink-0 self-stretch bg-line" aria-hidden />
            );

          if (b.buoc === 'trial') {
            return [
              mui,
              <O
                key={b.so}
                soBuoc={b.so}
                tone={TONG_STAGE.trial_club}
                active={buoc === 'trial'}
                onClick={() => onChonBuoc('trial')}
                tieuDe={t('lead.pheu.trial')}
                so={so('trial_club') + so('trial_pt')}
                phu={
                  <span className="tabular-nums">
                    {t('lead.pheu.club')} {so('trial_club')} · {t('lead.pheu.pt')} {so('trial_pt')}
                  </span>
                }
              />,
            ];
          }

          if (b.so === 6) {
            return [
              mui,
              <div key={b.so} className="flex min-w-[176px] flex-1 flex-col rounded-control border border-line bg-bg/60 p-1">
                <div className="flex items-center gap-1.5 px-1.5 pb-1 pt-0.5">
                  <SoBuoc so={b.so} />
                  <span className="truncate text-[11px] font-semibold text-muted">{t(b.nhanKhoa)}</span>
                </div>
                <div className="grid flex-1 grid-cols-2 gap-1">
                  <O
                    nho
                    tone="ok"
                    active={buoc === 'won'}
                    onClick={() => onChonBuoc('won')}
                    tieuDe={t('lead.pheu.won')}
                    so={so('won')}
                  />
                  <O
                    nho
                    tone="bad"
                    active={buoc === 'lost'}
                    onClick={() => onChonBuoc('lost')}
                    tieuDe={t('lead.pheu.lost')}
                    so={so('lost')}
                  />
                </div>
              </div>,
            ];
          }

          if (b.buoc === 'mbs') {
            return [
              mui,
              <O
                key={b.so}
                soBuoc={b.so}
                tone="ok"
                active={buoc === 'mbs'}
                onClick={() => onChonBuoc('mbs')}
                tieuDe={t(b.nhanKhoa)}
                so={pheu?.daVeMbs ?? 0}
                phu={
                  chuaVeMbs > 0 ? (
                    <span className="font-semibold text-bad">{t('lead.pheu.chuaVeMbs', { so: chuaVeMbs })}</span>
                  ) : (
                    <span>{t('lead.pheu.duMbs')}</span>
                  )
                }
              />,
            ];
          }

          const stage = b.stages[0] as LeadStage;
          return [
            mui,
            <O
              key={b.so}
              soBuoc={b.so}
              tone={TONG_STAGE[stage]}
              active={buoc === b.buoc}
              onClick={() => onChonBuoc(b.buoc)}
              tieuDe={t(b.nhanKhoa)}
              so={so(stage)}
              phu={
                phuChuyenDoi[b.buoc] ? (
                  <span className="tabular-nums">{phuChuyenDoi[b.buoc]}</span>
                ) : (
                  <span className="font-mono">{stage}</span>
                )
              }
            />,
          ];
        })}
      </div>

      {children}
    </nav>
  );
}

function SoBuoc({ so }: { so: number }) {
  return (
    <span className="inline-flex h-4 w-4 shrink-0 items-center justify-center rounded-full bg-ink text-[10px] font-bold text-white">
      {so}
    </span>
  );
}

function O({
  active,
  onClick,
  tieuDe,
  so,
  phu,
  soBuoc,
  tone,
  nho = false,
  className,
}: {
  active: boolean;
  onClick: () => void;
  tieuDe: string;
  so: number;
  phu?: ReactNode;
  soBuoc?: number;
  tone?: keyof typeof TONG_CLASS;
  nho?: boolean;
  className?: string;
}) {
  const vien = tone ? TONG_CLASS[tone] : undefined;
  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={active}
      className={cn(
        'group relative flex flex-1 flex-col items-start rounded-control border text-left transition-colors',
        nho ? 'min-w-0 px-2 py-1' : 'min-w-[118px] px-2.5 py-2',
        active
          ? 'border-brand bg-brand-soft ring-1 ring-brand'
          : 'border-transparent bg-bg/60 hover:border-line hover:bg-brand-tint',
        className,
      )}
    >
      {vien ? <span className={cn('absolute inset-x-2 top-0 h-0.5 rounded-full', vien.dot)} aria-hidden /> : null}
      <span className="flex w-full items-center gap-1.5">
        {soBuoc ? <SoBuoc so={soBuoc} /> : null}
        <span title={tieuDe} className={cn('truncate font-semibold', nho ? 'text-[11px]' : 'text-xs', active ? 'text-brand-ink' : 'text-muted group-hover:text-ink')}>
          {tieuDe}
        </span>
      </span>
      <span className={cn('font-bold tabular-nums text-ink', nho ? 'text-lg leading-6' : 'mt-0.5 text-2xl leading-7')}>{so}</span>
      {phu ? <span className="truncate text-[11px] text-muted">{phu}</span> : null}
    </button>
  );
}
