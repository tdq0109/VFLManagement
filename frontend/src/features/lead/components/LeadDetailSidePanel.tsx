'use client';

import { useState, type ReactNode } from 'react';
import Link from 'next/link';
import {
  BadgeCheck,
  CalendarClock,
  CalendarPlus,
  CalendarX,
  CircleSlash,
  Dumbbell,
  FileSignature,
  Handshake,
  MapPin,
  RefreshCw,
  RotateCcw,
  UserPlus,
  type LucideIcon,
} from 'lucide-react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { dangMo } from '../flow';
import { useDoVeMbs, useMoCoHoiMoi } from '../hooks/useLeadMutations';
import type { DanhMucLead, LeadChiTiet } from '../types';
import {
  CapNhatHenForm,
  ChotForm,
  DenClbForm,
  DongLeadForm,
  KetQuaTapThuForm,
  LichHenForm,
  TapThuForm,
} from './chi-tiet/HanhDong';

/* Cột phải của chi tiết lead: "Bước tiếp theo" theo đúng stage hiện tại, rồi
   các bằng chứng đã có (lịch hẹn, lượt đến, buổi tập thử, hợp đồng, hội viên).

   Nút chính luôn là bước kế tiếp trên flow; nút phụ là đường rẽ hợp lệ
   (walk-in, dời hẹn, đăng ký không tập thử…). "Không đăng ký" có ở mọi bước
   đang mở. */

type Form =
  | 'lich-hen'
  | 'doi-hen'
  | 'vang-hen'
  | 'huy-hen'
  | 'den-clb'
  | 'tap-thu'
  | 'tap-thu-pt'
  | 'ket-qua-tap'
  | 'chot'
  | 'dong';

interface Props {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
  onGiaoSale: () => void;
  onMoLead: (id: string) => void;
}

