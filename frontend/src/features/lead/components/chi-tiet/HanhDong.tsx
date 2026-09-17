'use client';

import { useState, type ReactNode } from 'react';
import Link from 'next/link';
import { ExternalLink, Loader2 } from 'lucide-react';
import { Button, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useHopDongChoChot } from '../../hooks/useLead';
import {
  useCapNhatLichHen,
  useChotDangKy,
  useDatLichHen,
  useDatTapThu,
  useDongLead,
  useGhiNhanDen,
  useKetQuaTapThu,
} from '../../hooks/useLeadMutations';
import { mocGoiY, sangODatetime, tuODatetime } from '../../thoiGian';
import type {
  DanhMucLead,
  KetQuaTapThu,
  LeadChiTiet,
  LichHen,
  LoaiTapThu,
  BuoiTapThu,
} from '../../types';

/* Các form chuyển bước. Mỗi form = một lệnh ở useLeadMutations, gọi xong thì
   onXong() để panel thu form lại. Lỗi field của backend gắn vào đúng ô. */

interface FormProps {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
  onXong: () => void;
}

function KhungForm({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <div className="space-y-3 rounded-control border border-brand/30 bg-brand-tint/60 p-3">
      <p className="text-sm font-semibold text-ink">{tieuDe}</p>
      {children}
    </div>
  );
}

function NutForm({ pending, nhan, onHuy, danger }: { pending: boolean; nhan: string; onHuy: () => void; danger?: boolean }) {
  const t = useT();
  return (
    <div className="flex justify-end gap-2">
      <Button size="sm" variant="ghost" onClick={onHuy}>
        {t('action.huy')}
      </Button>
      <Button size="sm" type="submit" variant={danger ? 'danger' : 'primary'} disabled={pending}>
        {pending ? t('state.dangLuu') : nhan}
      </Button>
    </div>
  );
}

function loiCua(err: unknown, field: string): string | undefined {
  return err instanceof ApiError ? err.fieldError(field) : undefined;
}

/* ---------------- Bước 2 → 3: đặt lịch hẹn tư vấn ---------------- */

