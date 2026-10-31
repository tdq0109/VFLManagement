'use client';

import { useMemo, useState, type FormEvent } from 'react';
import { CheckCircle2, CircleAlert } from 'lucide-react';
import { Button, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { BUOC, NGUONG_DAT, O_HO_SO, khoaNhan, sangChuoi, tinhDayDu, type Cong, type OHoSo } from '../../hoSoMoRong';
import { useCapNhatHoSoMoRong } from '../../hooks/useLeadMutations';
import type { GiaTriHoSo, HoSoMoRong, HoSoMoRongInput, LeadChiTiet } from '../../types';

/* Hồ sơ mở rộng theo bước (Progressive Profile, theo CRM v14).

   Trên cùng là hai cổng: BÁO GIÁ (≥ 85% bước 1 + 2) và DÙNG THỬ (≥ 85% bước
   1 + 2 + 3, đủ ba ô đồng ý). Ô còn thiếu hiện thành chip — bấm để tới ô; ô cơ
   bản (tên, email, CLB, ngân sách…) nằm ở tab Hồ sơ khách nên chip mở tab đó.

   Mỗi ô (trừ ba ô đồng ý) đánh dấu được "Không áp dụng" kèm lý do — tính như đã
   điền. Lưu một lần cho cả form, chỉ gửi ô đổi. Hồ sơ là của KHÁCH: cơ hội sau
   của cùng khách thấy lại. */

const LA_DONG_Y = (o: OHoSo) => o.kieu === 'consent';

function giaTriBanDau(hs: HoSoMoRong): Record<string, string> {
  const out: Record<string, string> = {};
  for (const o of O_HO_SO) if (!LA_DONG_Y(o)) out[o.khoa] = sangChuoi(hs.giaTri[o.khoa]);
  return out;
}

function dongYBanDau(hs: HoSoMoRong): Record<string, boolean> {
  const out: Record<string, boolean> = {};
  for (const o of O_HO_SO) if (LA_DONG_Y(o)) out[o.khoa] = Boolean(hs.giaTri[o.khoa]);
  return out;
}

interface Props {
  lead: LeadChiTiet;
  /** Mở tab Hồ sơ khách — nơi sửa các ô cơ bản. */
  onMoHoSoKhach: () => void;
}

export function HoSoMoRongForm({ lead, onMoHoSoKhach }: Props) {
  const t = useT();
  const luu = useCapNhatHoSoMoRong();
  const hs = useMemo<HoSoMoRong>(() => lead.hoSoMoRong ?? { giaTri: {}, khongApDung: {} }, [lead.hoSoMoRong]);

  const [gt, setGt] = useState<Record<string, string>>(() => giaTriBanDau(hs));
  const [dy, setDy] = useState<Record<string, boolean>>(() => dongYBanDau(hs));
  const [na, setNa] = useState<Record<string, string>>(() => ({ ...hs.khongApDung }));
  /** Ô đang nhập lý do "Không áp dụng". */
  const [naDangNhap, setNaDangNhap] = useState<{ khoa: string; lyDo: string } | null>(null);

  const loiMay = luu.error instanceof ApiError ? luu.error : null;

  const thayDoi: HoSoMoRongInput = useMemo(() => {
    const giaTri: Record<string, GiaTriHoSo | boolean | null> = {};
    for (const o of O_HO_SO) {
      if (LA_DONG_Y(o)) {
        const moi = dy[o.khoa] ?? false;
        if (moi !== Boolean(hs.giaTri[o.khoa])) giaTri[o.khoa] = moi;
        continue;
      }
      const cu = sangChuoi(hs.giaTri[o.khoa]).trim();
      const moi = (gt[o.khoa] ?? '').trim();
      if (cu !== moi) giaTri[o.khoa] = moi === '' ? null : moi;
    }
    const khongApDung: Record<string, string> = {};
    for (const k of new Set([...Object.keys(na), ...Object.keys(hs.khongApDung)])) {
      if ((na[k] ?? '') !== (hs.khongApDung[k] ?? '')) khongApDung[k] = na[k] ?? '';
    }
    return { giaTri, khongApDung };
  }, [gt, dy, na, hs]);

  const soDoi = Object.keys(thayDoi.giaTri ?? {}).length + Object.keys(thayDoi.khongApDung ?? {}).length;

  /* % tính trên bản đang sửa để người dùng thấy ngay cổng mở ra khi điền. */
  const nhap: HoSoMoRong = useMemo(() => {
    const giaTri: Record<string, GiaTriHoSo> = {};
    for (const [k, v] of Object.entries(gt)) if (v.trim()) giaTri[k] = v.trim();
    for (const [k, v] of Object.entries(dy)) if (v) giaTri[k] = 'x';
    return { giaTri, khongApDung: na };
  }, [gt, dy, na]);
  const dayDu = tinhDayDu({ ...lead, hoSoMoRong: nhap });

  function danhDauNa(khoa: string, lyDo: string) {
    setNa((cu) => ({ ...cu, [khoa]: lyDo }));
    setGt((cu) => ({ ...cu, [khoa]: '' }));
    setNaDangNhap(null);
  }

  function boNa(khoa: string) {
    setNa((cu) => {
      const moi = { ...cu };
      delete moi[khoa];
      return moi;
    });
  }

  function toiO(khoa: string, coBan: boolean) {
    if (coBan) {
      onMoHoSoKhach();
      return;
    }
    const el = document.getElementById(`hsmr-${khoa}`);
    el?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    el?.focus();
  }

  function gui(e: FormEvent) {
    e.preventDefault();
    if (!soDoi) return;
    luu.mutate({ id: lead.id, input: thayDoi });
  }

  return (
    <form onSubmit={gui} className="space-y-4" noValidate>
      <div className="space-y-2 rounded-card border border-line bg-bg/50 p-3">
        <ThanhCong nhan={t('lead.hsmr.congBaoGia', { nguong: NGUONG_DAT })} cong={dayDu.baoGia} />
        <ThanhCong nhan={t('lead.hsmr.congDungThu', { nguong: NGUONG_DAT })} cong={dayDu.dungThu} />
        {!dayDu.baoGia.dat && dayDu.baoGia.thieu.length ? (
          <div>
            <p className="mb-1 text-xs text-muted">{t('lead.hsmr.conThieuBaoGia')}</p>
            <div className="flex flex-wrap gap-1">
              {dayDu.baoGia.thieu.map((m) => (
                <button
                  key={m.khoa}
                  type="button"
                  onClick={() => toiO(m.khoa, m.coBan)}
                  className="rounded-full border border-bad/30 bg-pill-bad-bg px-2 py-0.5 text-[11px] font-medium text-pill-bad-fg hover:border-bad"
                >
                  {t(khoaNhan(m.khoa))}
                </button>
              ))}
            </div>
          </div>
        ) : null}
      </div>

      {BUOC.map((buoc) => (
        <fieldset key={buoc} className="space-y-3">
          <legend className="mb-1 text-xs font-bold uppercase tracking-wide text-muted">{t(`lead.hsmr.buoc.${buoc}`)}</legend>
          <div className="grid gap-3 sm:grid-cols-2">
            {O_HO_SO.filter((o) => o.buoc === buoc).map((o) =>
              LA_DONG_Y(o) ? (
                <label key={o.khoa} className="flex items-start gap-2 text-sm text-ink sm:col-span-2">
                  <input
                    id={`hsmr-${o.khoa}`}
                    type="checkbox"
                    className="mt-0.5 h-4 w-4 shrink-0 accent-brand"
                    checked={dy[o.khoa] ?? false}
                    onChange={(e) => setDy((cu) => ({ ...cu, [o.khoa]: e.target.checked }))}
                  />
                  <span>
                    {t(`lead.hsmr.o.${o.khoa}`)} <span className="text-bad">*</span>
                    {dy[o.khoa] && hs.giaTri[o.khoa] ? (
                      <span className="ml-1 text-xs text-muted">
                        ({t('lead.hsmr.dongYLuc', { ngay: fmtDate(String(hs.giaTri[o.khoa])) })})
                      </span>
                    ) : null}
                  </span>
                </label>
              ) : (
                <div key={o.khoa} className={cn('space-y-1', o.kieu === 'textarea' && 'sm:col-span-2')}>
                  <div className="flex items-baseline justify-between gap-2">
                    <label htmlFor={`hsmr-${o.khoa}`} className="text-sm font-medium text-ink">
                      {t(`lead.hsmr.o.${o.khoa}`)}
                    </label>
                    {na[o.khoa] ? (
                      <button type="button" className="text-[11px] font-medium text-brand hover:underline" onClick={() => boNa(o.khoa)}>
                        {t('lead.hsmr.boNa')}
                      </button>
                    ) : naDangNhap?.khoa === o.khoa ? null : (
                      <button
                        type="button"
                        className="text-[11px] text-muted hover:text-brand hover:underline"
                        onClick={() => setNaDangNhap({ khoa: o.khoa, lyDo: '' })}
                      >
                        {t('lead.hsmr.danhDauNa')}
                      </button>
                    )}
                  </div>
                  {na[o.khoa] ? (
                    <p className="rounded-control bg-pill-ok-bg px-2.5 py-2 text-xs text-pill-ok-fg">
                      {t('lead.hsmr.khongApDung', { lyDo: na[o.khoa] ?? '' })}
                    </p>
                  ) : naDangNhap?.khoa === o.khoa ? (
                    <div className="flex gap-1.5">
                      <input
                        autoFocus
                        className="field h-9 flex-1 py-1.5 text-sm"
                        placeholder={t('lead.hsmr.lyDoNa')}
                        value={naDangNhap.lyDo}
                        maxLength={300}
                        onChange={(e) => setNaDangNhap({ khoa: o.khoa, lyDo: e.target.value })}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter') {
                            e.preventDefault();
                            if (naDangNhap.lyDo.trim()) danhDauNa(o.khoa, naDangNhap.lyDo.trim());
                          } else if (e.key === 'Escape') {
                            setNaDangNhap(null);
                          }
                        }}
                      />
                      <Button
                        size="sm"
                        variant="subtle"
                        className="h-9"
                        disabled={!naDangNhap.lyDo.trim()}
                        onClick={() => danhDauNa(o.khoa, naDangNhap.lyDo.trim())}
                      >
                        {t('action.luu')}
                      </Button>
                      <Button size="sm" variant="ghost" className="h-9" onClick={() => setNaDangNhap(null)}>
                        {t('action.huy')}
                      </Button>
                    </div>
                  ) : (
                    <ONhap o={o} giaTri={gt[o.khoa] ?? ''} onChange={(v) => setGt((cu) => ({ ...cu, [o.khoa]: v }))} />
                  )}
                  {loiMay?.fieldError(o.khoa) ? <p className="text-xs text-bad">{loiMay.fieldError(o.khoa)}</p> : null}
                </div>
              ),
            )}
          </div>
        </fieldset>
      ))}

      <div className="sticky bottom-0 flex items-center justify-between gap-2 border-t border-line bg-surface py-3">
        <span className="text-xs text-muted">{soDoi ? t('lead.hsmr.soODoi', { so: soDoi }) : t('lead.hsmr.chuaDoi')}</span>
        <Button type="submit" disabled={!soDoi || luu.isPending}>
          {luu.isPending ? t('state.dangLuu') : t('lead.hsmr.luu')}
        </Button>
      </div>
    </form>
  );
}

