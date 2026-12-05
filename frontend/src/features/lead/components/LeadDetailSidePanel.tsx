'use client';

import type { ReactNode } from 'react';
import Link from 'next/link';
import {
  AlertTriangle,
  BadgeCheck,
  CalendarClock,
  ClipboardCheck,
  Dumbbell,
  FileSignature,
  MapPin,
  Ticket,
  UserPlus,
  type LucideIcon,
} from 'lucide-react';
import { Button, Chip } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtDateTime, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { dangMo } from '../flow';
import { useDoVeMbs, useMoCoHoiMoi } from '../hooks/useLeadMutations';
import { CO_FORM, NEEDS_PARQ, keHoachThaoTac, type ThaoTac } from '../thaoTac';
import type { LeadChiTiet } from '../types';
import { ICON_THAO_TAC, type ThaoTacDangMo } from './chi-tiet/ThaoTacLead';
import { VeTraiNghiemLead, useVeCuaLead } from '@/features/ve-trai-nghiem';

/* Cột phải của chi tiết lead: "Bước tiếp theo" theo đúng stage hiện tại, rồi
   phụ trách và các bằng chứng đã có (lịch hẹn, lượt đến, buổi tập thử, hợp đồng).

   Nút chính luôn là bước kế tiếp trên flow; chip bên dưới là đường rẽ hợp lệ
   (walk-in, dời hẹn, đăng ký không tập thử…), "Không đăng ký" luôn ở cuối.
   Bấm nút nào thì form của bước đó mở trong hộp thoại riêng (HopThaoTac). */

interface Props {
  lead: LeadChiTiet;
  /** Mở hộp thoại của một bước. */
  onMo: (tt: ThaoTacDangMo) => void;
  /** Bỏ trống = ẩn nút giao / đổi sale (màn Việc của tôi). */
  onGiaoSale?: () => void;
  onMoLead: (id: string) => void;
  /** Bước chính là ghi cuộc gọi đầu tiên: đưa con trỏ vào ô ghi ở Dòng thời gian. */
  onGhiChamSoc: () => void;
}