export function LichHenForm({ lead, danhMuc, onXong }: FormProps) {
  const t = useT();
  const dat = useDatLichHen();
  const [batDau, setBatDau] = useState(mocGoiY(24 * 60));
  const [thoiLuong, setThoiLuong] = useState(45);
  const [nhanVienId, setNhanVienId] = useState(lead.saleId ?? '');
  const [ghiChu, setGhiChu] = useState('');
  const sale = danhMuc?.sale.filter((s) => s.locationId === lead.locationId) ?? [];

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const iso = tuODatetime(batDau);
        if (!iso) return;
        dat.mutate(
          { id: lead.id, input: { batDau: iso, thoiLuongPhut: thoiLuong, nhanVienId, ghiChu } },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={t('lead.hanhDong.datHen')}>
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lead.truong.gioHen')} htmlFor="lh-bd" required error={loiCua(dat.error, 'batDau')}>
            <input id="lh-bd" type="datetime-local" className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} required />
          </FormField>
          <FormField label={t('lead.truong.thoiLuong')} htmlFor="lh-tl">
            <select id="lh-tl" className="field text-sm" value={thoiLuong} onChange={(e) => setThoiLuong(Number(e.target.value))}>
              {[30, 45, 60, 90].map((p) => (
                <option key={p} value={p}>
                  {t('lead.phut', { so: p })}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        <FormField label={t('lead.truong.tuVanVien')} htmlFor="lh-nv" required error={loiCua(dat.error, 'nhanVienId')}>
          <select id="lh-nv" className="field text-sm" value={nhanVienId} onChange={(e) => setNhanVienId(e.target.value)} required>
            <option value="">{t('lead.chuaChon')}</option>
            {sale.map((s) => (
              <option key={s.id} value={s.id}>
                {s.hoTen}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('lead.truong.ghiChu')} htmlFor="lh-gc">
          <input id="lh-gc" className="field text-sm" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} placeholder={t('lead.hanhDong.datHenGoiY')} />
        </FormField>
        <NutForm pending={dat.isPending} nhan={t('lead.hanhDong.datHenNut')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 3: dời / vắng / huỷ hẹn ---------------- */

export function CapNhatHenForm({
  lead,
  lichHen,
  ketQua,
  onXong,
}: FormProps & { lichHen: LichHen; ketQua: 'reschedule' | 'no_show' | 'cancelled' }) {
  const t = useT();
  const cn2 = useCapNhatLichHen();
  const [batDauMoi, setBatDauMoi] = useState(sangODatetime(new Date(Date.parse(lichHen.batDau) + 24 * 3600_000)));
  const [ghiChu, setGhiChu] = useState('');

  const tieuDe =
    ketQua === 'reschedule' ? t('lead.hanhDong.doiHen') : ketQua === 'no_show' ? t('lead.hanhDong.vangHen') : t('lead.hanhDong.huyHen');

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        cn2.mutate(
          {
            id: lead.id,
            lichHenId: lichHen.id,
            input: { ketQua, batDauMoi: ketQua === 'reschedule' ? tuODatetime(batDauMoi) : undefined, ghiChu: ghiChu.trim() || undefined },
          },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={tieuDe}>
        {ketQua === 'reschedule' ? (
          <FormField label={t('lead.truong.gioMoi')} htmlFor="ch-bd" required error={loiCua(cn2.error, 'batDauMoi')}>
            <input id="ch-bd" type="datetime-local" className="field text-sm" value={batDauMoi} onChange={(e) => setBatDauMoi(e.target.value)} required />
          </FormField>
        ) : (
          <p className="text-xs text-muted">{t('lead.hanhDong.veChamSocGoiY')}</p>
        )}
        <FormField label={t('lead.truong.ghiChu')} htmlFor="ch-gc">
          <input id="ch-gc" className="field text-sm" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
        </FormField>
        <NutForm pending={cn2.isPending} nhan={t('chung.xacNhan')} onHuy={onXong} danger={ketQua !== 'reschedule'} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 4: khách lên CLB ---------------- */

export function DenClbForm({ lead, danhMuc, onXong }: FormProps) {
  const t = useT();
  const ghi = useGhiNhanDen();
  const [denLuc, setDenLuc] = useState(sangODatetime(new Date()));
  const [saleId, setSaleId] = useState(lead.saleId ?? '');
  const [ptId, setPtId] = useState('');
  const [ghiChu, setGhiChu] = useState('');
  const sale = danhMuc?.sale.filter((s) => s.locationId === lead.locationId) ?? [];
  const hlv = danhMuc?.hlv.filter((s) => s.locationId === lead.locationId) ?? [];

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        ghi.mutate(
          {
            id: lead.id,
            input: {
              denLuc: tuODatetime(denLuc) ?? new Date().toISOString(),
              saleId: saleId || undefined,
              ptId: ptId || undefined,
              ghiChu: ghiChu.trim() || undefined,
            },
          },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={lead.stage === 'booked' ? t('lead.hanhDong.daDen') : t('lead.hanhDong.walkIn')}>
        <FormField label={t('lead.truong.denLuc')} htmlFor="dc-luc">
          <input id="dc-luc" type="datetime-local" className="field text-sm" value={denLuc} onChange={(e) => setDenLuc(e.target.value)} />
        </FormField>
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lead.truong.saleTiep')} htmlFor="dc-sale">
            <select id="dc-sale" className="field text-sm" value={saleId} onChange={(e) => setSaleId(e.target.value)}>
              <option value="">{t('lead.chuaChon')}</option>
              {sale.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.hoTen}
                </option>
              ))}
            </select>
          </FormField>
          <FormField label={t('lead.truong.ptTiep')} htmlFor="dc-pt">
            <select id="dc-pt" className="field text-sm" value={ptId} onChange={(e) => setPtId(e.target.value)}>
              <option value="">{t('lead.chuaChon')}</option>
              {hlv.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.hoTen}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        <FormField label={t('lead.truong.ketQuaGap')} htmlFor="dc-kq">
          <input id="dc-kq" className="field text-sm" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} placeholder={t('lead.hanhDong.denGoiY')} />
        </FormField>
        <NutForm pending={ghi.isPending} nhan={t('lead.hanhDong.xacNhanDen')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 5: đặt buổi tập thử ---------------- */

export function TapThuForm({ lead, danhMuc, onXong, coDinh }: FormProps & { coDinh?: LoaiTapThu }) {
  const t = useT();
  const dat = useDatTapThu();
  const [loai, setLoai] = useState<LoaiTapThu>(coDinh ?? 'club');
  const [batDau, setBatDau] = useState(mocGoiY(24 * 60));
  const [hlvId, setHlvId] = useState('');
  const hlv = danhMuc?.hlv.filter((s) => s.locationId === lead.locationId) ?? [];

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const iso = tuODatetime(batDau);
        if (!iso) return;
        dat.mutate({ id: lead.id, input: { loai, batDau: iso, hlvId: hlvId || undefined } }, { onSuccess: onXong });
      }}
    >
      <KhungForm tieuDe={t('lead.hanhDong.datTapThu')}>
        {coDinh ? null : (
          <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label={t('lead.truong.loaiTapThu')}>
            {(['club', 'pt'] as const).map((l) => (
              <button
                key={l}
                type="button"
                role="radio"
                aria-checked={loai === l}
                onClick={() => setLoai(l)}
                className={cn(
                  'rounded-control border px-2 py-2 text-left text-sm transition-colors',
                  loai === l ? 'border-brand bg-surface ring-1 ring-brand' : 'border-line bg-surface hover:border-brand/50',
                )}
              >
                <span className="block font-semibold text-ink">{t(`lead.stage.trial_${l}`)}</span>
                <span className="block text-[11px] text-muted">{t(`lead.hanhDong.tapThu.${l}`)}</span>
              </button>
            ))}
          </div>
        )}
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lead.truong.gioTap')} htmlFor="tt-bd" required error={loiCua(dat.error, 'batDau')}>
            <input id="tt-bd" type="datetime-local" className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} required />
          </FormField>
          <FormField label={t('lead.truong.hlv')} htmlFor="tt-hlv" required={loai === 'pt'} error={loiCua(dat.error, 'hlvId')}>
            <select id="tt-hlv" className="field text-sm" value={hlvId} onChange={(e) => setHlvId(e.target.value)} required={loai === 'pt'}>
              <option value="">{t('lead.chuaChon')}</option>
              {hlv.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.hoTen}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        <p className="text-[11px] text-muted">{t('lead.hanhDong.tapThuGoiY', { stage: t(`lead.stage.trial_${loai}`) })}</p>
        <NutForm pending={dat.isPending} nhan={t('lead.hanhDong.datTapThuNut')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 5: kết quả buổi tập thử ---------------- */

export function KetQuaTapThuForm({ lead, tapThu, onXong }: FormProps & { tapThu: BuoiTapThu }) {
  const t = useT();
  const ghi = useKetQuaTapThu();
  const [daTap, setDaTap] = useState(true);
  const [ketQua, setKetQua] = useState<KetQuaTapThu>('hai-long');

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        ghi.mutate(
          {
            id: lead.id,
            tapThuId: tapThu.id,
            input: { trangThai: daTap ? 'completed' : 'no_show', ketQua: daTap ? ketQua : undefined },
          },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={t('lead.hanhDong.ketQuaTapThu')}>
        <div className="flex gap-3 text-sm">
          <label className="flex items-center gap-1.5">
            <input type="radio" className="accent-brand" checked={daTap} onChange={() => setDaTap(true)} />
            {t('lead.tapThu.completed')}
          </label>
          <label className="flex items-center gap-1.5">
            <input type="radio" className="accent-brand" checked={!daTap} onChange={() => setDaTap(false)} />
            {t('lead.tapThu.no_show')}
          </label>
        </div>
        {daTap ? (
          <FormField label={t('lead.truong.danhGia')} htmlFor="kq-dg">
            <select id="kq-dg" className="field text-sm" value={ketQua} onChange={(e) => setKetQua(e.target.value as KetQuaTapThu)}>
              {(['hai-long', 'can-nhac', 'khong-phu-hop'] as const).map((k) => (
                <option key={k} value={k}>
                  {t(`lead.ketQuaTapThu.${k}`)}
                </option>
              ))}
            </select>
          </FormField>
        ) : null}
        <NutForm pending={ghi.isPending} nhan={t('action.luu')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 6: chốt đăng ký (Done MBS/PT) ---------------- */

export function ChotForm({ lead, onXong }: FormProps) {
  const t = useT();
  const chot = useChotDangKy();
  const ds = useHopDongChoChot(lead.id, true);
  const [hopDongId, setHopDongId] = useState('');

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (!hopDongId) return;
        chot.mutate({ id: lead.id, input: { hopDongId } }, { onSuccess: onXong });
      }}
    >
      <KhungForm tieuDe={t('lead.hanhDong.chot')}>
        <p className="text-xs text-muted">{t('lead.hanhDong.chotGoiY')}</p>
        {ds.isLoading ? (
          <p className="flex items-center gap-2 text-sm text-muted">
            <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
            {t('state.dangTai')}
          </p>
        ) : (ds.data ?? []).length === 0 ? (
          <p className="rounded-control border border-dashed border-line bg-surface p-3 text-sm text-muted">
            {t('lead.hanhDong.chuaCoHopDong')}
          </p>
        ) : (
          <ul className="space-y-1.5" role="radiogroup" aria-label={t('lead.truong.hopDong')}>
            {(ds.data ?? []).map((h) => {
              const khacClb = h.locationId !== lead.locationId;
              const chuaThu = h.daThu <= 0 || !h.phieuThuId;
              const khoa = khacClb || chuaThu;
              return (
                <li key={h.id}>
                  <label
                    className={cn(
                      'flex items-start gap-2 rounded-control border bg-surface p-2.5 text-sm',
                      khoa ? 'cursor-not-allowed border-line opacity-70' : 'cursor-pointer',
                      hopDongId === h.id ? 'border-brand ring-1 ring-brand' : 'border-line',
                    )}
                  >
                    <input
                      type="radio"
                      name="hop-dong"
                      className="mt-1 accent-brand"
                      disabled={khoa}
                      checked={hopDongId === h.id}
                      onChange={() => setHopDongId(h.id)}
                    />
                    <span className="min-w-0 flex-1">
                      <span className="flex flex-wrap items-baseline justify-between gap-1">
                        <span className="font-semibold text-ink">
                          {h.maHopDong} · {h.tenGoi}
                        </span>
                        <span className="tabular-nums text-ink">{money(h.tongTien)}</span>
                      </span>
                      <span className="block text-xs text-muted">
                        {t('lead.hopDong.daThu', { tien: money(h.daThu), phieu: h.maPhieuThu ?? '—' })}
                      </span>
                      {khacClb ? <span className="block text-xs font-medium text-bad">{t('lead.hopDong.khacClb')}</span> : null}
                      {chuaThu ? <span className="block text-xs font-medium text-bad">{t('lead.hopDong.chuaThu')}</span> : null}
                    </span>
                  </label>
                </li>
              );
            })}
          </ul>
        )}
        <Link href="/ban-hang/hop-dong" className="inline-flex items-center gap-1 text-xs font-semibold text-brand hover:underline">
          {t('lead.hanhDong.lapHopDong')}
          <ExternalLink className="h-3 w-3" aria-hidden />
        </Link>
        <p className="text-[11px] text-muted">{t('lead.hanhDong.chotMbsGoiY')}</p>
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="ghost" onClick={onXong}>
            {t('action.huy')}
          </Button>
          <Button size="sm" type="submit" disabled={!hopDongId || chot.isPending}>
            {chot.isPending ? t('state.dangLuu') : t('lead.hanhDong.chotNut')}
          </Button>
        </div>
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 6: không đăng ký ---------------- */

export function DongLeadForm({ lead, danhMuc, onXong }: FormProps) {
  const t = useT();
  const dong = useDongLead();
  const [chon, setChon] = useState('');
  const [khac, setKhac] = useState('');
  const lyDo = chon === '__khac' ? khac : chon;

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (!lyDo.trim()) return;
        dong.mutate({ id: lead.id, input: { lyDo } }, { onSuccess: onXong });
      }}
    >
      <div className="space-y-3 rounded-control border border-bad/30 bg-pill-bad-bg/40 p-3">
        <p className="text-sm font-semibold text-ink">{t('lead.hanhDong.dong')}</p>
        <div className="flex flex-wrap gap-1.5">
          {[...(danhMuc?.lyDoKhongDangKy ?? []), '__khac'].map((l) => (
            <button
              key={l}
              type="button"
              aria-pressed={chon === l}
              onClick={() => setChon(l)}
              className={cn(
                'rounded-full border px-2.5 py-1 text-xs transition-colors',
                chon === l ? 'border-bad bg-bad text-white' : 'border-line bg-surface text-ink hover:border-bad/50',
              )}
            >
              {l === '__khac' ? t('lead.hanhDong.lyDoKhac') : l}
            </button>
          ))}
        </div>
        {chon === '__khac' ? (
          <input
            aria-label={t('lead.hanhDong.lyDoKhac')}
            className="field text-sm"
            value={khac}
            onChange={(e) => setKhac(e.target.value)}
            autoFocus
          />
        ) : null}
        {loiCua(dong.error, 'lyDo') ? <p className="text-xs text-bad">{loiCua(dong.error, 'lyDo')}</p> : null}
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="ghost" onClick={onXong}>
            {t('action.huy')}
          </Button>
          <Button size="sm" type="submit" variant="danger" disabled={!lyDo.trim() || dong.isPending}>
            {dong.isPending ? t('state.dangLuu') : t('lead.hanhDong.dongNut')}
          </Button>
        </div>
      </div>
    </form>
  );
}