function ONhap({ o, giaTri, onChange }: { o: OHoSo; giaTri: string; onChange: (v: string) => void }) {
  const t = useT();
  const id = `hsmr-${o.khoa}`;
  const goiY = o.goiY ? t(`lead.hsmr.goiY.${o.khoa}`) : undefined;
  if (o.kieu === 'select') {
    return (
      <select id={id} className="field" value={giaTri} onChange={(e) => onChange(e.target.value)}>
        <option value="">{t('lead.hsmr.chuaChon')}</option>
        {o.luaChon?.map((v) => (
          <option key={v} value={v}>
            {o.khoa === 'gioiTinh' ? t(`lead.hsmr.gioiTinh.${v}`) : v}
          </option>
        ))}
        {giaTri && !o.luaChon?.includes(giaTri) ? <option value={giaTri}>{giaTri}</option> : null}
      </select>
    );
  }
  if (o.kieu === 'textarea') {
    return (
      <textarea id={id} rows={2} className="field resize-none" placeholder={goiY} value={giaTri} onChange={(e) => onChange(e.target.value)} />
    );
  }
  /* 31/10: ngày luôn hiện dd/mm/yyyy, không theo ngôn ngữ trình duyệt. */
  if (o.kieu === 'date') {
    return <NgayInput id={id} className="field" value={giaTri} onChange={(e) => onChange(e.target.value)} />;
  }
  return (
    <input
      id={id}
      className={cn('field', o.kieu === 'number' && 'tabular-nums')}
      type={o.kieu === 'number' ? 'number' : 'text'}
      inputMode={o.kieu === 'number' ? 'numeric' : o.khoa === 'sdtKhanCap' ? 'tel' : undefined}
      placeholder={goiY}
      value={giaTri}
      onChange={(e) => onChange(e.target.value)}
    />
  );
}

function ThanhCong({ nhan, cong }: { nhan: string; cong: Cong }) {
  const Icon = cong.dat ? CheckCircle2 : CircleAlert;
  return (
    <div>
      <div className="mb-1 flex items-center justify-between gap-2 text-xs">
        <span className={cn('flex items-center gap-1 font-semibold', cong.dat ? 'text-ok' : 'text-ink')}>
          <Icon className="h-3.5 w-3.5" aria-hidden />
          {nhan}
        </span>
        <span className="font-bold tabular-nums text-ink">{cong.phanTram}%</span>
      </div>
      <div
        className="h-1.5 overflow-hidden rounded-full bg-line"
        role="progressbar"
        aria-valuenow={cong.phanTram}
        aria-valuemin={0}
        aria-valuemax={100}
        aria-label={nhan}
      >
        <div className={cn('h-full rounded-full', cong.dat ? 'bg-ok' : 'bg-warn')} style={{ width: `${cong.phanTram}%` }} />
      </div>
    </div>
  );
}
