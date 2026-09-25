'use client';

import { useMemo, useState, type FormEvent } from 'react';
import { CalendarClock, Undo2, User, X } from 'lucide-react';
import { Button, FormField, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useViecLead } from '../../hooks/useLead';
import { useCapNhatViec, useTaoViec } from '../../hooks/useLeadMutations';
import { mocGoiY, mocLich, quaHan as quaHanBao, tuODatetime } from '../../thoiGian';
import type { DanhMucLead, LeadChiTiet, NhanVienRutGon, ViecLead } from '../../types';

/* Việc cần làm của một lead (theo CRM v14): tiêu đề, hạn, người làm.
   Khác "Hẹn chăm sóc" (một mốc duy nhất của lead): một lead có nhiều việc, mỗi
   việc có người làm riêng — VD "Gửi báo giá PT" cho sale, "Chuẩn bị InBody" cho
   HLV. Tạo / xong / huỷ việc đều lên dòng thời gian. Việc giao cho ai thì hiện
   ở màn Làm việc của người đó. */

interface Props {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
  now: Date;
}

export function ViecLeadPanel({ lead, danhMuc, now }: Props) {
  const t = useT();
  const q = useViecLead(lead.id, true);
  const [xemDaXong, setXemDaXong] = useState(false);
  const ds = q.data ?? [];
  const dangMo = ds.filter((v) => v.trangThai === 'open');
  const daDong = ds.filter((v) => v.trangThai !== 'open');

  /* Sale + HLV, bỏ trùng — người làm việc có thể là một trong hai. */
  const nguoiLam = useMemo(() => {
    const m = new Map<string, NhanVienRutGon>();
    for (const nv of [...(danhMuc?.sale ?? []), ...(danhMuc?.hlv ?? [])]) if (!m.has(nv.id)) m.set(nv.id, nv);
    return [...m.values()].sort((a, b) => a.hoTen.localeCompare(b.hoTen, 'vi'));
  }, [danhMuc]);

  return (
    <div className="space-y-4">
      <ThemViec lead={lead} nguoiLam={nguoiLam} />

      <QueryState
        isLoading={q.isLoading}
        isError={q.isError}
        error={q.error}
        onRetry={() => void q.refetch()}
        isEmpty={ds.length === 0}
        emptyText={t('lead.viecLead.trong')}
      >
        <div className="space-y-2">
          <h3 className="text-sm font-semibold text-ink">
            {t('lead.viecLead.dangMo')} <span className="font-normal text-muted">({dangMo.length})</span>
          </h3>
          {dangMo.length ? (
            <ul className="space-y-1.5">
              {dangMo.map((v) => (
                <DongViec key={v.id} v={v} now={now} />
              ))}
            </ul>
          ) : (
            <p className="text-xs text-muted">{t('lead.viecLead.khongConViec')}</p>
          )}
          {daDong.length ? (
            <div className="pt-2">
              <button type="button" className="text-xs font-medium text-brand hover:underline" onClick={() => setXemDaXong((x) => !x)}>
                {xemDaXong ? t('lead.viecLead.anDaXong') : t('lead.viecLead.xemDaXong', { so: daDong.length })}
              </button>
              {xemDaXong ? (
                <ul className="mt-2 space-y-1.5">
                  {daDong.map((v) => (
                    <DongViec key={v.id} v={v} now={now} />
                  ))}
                </ul>
              ) : null}
            </div>
          ) : null}
        </div>
      </QueryState>
    </div>
  );
}

function ThemViec({ lead, nguoiLam }: { lead: LeadChiTiet; nguoiLam: NhanVienRutGon[] }) {
  const t = useT();
  const tao = useTaoViec();
  const [tieuDe, setTieuDe] = useState('');
  const [han, setHan] = useState('');
  const [nguoiLamId, setNguoiLamId] = useState('');
  const [ghiChu, setGhiChu] = useState('');
  const [loi, setLoi] = useState<string | null>(null);
  const loiMay = tao.error instanceof ApiError ? tao.error : null;

  function gui(e: FormEvent) {
    e.preventDefault();
    if (!tieuDe.trim()) {
      setLoi(t('lead.viecLead.nhapTieuDe'));
      return;
    }
    setLoi(null);
    tao.mutate(
      {
        leadId: lead.id,
        input: {
          tieuDe: tieuDe.trim(),
          hanLuc: tuODatetime(han),
          nguoiLamId: nguoiLamId || undefined,
          ghiChu: ghiChu.trim() || undefined,
        },
      },
      {
        onSuccess: () => {
          setTieuDe('');
          setHan('');
          setGhiChu('');
        },
      },
    );
  }

  return (
    <form onSubmit={gui} className="space-y-3 rounded-card border border-line bg-bg/50 p-3" noValidate>
      <FormField label={t('lead.viecLead.tieuDe')} htmlFor="viec-td" required error={loi ?? loiMay?.fieldError('tieuDe')}>
        <input
          id="viec-td"
          className="field"
          maxLength={200}
          placeholder={t('lead.viecLead.tieuDeGoiY')}
          value={tieuDe}
          onChange={(e) => setTieuDe(e.target.value)}
        />
      </FormField>
      <div className="grid gap-3 sm:grid-cols-2">
        <FormField label={t('lead.viecLead.han')} htmlFor="viec-han" error={loiMay?.fieldError('hanLuc')}>
          <div className="flex gap-1.5">
            <input id="viec-han" type="datetime-local" className="field flex-1" value={han} onChange={(e) => setHan(e.target.value)} />
            {!han ? (
              <Button size="sm" variant="ghost" className="h-10" onClick={() => setHan(mocGoiY(24 * 60))}>
                {t('lead.viecLead.ngayMai')}
              </Button>
            ) : null}
          </div>
        </FormField>
        <FormField label={t('lead.viecLead.nguoiLam')} htmlFor="viec-nl" error={loiMay?.fieldError('nguoiLamId')}>
          <select id="viec-nl" className="field" value={nguoiLamId} onChange={(e) => setNguoiLamId(e.target.value)}>
            <option value="">{t('lead.viecLead.toiLam')}</option>
            {nguoiLam.map((nv) => (
              <option key={nv.id} value={nv.id}>
                {nv.hoTen}
              </option>
            ))}
          </select>
        </FormField>
      </div>
      <FormField label={t('lead.truong.ghiChu')} htmlFor="viec-gc" error={loiMay?.fieldError('ghiChu')}>
        <textarea id="viec-gc" rows={2} className="field resize-none" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
      </FormField>
      <div className="flex justify-end">
        <Button type="submit" size="sm" disabled={tao.isPending}>
          {tao.isPending ? t('state.dangLuu') : t('lead.viecLead.them')}
        </Button>
      </div>
    </form>
  );
}

