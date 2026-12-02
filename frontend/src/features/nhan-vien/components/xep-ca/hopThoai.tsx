'use client';

import { useState } from 'react';
import { Pencil, Plus } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, ConfirmDialog, FormField, HopThoai, VungNhap } from '@/components/ui';
import { fmtDate, toIsoDate } from '@/lib/format';
import { loiXepCa, useHuyCa, useHuyChan, useLuuGioMoCua, useLuuMau, useSuaCa } from '../../hooks/useXepCa';
import type { BangCa, CaLam, ChanGio, GioMoCua, MauCa } from '../../xepCa';

/* Hộp thoại của khu Xếp ca: sửa / huỷ một ca, xem / huỷ lịch chặn, giờ hoạt động CLB, mẫu ca.
   Kèm tiện ích giờ. Chế độ cá nhân (data.cheDo = 'ca-nhan'): chỉ sửa / huỷ được ca, lịch chặn do
   chính mình tự khai và chưa bắt đầu — backend kiểm lại. */

const pad2 = (n: number) => String(n).padStart(2, '0');

/** ISO → 'HH:mm' giờ máy (giờ CLB). */
export function gioCua(iso: string): string {
  const d = new Date(iso);
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/** ISO → 'YYYY-MM-DD' giờ máy. */
export function ngayCua(iso: string): string {
  return toIsoDate(new Date(iso));
}

/** 1 = Thứ Hai … 7 = Chủ nhật. */
export function thuCua(d: Date): number {
  return ((d.getDay() + 6) % 7) + 1;
}

function lucTrongNgay(d: Date, hhmm: string, congNgay = 0): number {
  const [h, m] = hhmm.split(':').map(Number);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() + congNgay, h, m).getTime();
}

/** Ca nằm ngoài giờ hoạt động CLB (CLB chưa khai giờ → không cảnh báo). */
export function ngoaiGio(c: Pick<CaLam, 'batDau' | 'ketThuc'>, gio: GioMoCua[]): boolean {
  const bd = new Date(c.batDau);
  const g = gio.find((x) => x.thu === thuCua(bd));
  if (!g) return false;
  if (g.nghi || !g.mo || !g.dong) return true;
  const mo = lucTrongNgay(bd, g.mo);
  const dong = lucTrongNgay(bd, g.dong, g.quaDem ? 1 : 0);
  return bd.getTime() < mo || new Date(c.ketThuc).getTime() > dong;
}

/** Ca chồng lên nghỉ phép / OFF đã duyệt (nghỉ được duyệt sau khi đã xếp ca). */
export function trungNghi(c: Pick<CaLam, 'nhanVienId' | 'batDau' | 'ketThuc'>, data: BangCa): boolean {
  const bd = new Date(c.batDau).getTime();
  const kt = new Date(c.ketThuc).getTime();
  return data.nghi.some(
    (n) => n.nhanVienId === c.nhanVienId && n.trangThai === 'approved' && new Date(n.batDau).getTime() < kt && new Date(n.ketThuc).getTime() > bd,
  );
}

/** Quyền sửa / huỷ một ca theo chế độ màn. */
export function suaDuocCa(ca: CaLam, data: BangCa): boolean {
  if (ca.trangThai !== 'scheduled' || ca.locationId !== data.clb.id) return false;
  if (data.cheDo === 'ca-nhan') return ca.tuKhai && new Date(ca.batDau).getTime() > Date.now();
  return data.quyen.xepCa;
}

/* ───────────────────────── Sửa / huỷ ca ───────────────────────── */