export function LeadDetailSidePanel({ lead, danhMuc, onGiaoSale, onMoLead }: Props) {
  const t = useT();
  const [form, setForm] = useState<Form | null>(null);
  const xong = () => setForm(null);
  const fp = { lead, danhMuc, onXong: xong };

  const doMbs = useDoVeMbs();
  const moMoi = useMoCoHoiMoi();

  const mo = dangMo(lead.stage);
  const tapThuCho = lead.tapThu?.trangThai === 'booked';

  function renderForm(): ReactNode {
    switch (form) {
      case 'lich-hen':
        return <LichHenForm {...fp} />;
      case 'doi-hen':
      case 'vang-hen':
      case 'huy-hen':
        return lead.lichHen ? (
          <CapNhatHenForm
            {...fp}
            lichHen={lead.lichHen}
            ketQua={form === 'doi-hen' ? 'reschedule' : form === 'vang-hen' ? 'no_show' : 'cancelled'}
          />
        ) : null;
      case 'den-clb':
        return <DenClbForm {...fp} />;
      case 'tap-thu':
        return <TapThuForm {...fp} />;
      case 'tap-thu-pt':
        return <TapThuForm {...fp} coDinh="pt" />;
      case 'ket-qua-tap':
        return lead.tapThu ? <KetQuaTapThuForm {...fp} tapThu={lead.tapThu} /> : null;
      case 'chot':
        return <ChotForm {...fp} />;
      case 'dong':
        return <DongLeadForm {...fp} />;
      default:
        return null;
    }
  }

  /* Nút chính + nút phụ theo stage */
  let chinh: { nhan: string; icon: LucideIcon; form?: Form; onClick?: () => void } | null = null;
  const phu: { nhan: string; icon: LucideIcon; form: Form; nguyHiem?: boolean }[] = [];
  let goiY: string | null = null;

  switch (lead.stage) {
    case 'new':
      if (!lead.saleId) {
        chinh = { nhan: t('lead.hanhDong.giaoSale'), icon: UserPlus, onClick: onGiaoSale };
        goiY = t('lead.buocTiep.newChuaSale');
      } else {
        goiY = t('lead.buocTiep.newCoSale');
      }
      phu.push({ nhan: t('lead.hanhDong.walkIn'), icon: MapPin, form: 'den-clb' });
      break;
    case 'caring':
      chinh = { nhan: t('lead.hanhDong.datHen'), icon: CalendarPlus, form: 'lich-hen' };
      goiY = t('lead.buocTiep.caring');
      phu.push({ nhan: t('lead.hanhDong.denKhongHen'), icon: MapPin, form: 'den-clb' });
      break;
    case 'booked':
      if (lead.lichHen?.trangThai === 'scheduled') {
        chinh = { nhan: t('lead.hanhDong.daDen'), icon: MapPin, form: 'den-clb' };
        goiY = t('lead.buocTiep.booked');
        phu.push(
          { nhan: t('lead.hanhDong.doiHen'), icon: CalendarClock, form: 'doi-hen' },
          { nhan: t('lead.hanhDong.vangHen'), icon: CalendarX, form: 'vang-hen', nguyHiem: true },
          { nhan: t('lead.hanhDong.huyHen'), icon: CalendarX, form: 'huy-hen', nguyHiem: true },
        );
      } else {
        chinh = { nhan: t('lead.hanhDong.taoHenBu'), icon: CalendarPlus, form: 'lich-hen' };
        goiY = t('lead.buocTiep.bookedThieuHen');
        phu.push({ nhan: t('lead.hanhDong.daDen'), icon: MapPin, form: 'den-clb' });
      }
      break;
    case 'visited':
      chinh = { nhan: t('lead.hanhDong.datTapThu'), icon: Dumbbell, form: 'tap-thu' };
      goiY = t('lead.buocTiep.visited');
      phu.push({ nhan: t('lead.hanhDong.dangKyLuon'), icon: Handshake, form: 'chot' });
      break;
    case 'trial_club':
    case 'trial_pt':
      if (tapThuCho) {
        chinh = { nhan: t('lead.hanhDong.ketQuaTapThu'), icon: Dumbbell, form: 'ket-qua-tap' };
        goiY = t('lead.buocTiep.trialCho');
        phu.push({ nhan: t('lead.hanhDong.chot'), icon: Handshake, form: 'chot' });
      } else {
        chinh = { nhan: t('lead.hanhDong.chot'), icon: Handshake, form: 'chot' };
        goiY = t('lead.buocTiep.trialXong');
        if (lead.tapThu?.trangThai === 'no_show' || lead.tapThu?.trangThai === 'cancelled') {
          phu.push({ nhan: t('lead.hanhDong.datLaiTapThu'), icon: Dumbbell, form: 'tap-thu' });
        }
      }
      if (lead.stage === 'trial_club') {
        phu.push({ nhan: t('lead.hanhDong.themBuoiPt'), icon: Dumbbell, form: 'tap-thu-pt' });
      }
      break;
    default:
      break;
  }
  if (mo) phu.push({ nhan: t('lead.hanhDong.dong'), icon: CircleSlash, form: 'dong', nguyHiem: true });

  return (
    <div className="space-y-4">
      {/* Bước tiếp theo */}
      <section className="rounded-card border border-line bg-surface p-3 shadow-card">
        <h3 className="text-xs font-bold uppercase tracking-wide text-muted">{t('lead.buocTiep.tieuDe')}</h3>

        {lead.stage === 'won' ? (
          <KhoiMbs lead={lead} dangDo={doMbs.isPending} onDo={() => doMbs.mutate(lead.id)} />
        ) : lead.stage === 'lost' ? (
          <div className="mt-2 space-y-2">
            <p className="text-sm text-ink">
              {t('lead.buocTiep.lost')} <b>{lead.lyDoKhongDangKy ?? '—'}</b>
            </p>
            {lead.dongLuc ? <p className="text-xs text-muted">{fmtDateTime(lead.dongLuc)}</p> : null}
            <Button
              size="sm"
              variant="subtle"
              disabled={moMoi.isPending}
              onClick={() => moMoi.mutate(lead.id, { onSuccess: (moi) => onMoLead(moi.id) })}
            >
              <RotateCcw className="h-3.5 w-3.5" aria-hidden />
              {t('lead.hanhDong.coHoiMoi')}
            </Button>
          </div>
        ) : (
          <div className="mt-2 space-y-2">
            {goiY ? <p className="text-sm text-ink">{goiY}</p> : null}
            {form ? (
              renderForm()
            ) : (
              <>
                {chinh ? (
                  <Button
                    className="w-full"
                    onClick={() => (chinh?.form ? setForm(chinh.form) : chinh?.onClick?.())}
                  >
                    <chinh.icon className="h-4 w-4" aria-hidden />
                    {chinh.nhan}
                  </Button>
                ) : null}
                <div className="flex flex-wrap gap-1.5">
                  {phu.map((p) => (
                    <button
                      key={p.form}
                      type="button"
                      onClick={() => setForm(p.form)}
                      className={cn(
                        'inline-flex items-center gap-1 rounded-full border px-2.5 py-1 text-xs font-medium transition-colors',
                        p.nguyHiem
                          ? 'border-line text-muted hover:border-bad/50 hover:text-bad'
                          : 'border-line text-ink hover:border-brand hover:text-brand-ink',
                      )}
                    >
                      <p.icon className="h-3.5 w-3.5" aria-hidden />
                      {p.nhan}
                    </button>
                  ))}
                </div>
              </>
            )}
          </div>
        )}
      </section>

      {/* Phụ trách */}
      <section className="rounded-card border border-line bg-surface p-3">
        <div className="flex items-center justify-between gap-2">
          <div className="min-w-0">
            <h3 className="text-xs font-bold uppercase tracking-wide text-muted">{t('lead.truong.sale')}</h3>
            <p className={cn('truncate text-sm font-semibold', lead.saleTen ? 'text-ink' : 'text-warn')}>
              {lead.saleTen ?? t('lead.chuaGiaoSale')}
            </p>
          </div>
          {mo ? (
            <Button size="sm" variant="ghost" onClick={onGiaoSale}>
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

function KhoiMbs({ lead, dangDo, onDo }: { lead: LeadChiTiet; dangDo: boolean; onDo: () => void }) {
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
    <div className="mt-2 space-y-2 rounded-control border border-bad/30 bg-pill-bad-bg p-3 text-pill-bad-fg">
      <p className="text-sm font-semibold">{t('lead.mbs.chua')}</p>
      <p className="text-xs">{t('lead.mbs.chuaGoiY')}</p>
      <Button size="sm" onClick={onDo} disabled={dangDo}>
        <RefreshCw className={cn('h-3.5 w-3.5', dangDo && 'animate-spin')} aria-hidden />
        {t('lead.mbs.doNut')}
      </Button>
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
        {rong ? <span className="ml-auto text-[11px] text-muted">{t('lead.bangChung.chuaCo')}</span> : null}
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