/** Một việc: tích để xong, huỷ, mở lại. Dùng chung với màn Làm việc (hienKhach). */
export function DongViec({ v, now, hienKhach, onMoLead }: { v: ViecLead; now: Date; hienKhach?: boolean; onMoLead?: (leadId: string) => void }) {
  const t = useT();
  const sua = useCapNhatViec();
  const mo = v.trangThai === 'open';
  const han = v.hanLuc ? (v.quaHan ? quaHanBao(v.hanLuc, now) : mocLich(v.hanLuc, now)) : null;

  return (
    <li
      className={cn(
        'flex items-start gap-2.5 rounded-control border bg-surface px-3 py-2',
        v.quaHan ? 'border-bad/40' : 'border-line',
        !mo && 'opacity-70',
      )}
    >
      <input
        type="checkbox"
        className="mt-0.5 h-4 w-4 shrink-0 accent-brand"
        aria-label={t('lead.viecLead.danhDauXong', { ten: v.tieuDe })}
        checked={v.trangThai === 'done'}
        disabled={v.trangThai === 'cancelled' || sua.isPending}
        onChange={(e) => sua.mutate({ viecId: v.id, input: { trangThai: e.target.checked ? 'done' : 'open' } })}
      />
      <div className="min-w-0 flex-1">
        <p className={cn('text-sm font-medium text-ink', !mo && 'line-through')}>{v.tieuDe}</p>
        {hienKhach ? (
          onMoLead ? (
            <button type="button" className="text-xs font-semibold text-brand hover:underline" onClick={() => onMoLead(v.leadId)}>
              {v.khachTen}
            </button>
          ) : (
            <p className="text-xs font-semibold text-ink">{v.khachTen}</p>
          )
        ) : null}
        {v.ghiChu ? <p className="mt-0.5 whitespace-pre-line text-xs text-muted">{v.ghiChu}</p> : null}
        <p className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-muted">
          {han ? (
            <span className={cn('inline-flex items-center gap-1', v.quaHan && 'font-semibold text-bad')} title={fmtDateTime(v.hanLuc)}>
              <CalendarClock className="h-3 w-3" aria-hidden />
              {t(han.khoa, han.thamSo)}
            </span>
          ) : (
            <span>{t('lead.viecLead.khongHan')}</span>
          )}
          <span className="inline-flex items-center gap-1">
            <User className="h-3 w-3" aria-hidden />
            {v.nguoiLamTen ?? t('lead.viecLead.chuaGiao')}
          </span>
          {v.trangThai === 'done' && v.xongLuc ? <span>{t('lead.viecLead.xongLuc', { luc: fmtDateTime(v.xongLuc) })}</span> : null}
          {v.trangThai === 'cancelled' ? <span>{t('lead.viecLead.daHuy')}</span> : null}
        </p>
      </div>
      {mo ? (
        <button
          type="button"
          className="rounded p-1 text-muted hover:bg-pill-bad-bg hover:text-bad"
          aria-label={t('lead.viecLead.huy', { ten: v.tieuDe })}
          title={t('lead.viecLead.huy', { ten: v.tieuDe })}
          disabled={sua.isPending}
          onClick={() => sua.mutate({ viecId: v.id, input: { trangThai: 'cancelled' } })}
        >
          <X className="h-3.5 w-3.5" aria-hidden />
        </button>
      ) : v.trangThai === 'cancelled' ? (
        <button
          type="button"
          className="rounded p-1 text-muted hover:bg-brand-soft hover:text-brand"
          aria-label={t('lead.viecLead.moLai', { ten: v.tieuDe })}
          title={t('lead.viecLead.moLai', { ten: v.tieuDe })}
          disabled={sua.isPending}
          onClick={() => sua.mutate({ viecId: v.id, input: { trangThai: 'open' } })}
        >
          <Undo2 className="h-3.5 w-3.5" aria-hidden />
        </button>
      ) : null}
    </li>
  );
}