export function SuaCaDialog({ ca, data, tenNhanVien, onClose }: { ca: CaLam; data: BangCa; tenNhanVien: string; onClose: () => void }) {
  const t = useT();
  const sua = useSuaCa(data.cheDo);
  const huy = useHuyCa(data.cheDo);
  const [mauId, setMauId] = useState(ca.mauId ?? '');
  const [batDau, setBatDau] = useState(gioCua(ca.batDau));
  const [ketThuc, setKetThuc] = useState(gioCua(ca.ketThuc));
  const [nghi, setNghi] = useState(String(ca.nghiGiuaCaPhut));
  const [hoiHuy, setHoiHuy] = useState(false);
  const khacClb = ca.locationId !== data.clb.id;
  const duocSua = suaDuocCa(ca, data);
  const caNhanChiXem = data.cheDo === 'ca-nhan' && !duocSua && !khacClb;
  const quaDem = ngayCua(ca.ketThuc) !== ngayCua(ca.batDau);
  const loi = loiXepCa(sua.error ?? huy.error, t);

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('xepCa.suaCa')} description={`${tenNhanVien} · ${fmtDate(ca.batDau)}`} focusODau>
      <VungNhap>
      <div className="space-y-3">
        <p className="text-sm text-ink">
          <span className="font-semibold tabular-nums">
            {gioCua(ca.batDau)}–{gioCua(ca.ketThuc)}
            {quaDem ? ' (+1)' : ''}
          </span>{' '}
          · {ca.locationTen} · {ca.mauTen ?? t('xepCa.gioTay')}
          {ca.nghiGiuaCaPhut > 0 ? ` · ${t('xepCa.nghiPhut', { so: ca.nghiGiuaCaPhut })}` : ''}
        </p>
        {ca.soBuoiPt > 0 ? <p className="rounded-control bg-pill-bg px-3 py-2 text-xs text-pill-fg">{t('xepCa.coBuoiPt', { so: ca.soBuoiPt })}</p> : null}
        {khacClb ? <p className="text-xs text-muted">{t('xepCa.caClbKhac', { clb: ca.locationTen })}</p> : null}
        {ngoaiGio(ca, data.gioMoCua) && !khacClb ? <p className="text-xs text-warn">{t('xepCa.ngoaiGioMoTa')}</p> : null}
        {trungNghi(ca, data) ? <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-xs text-pill-bad-fg">{t('xepCa.trungNghiMoTa')}</p> : null}
        {ca.tuKhai && data.cheDo === 'quan-ly' ? <p className="text-xs text-muted">{t('xepCa.tuKhaiMoTa')}</p> : null}
        {caNhanChiXem ? (
          <p className="text-xs text-muted">{t(ca.tuKhai ? 'xepCa.caDaBatDau' : 'xepCa.caQuanLyXep')}</p>
        ) : null}

        {duocSua ? (
          <div className="grid gap-3 sm:grid-cols-2">
            <FormField label={t('xepCa.mauCa')} htmlFor="sc-mau">
              <select id="sc-mau" className="field text-sm" value={mauId} onChange={(e) => setMauId(e.target.value)}>
                <option value="">{t('xepCa.gioTay')}</option>
                {data.mau.map((m) => (
                  <option key={m.id} value={m.id}>
                    {m.ten} ({m.batDau}–{m.ketThuc}
                    {m.quaDem ? ' +1' : ''})
                  </option>
                ))}
              </select>
            </FormField>
            {!mauId ? (
              <>
                <FormField label={t('xepCa.nghiGiuaCa')} htmlFor="sc-nghi">
                  <input id="sc-nghi" type="number" min={0} max={240} step={5} className="field text-sm" value={nghi} onChange={(e) => setNghi(e.target.value)} />
                </FormField>
                <FormField label={t('xepCa.batDau')} htmlFor="sc-bd">
                  <input id="sc-bd" type="time" step={300} className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} />
                </FormField>
                <FormField label={t('xepCa.ketThuc')} htmlFor="sc-kt" hint={t('xepCa.quaDemGoiY')}>
                  <input id="sc-kt" type="time" step={300} className="field text-sm" value={ketThuc} onChange={(e) => setKetThuc(e.target.value)} />
                </FormField>
              </>
            ) : null}
          </div>
        ) : null}

        {loi ? <p className="text-sm text-bad">{loi}</p> : null}
        <div className="flex flex-wrap justify-between gap-2 pt-1">
          {duocSua ? (
            <Button variant="danger" size="sm" onClick={() => setHoiHuy(true)} disabled={huy.isPending}>
              {t('xepCa.huyCa')}
            </Button>
          ) : (
            <span />
          )}
          <div className="flex gap-2">
            <Button variant="ghost" onClick={onClose}>
              {t('xepCa.dong')}
            </Button>
            {duocSua ? (
              <Button
                data-nut-luu
                disabled={sua.isPending}
                onClick={() =>
                  sua.mutate(
                    { id: ca.id, input: mauId ? { mauId } : { batDau, ketThuc, nghiGiuaCaPhut: Number(nghi) || 0 } },
                    { onSuccess: onClose },
                  )
                }
              >
                {t('xepCa.luu')}
              </Button>
            ) : null}
          </div>
        </div>
      </div>
      <ConfirmDialog
        open={hoiHuy}
        onOpenChange={setHoiHuy}
        title={t('xepCa.huyCa')}
        description={t('xepCa.huyCaMoTa')}
        danger
        pending={huy.isPending}
        onConfirm={() =>
          huy.mutate(ca.id, {
            onSuccess: () => {
              setHoiHuy(false);
              onClose();
            },
            onError: () => setHoiHuy(false),
          })
        }
      />
      </VungNhap>
    </HopThoai>
  );
}