export function LeadDetailSidePanel({ lead, onMo, onGiaoSale, onMoLead, onGhiChamSoc }: Props) {
  const t = useT();
  const mo = dangMo(lead.stage);
  const doMbs = useDoVeMbs();
  const moMoi = useMoCoHoiMoi();
  const { goiYKhoa, chinh, phu } = keHoachThaoTac(lead, Boolean(onGiaoSale));
  /* Giao / đổi sale nằm ở khối Phụ trách, không lặp trong chip. */
  const chip = phu.filter((p) => p.id !== 'giao-sale');

  function chay(tt: ThaoTac) {
    if (NEEDS_PARQ.has(tt.id) && !lead.parq?.valid) return onMo({ id: 'parq' });
    if (CO_FORM.has(tt.id) && tt.id !== 'ghi-cham-soc') return onMo({ id: tt.id });
    if (tt.id === 'ghi-cham-soc') return onGhiChamSoc();
    if (tt.id === 'giao-sale') return onGiaoSale?.();
    if (tt.id === 'do-mbs') return doMbs.mutate(lead.id);
    if (tt.id === 'co-hoi-moi') return moMoi.mutate(lead.id, { onSuccess: (moi) => onMoLead(moi.id) });
  }

  const dangChay = doMbs.isPending || moMoi.isPending;
  const ve = useVeCuaLead(lead.id);
  const ChinhIcon = chinh ? ICON_THAO_TAC[chinh.id] : null;

  return (
    <div className="space-y-4">
      {/* Bước tiếp theo */}
      <section className="rounded-card border border-line bg-surface p-3 shadow-card">
        <h3 className="text-xs font-bold uppercase tracking-wide text-muted">{t('lead.buocTiep.tieuDe')}</h3>
        <div className="mt-2 space-y-2">
          {lead.stage === 'won' ? (
            <KhoiMbs lead={lead} />
          ) : lead.stage === 'lost' ? (
            <div className="space-y-1">
              <p className="text-sm text-ink">
                {t('lead.buocTiep.lost')} <b>{lead.lyDoKhongDangKy ?? '—'}</b>
              </p>
              {lead.dongLuc ? <p className="text-xs text-muted">{fmtDateTime(lead.dongLuc)}</p> : null}
            </div>
          ) : goiYKhoa ? (
            <p className="text-sm text-ink">{t(goiYKhoa)}</p>
          ) : null}

          {chinh && ChinhIcon ? (
            <Button className="w-full" onClick={() => chay(chinh)} disabled={dangChay}>
              <ChinhIcon className={cn('h-4 w-4', dangChay && chinh.id === 'do-mbs' && 'animate-spin')} aria-hidden />
              {t(chinh.nhanKhoa)}
            </Button>
          ) : null}

          {chip.length ? (
            <div className="flex flex-wrap gap-1.5">
              {chip.map((p) => {
                const Icon = ICON_THAO_TAC[p.id];
                return (
                  <Chip
                    key={p.id}
                    icon={Icon}
                    onClick={() => chay(p)}
                    className={p.nguyHiem ? 'text-muted hover:border-bad/50 hover:text-bad' : undefined}
                  >
                    {t(p.nhanKhoa)}
                  </Chip>
                );
              })}
            </div>
          ) : null}
        </div>
      </section>

      <ParqCard lead={lead} onOpen={() => onMo({ id: 'parq' })} />

      {/* Phụ trách */}
      <section className="rounded-card border border-line bg-surface p-3">
        <div className="flex items-center justify-between gap-2">
          <div className="min-w-0">
            <h3 className="text-xs font-bold uppercase tracking-wide text-muted">{t('lead.truong.sale')}</h3>
            <p className={cn('truncate text-sm font-semibold', lead.saleTen ? 'text-ink' : 'text-warn')}>
              {lead.saleTen ?? t('lead.chuaGiaoSale')}
            </p>
          </div>
          {mo && onGiaoSale && chinh?.id !== 'giao-sale' ? (
            <Button size="sm" variant="ghost" onClick={onGiaoSale}>
              <UserPlus className="h-3.5 w-3.5" aria-hidden />
              {lead.saleId ? t('lead.hanhDong.doiSale') : t('lead.hanhDong.giaoSale')}
            </Button>
          ) : null}
        </div>
        {lead.henChamSocLuc && mo ? (
          <p className="mt-1 text-xs text-muted">
            {t('lead.truong.henChamSoc')}: <span className="font-medium text-ink">{fmtDateTime(lead.henChamSocLuc)}</span>
          </p>
        ) : null}
      </section>

      {/* Bằng chứng */}
      <section className="space-y-2">
        <h3 className="text-xs font-bold uppercase tracking-wide text-muted">{t('lead.bangChung.tieuDe')}</h3>
        <TheBangChung icon={CalendarClock} tieuDe={t('lead.bangChung.lichHen')} rong={!lead.lichHen}>
          {lead.lichHen ? (
            <>
              <DongTT nhan={t('lead.truong.gioHen')} gia={fmtDateTime(lead.lichHen.batDau)} />
              <DongTT nhan={t('lead.truong.tuVanVien')} gia={lead.lichHen.nhanVienTen} />
              <DongTT nhan={t('lead.truong.trangThai')} gia={t(`lead.lichHen.${lead.lichHen.trangThai}`)} />
              {lead.lichHen.ghiChu ? <p className="text-xs text-muted">{lead.lichHen.ghiChu}</p> : null}
            </>
          ) : null}
        </TheBangChung>
        <TheBangChung icon={MapPin} tieuDe={t('lead.bangChung.luotDen')} rong={!lead.luotDen}>
          {lead.luotDen ? (
            <>
              <DongTT nhan={t('lead.truong.denLuc')} gia={fmtDateTime(lead.luotDen.denLuc)} />
              {lead.luotDen.saleTen ? <DongTT nhan={t('lead.truong.saleTiep')} gia={lead.luotDen.saleTen} /> : null}
              {lead.luotDen.ptTen ? <DongTT nhan={t('lead.truong.ptTiep')} gia={lead.luotDen.ptTen} /> : null}
              {lead.luotDen.ketQua ? <p className="text-xs text-muted">{lead.luotDen.ketQua}</p> : null}
            </>
          ) : null}
        </TheBangChung>
        <TheBangChung icon={Dumbbell} tieuDe={t('lead.bangChung.tapThu')} rong={!lead.tapThu}>
          {lead.tapThu ? (
            <>
              <DongTT nhan={t('lead.truong.loaiTapThu')} gia={`${t(`lead.stage.trial_${lead.tapThu.loai}`)} · ${lead.tapThu.maTapThu}`} />
              <DongTT nhan={t('lead.truong.gioTap')} gia={fmtDateTime(lead.tapThu.batDau)} />
              {lead.tapThu.hlvTen ? <DongTT nhan={t('lead.truong.hlv')} gia={lead.tapThu.hlvTen} /> : null}
              <DongTT
                nhan={t('lead.truong.trangThai')}
                gia={`${t(`lead.tapThu.${lead.tapThu.trangThai}`)}${lead.tapThu.ketQua ? ` · ${t(`lead.ketQuaTapThu.${lead.tapThu.ketQua}`)}` : ''}`}
              />
            </>
          ) : null}
        </TheBangChung>
        <TheBangChung icon={Ticket} tieuDe={t('lead.bangChung.veTraiNghiem')} rong={!ve.data?.length}>
          <VeTraiNghiemLead lead={lead} />
        </TheBangChung>
        <TheBangChung icon={FileSignature} tieuDe={t('lead.bangChung.hopDong')} rong={!lead.hopDong}>
          {lead.hopDong ? (
            <>
              <DongTT nhan={lead.hopDong.maHopDong} gia={lead.hopDong.tenGoi} />
              <DongTT nhan={t('lead.truong.tongTien')} gia={money(lead.hopDong.tongTien)} />
              <DongTT nhan={t('lead.truong.phieuThu')} gia={`${lead.hopDong.maPhieuThu ?? '—'} · ${money(lead.hopDong.daThu)}`} />
            </>
          ) : null}
        </TheBangChung>
      </section>
    </div>
  );
}