/* ───────────────────────── Lịch chặn ───────────────────────── */

export function huyDuocChan(k: ChanGio, data: BangCa): boolean {
  if (new Date(k.ketThuc).getTime() <= Date.now()) return false;
  if (data.cheDo === 'ca-nhan') return k.tuKhai && k.nhanVienId === data.toi;
  return data.quyen.xepCa;
}

export function ChanDialog({ chan, data, tenNhanVien, onClose }: { chan: ChanGio; data: BangCa; tenNhanVien: string; onClose: () => void }) {
  const t = useT();
  const huy = useHuyChan(data.cheDo);
  const [hoi, setHoi] = useState(false);
  const duoc = huyDuocChan(chan, data);
  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('xepCa.chan.tieuDe')} description={`${tenNhanVien} · ${fmtDate(chan.batDau)}`}>
      <div className="space-y-3">
        <p className="text-sm text-ink">
          <span className="font-semibold tabular-nums">
            {gioCua(chan.batDau)}–{gioCua(chan.ketThuc)}
          </span>{' '}
          · {t(`xepCa.chan.loai.${chan.loai}`)}
        </p>
        <p className="text-sm text-ink">{chan.lyDo ?? <span className="text-muted">{t('xepCa.chan.anLyDo')}</span>}</p>
        <p className="text-xs text-muted">
          {t(chan.rieng ? 'xepCa.chan.rieng' : 'xepCa.chan.congKhai')} · {t(chan.tuKhai ? 'xepCa.chan.tuKhai' : 'xepCa.chan.quanLyTao')}
        </p>
        <p className="text-xs text-muted">{t('xepCa.chan.moTa')}</p>
        {huy.error ? <p className="text-sm text-bad">{loiXepCa(huy.error, t)}</p> : null}
        <div className="flex flex-wrap justify-between gap-2 pt-1">
          {duoc ? (
            <Button variant="danger" size="sm" onClick={() => setHoi(true)} disabled={huy.isPending}>
              {t('xepCa.chan.huy')}
            </Button>
          ) : (
            <span />
          )}
          <Button variant="ghost" onClick={onClose}>
            {t('xepCa.dong')}
          </Button>
        </div>
      </div>
      <ConfirmDialog
        open={hoi}
        onOpenChange={setHoi}
        title={t('xepCa.chan.huy')}
        description={t('xepCa.chan.huyMoTa')}
        danger
        pending={huy.isPending}
        onConfirm={() =>
          huy.mutate(chan.id, {
            onSuccess: () => {
              setHoi(false);
              onClose();
            },
            onError: () => setHoi(false),
          })
        }
      />
    </HopThoai>
  );
}

/* ───────────────────────── Giờ hoạt động CLB ───────────────────────── */

const MAC_DINH: GioMoCua[] = Array.from({ length: 7 }, (_, i) => ({ thu: i + 1, nghi: false, mo: '06:00', dong: '22:00', quaDem: false }));

/** Dùng chung cho Xếp ca và màn Quản lý CLB (SYS-02). */
export function GioMoCuaDialog({
  clb,
  gio,
  suaDuoc,
  onClose,
}: {
  clb: { id: string; ten: string };
  gio: GioMoCua[];
  suaDuoc: boolean;
  onClose: () => void;
}) {
  const t = useT();
  const sua = suaDuoc;
  const [ngay, setNgay] = useState<GioMoCua[]>(() =>
    MAC_DINH.map((m) => {
      const g = gio.find((x) => x.thu === m.thu);
      return g ? { ...g, mo: g.mo ?? '06:00', dong: g.dong ?? '22:00' } : m;
    }),
  );
  const luu = useLuuGioMoCua();
  const doi = (thu: number, p: Partial<GioMoCua>) => setNgay((ds) => ds.map((g) => (g.thu === thu ? { ...g, ...p } : g)));

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('xepCa.gioMoCua')} description={clb.ten} size="lg" focusODau>
      <VungNhap>
      <div className="space-y-3">
        <p className="text-xs text-muted">{t(gio.length === 0 ? 'xepCa.gioChuaKhai' : 'xepCa.gioMoTa')}</p>
        <table className="w-full text-sm">
          <thead>
            <tr className="text-left text-xs text-muted">
              <th className="py-1">{t('xepCa.thuCot')}</th>
              <th className="py-1">{t('xepCa.nghiCaNgay')}</th>
              <th className="py-1">{t('xepCa.moCua')}</th>
              <th className="py-1">{t('xepCa.dongCua')}</th>
              <th className="py-1">{t('xepCa.quaDem')}</th>
            </tr>
          </thead>
          <tbody>
            {ngay.map((g) => (
              <tr key={g.thu} className="border-t border-line">
                <td className="py-1.5 font-medium text-ink">{t(`xepCa.thuDai.${g.thu}`)}</td>
                <td className="py-1.5">
                  <input type="checkbox" aria-label={t('xepCa.nghiCaNgay')} disabled={!sua} checked={g.nghi} onChange={(e) => doi(g.thu, { nghi: e.target.checked })} />
                </td>
                <td className="py-1.5">
                  <input type="time" step={300} aria-label={t('xepCa.moCua')} className="field h-8 w-28 py-1 text-sm" disabled={!sua || g.nghi} value={g.mo ?? ''} onChange={(e) => doi(g.thu, { mo: e.target.value })} />
                </td>
                <td className="py-1.5">
                  <input type="time" step={300} aria-label={t('xepCa.dongCua')} className="field h-8 w-28 py-1 text-sm" disabled={!sua || g.nghi} value={g.dong ?? ''} onChange={(e) => doi(g.thu, { dong: e.target.value })} />
                </td>
                <td className="py-1.5">
                  <input type="checkbox" aria-label={t('xepCa.quaDem')} disabled={!sua || g.nghi} checked={g.quaDem} onChange={(e) => doi(g.thu, { quaDem: e.target.checked })} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {sua ? (
          <Button variant="link" className="min-h-0 px-0 text-xs" onClick={() => setNgay((ds) => { const m = ds[0]; return m ? ds.map((g) => ({ ...m, thu: g.thu })) : ds; })}>
            {t('xepCa.apChoCaTuan')}
          </Button>
        ) : (
          <p className="text-xs text-muted">{t('xepCa.chiQuanLy')}</p>
        )}
        {luu.error ? <p className="text-sm text-bad">{loiXepCa(luu.error, t)}</p> : null}
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={onClose}>
            {t('xepCa.dong')}
          </Button>
          {sua ? (
            <Button
              data-nut-luu
              disabled={luu.isPending}
              onClick={() =>
                luu.mutate(
                  {
                    locationId: clb.id,
                    ngay: ngay.map((g) => (g.nghi ? { thu: g.thu, nghi: true, quaDem: false } : g)),
                  },
                  { onSuccess: onClose },
                )
              }
            >
              {t('xepCa.luu')}
            </Button>
          ) : null}
        </div>
      </div>
      </VungNhap>
    </HopThoai>
  );
}

/* ───────────────────────── Mẫu ca ───────────────────────── */

type FormMau = { id?: string; ma: string; ten: string; batDau: string; ketThuc: string; nghi: string };

export function MauCaDialog({ data, onClose }: { data: BangCa; onClose: () => void }) {
  const t = useT();
  const sua = data.quyen.cauHinh;
  const [form, setForm] = useState<FormMau | null>(null);
  const luu = useLuuMau();
  const moSua = (m?: MauCa) =>
    setForm(
      m
        ? { id: m.id, ma: m.ma, ten: m.ten, batDau: m.batDau, ketThuc: m.ketThuc, nghi: String(m.nghiGiuaCaPhut) }
        : { ma: '', ten: '', batDau: '06:00', ketThuc: '14:00', nghi: '0' },
    );

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('xepCa.mauCa')} description={data.clb.ten} size="lg" focusODau>
      <VungNhap>
      <div className="space-y-3">
        <p className="text-xs text-muted">{t('xepCa.mauMoTa')}</p>
        {data.mau.length === 0 ? (
          <p className="text-sm text-muted">{t('xepCa.chuaCoMau')}</p>
        ) : (
          <ul className="divide-y divide-line rounded-card border border-line">
            {data.mau.map((m) => (
              <li key={m.id} className="flex items-center justify-between gap-2 px-3 py-2 text-sm">
                <span className="min-w-0">
                  <span className="font-semibold text-ink">{m.ten}</span>
                  <span className="ml-2 text-xs text-muted">
                    {m.ma} · {m.batDau}–{m.ketThuc}
                    {m.quaDem ? ' (+1)' : ''}
                    {m.nghiGiuaCaPhut > 0 ? ` · ${t('xepCa.nghiPhut', { so: m.nghiGiuaCaPhut })}` : ''} · {t('xepCa.soCaSapToi', { so: m.soCaSapToi })}
                  </span>
                </span>
                {sua ? (
                  <Button size="sm" variant="ghost" onClick={() => moSua(m)} aria-label={t('xepCa.suaMau')}>
                    <Pencil className="h-3.5 w-3.5" aria-hidden />
                  </Button>
                ) : null}
              </li>
            ))}
          </ul>
        )}

        {sua && !form ? (
          <Button size="sm" variant="subtle" onClick={() => moSua()}>
            <Plus className="h-3.5 w-3.5" aria-hidden />
            {t('xepCa.themMau')}
          </Button>
        ) : null}
        {!sua ? <p className="text-xs text-muted">{t('xepCa.chiQuanLy')}</p> : null}

        {form ? (
          <div className="space-y-3 rounded-card border border-line p-3">
            <div className="grid gap-3 sm:grid-cols-2">
              <FormField label={t('xepCa.maCa')} htmlFor="mc-ma" hint={t('xepCa.codeAutoHint')}>
                <input id="mc-ma" className="field text-sm uppercase" maxLength={30} value={form.ma} onChange={(e) => setForm({ ...form, ma: e.target.value })} />
              </FormField>
              <FormField label={t('xepCa.tenCa')} htmlFor="mc-ten" required>
                <input id="mc-ten" className="field text-sm" maxLength={100} value={form.ten} onChange={(e) => setForm({ ...form, ten: e.target.value })} />
              </FormField>
              <FormField label={t('xepCa.batDau')} htmlFor="mc-bd">
                <input id="mc-bd" type="time" step={300} className="field text-sm" value={form.batDau} onChange={(e) => setForm({ ...form, batDau: e.target.value })} />
              </FormField>
              <FormField label={t('xepCa.ketThuc')} htmlFor="mc-kt" hint={t('xepCa.quaDemGoiY')}>
                <input id="mc-kt" type="time" step={300} className="field text-sm" value={form.ketThuc} onChange={(e) => setForm({ ...form, ketThuc: e.target.value })} />
              </FormField>
              <FormField label={t('xepCa.nghiGiuaCa')} htmlFor="mc-nghi">
                <input id="mc-nghi" type="number" min={0} max={240} step={5} className="field text-sm" value={form.nghi} onChange={(e) => setForm({ ...form, nghi: e.target.value })} />
              </FormField>
            </div>
            {luu.error ? <p className="text-sm text-bad">{loiXepCa(luu.error, t)}</p> : null}
            <div className="flex justify-end gap-2">
              <Button variant="ghost" size="sm" onClick={() => setForm(null)}>
                {t('xepCa.boQua')}
              </Button>
              <Button
                data-nut-luu
                size="sm"
                disabled={luu.isPending || !form.ten.trim()}
                onClick={() =>
                  luu.mutate(
                    {
                      id: form.id,
                      input: {
                        locationId: data.clb.id,
                        ma: form.ma.trim(),
                        ten: form.ten.trim(),
                        batDau: form.batDau,
                        ketThuc: form.ketThuc,
                        /* qua đêm do backend tự nhận khi giờ kết thúc ≤ giờ bắt đầu */
                        quaDem: false,
                        nghiGiuaCaPhut: Number(form.nghi) || 0,
                      },
                    },
                    { onSuccess: () => setForm(null) },
                  )
                }
              >
                {t('xepCa.luu')}
              </Button>
            </div>
          </div>
        ) : null}

        <div className="flex justify-end">
          <Button variant="ghost" onClick={onClose}>
            {t('xepCa.dong')}
          </Button>
        </div>
      </div>
      </VungNhap>
    </HopThoai>
  );
}