/** PAR-Q status of the customer: missing, expired, or signed (with a health flag). */
function ParqCard({ lead, onOpen }: { lead: LeadChiTiet; onOpen: () => void }) {
  const t = useT();
  const parq = lead.parq;
  const valid = Boolean(parq?.valid);
  const open = dangMo(lead.stage);
  return (
    <section className="rounded-card border border-line bg-surface p-3">
      <div className="flex items-center justify-between gap-2">
        <h3 className="text-xs font-bold uppercase tracking-wide text-muted">{t('lead.parq.card')}</h3>
        <Button size="sm" variant={!valid && open ? 'primary' : 'ghost'} onClick={onOpen}>
          <ClipboardCheck className="h-3.5 w-3.5" aria-hidden />
          {valid ? t('lead.parq.view') : t('lead.parq.fill')}
        </Button>
      </div>
      {valid && parq ? (
        <p className="mt-1 text-xs text-muted">{t('lead.parq.validUntil', { date: fmtDate(parq.expiresAt) })}</p>
      ) : (
        <p className="mt-1 text-xs font-semibold text-warn">{t(parq ? 'lead.parq.expired' : 'lead.parq.missing')}</p>
      )}
      {parq?.hasRisk ? (
        <p className="mt-1 flex items-center gap-1 text-xs font-semibold text-bad">
          <AlertTriangle className="h-3.5 w-3.5 shrink-0" aria-hidden />
          {t('lead.parq.riskFlag')}
        </p>
      ) : null}
    </section>
  );
}

function KhoiMbs({ lead }: { lead: LeadChiTiet }) {
  const t = useT();
  if (lead.laHoiVien) {
    return (
      <div className="mt-2 flex items-start gap-2 rounded-control bg-pill-ok-bg p-3 text-pill-ok-fg">
        <BadgeCheck className="mt-0.5 h-5 w-5 shrink-0" aria-hidden />
        <div className="space-y-1 text-sm">
          <p className="font-semibold">{t('lead.mbs.da', { ma: lead.maHoiVien ?? '' })}</p>
          {lead.wonLuc ? <p className="text-xs">{t('lead.mbs.chotLuc', { luc: fmtDateTime(lead.wonLuc) })}</p> : null}
          <Link href="/hoi-vien" className="inline-block text-xs font-semibold underline">
            {t('lead.mbs.xemHoiVien')}
          </Link>
        </div>
      </div>
    );
  }
  return (
    <div className="mt-2 flex items-start gap-2 rounded-control border border-bad/30 bg-pill-bad-bg p-3 text-pill-bad-fg">
      <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
      <div className="space-y-1">
        <p className="text-sm font-semibold">{t('lead.mbs.chua')}</p>
        <p className="text-xs">{t('lead.mbs.chuaGoiY')}</p>
      </div>
    </div>
  );
}

function TheBangChung({
  icon: Icon,
  tieuDe,
  rong,
  children,
}: {
  icon: LucideIcon;
  tieuDe: string;
  rong: boolean;
  children: ReactNode;
}) {
  const t = useT();
  return (
    <div className={cn('rounded-control border px-3 py-2', rong ? 'border-dashed border-line' : 'border-line bg-surface')}>
      <div className="flex items-center gap-1.5">
        <Icon className={cn('h-3.5 w-3.5', rong ? 'text-muted' : 'text-brand')} aria-hidden />
        <span className={cn('text-xs font-semibold', rong ? 'text-muted' : 'text-ink')}>{tieuDe}</span>
        {rong ? <span className="ml-auto text-xs text-muted">{t('lead.bangChung.chuaCo')}</span> : null}
      </div>
      {rong ? null : <div className="mt-1 space-y-0.5">{children}</div>}
    </div>
  );
}

function DongTT({ nhan, gia }: { nhan: string; gia: string }) {
  return (
    <div className="flex items-baseline justify-between gap-2 text-xs">
      <span className="text-muted">{nhan}</span>
      <span className="text-right font-medium text-ink">{gia}</span>
    </div>
  );
}
