'use client';

import { useId, useMemo, useState, useRef } from 'react';
import { CalendarDays, ChevronLeft, ChevronRight, Pencil, Plus, UserPlus, XCircle } from 'lucide-react';
import { Button, Card, ChonMot, ConfirmDialog, Drawer, FormField, HopThoai, NgayInput, Pagination, Pill, QueryState, Table, Td, Th, toast, VungNhap } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { ApiError } from '@/lib/api';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { addDays, fmtDate, fmtDateTime, mondayOf, toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { lopNhomApi } from './api';
import {
  useBuoiLop,
  useDangKyBuoi,
  useDangKyLop,
  useDanhMucLop,
  useDanhSachLop,
  useHlvLop,
  useHoiVienChon,
  useLenhLop,
  useStudio,
} from './hooks';
import type { BuoiLop, Lop, LuuLopInput, TrangThaiLop } from './types';

/* Quản lý lớp nhóm (CLS-01…03, SRS v2.2 — sau demo 24/10/2026).

   Một lớp = tên, category, HLV đứng lớp, studio, sĩ số tối đa, ngày bắt đầu / kết thúc, lịch tuần (thứ +
   giờ + thời lượng). Lưu lớp là sinh các buổi; sửa lớp sinh lại các buổi tương lai; từng buổi sửa / huỷ
   riêng được. Đăng ký hội viên cả khoá (chi tiết lớp) hoặc từng buổi (lịch tuần): cần gói hội viên có lớp nhóm (Class / Gym + Class)
   đang hiệu lực tại CLB, không vượt sĩ số. */

type Tab = 'lop' | 'lich' | 'danh-muc';
const THU = [1, 2, 3, 4, 5, 6, 7] as const;
const TONE: Record<TrangThaiLop, 'ok' | 'warn' | 'bad' | 'default'> = {
  'sap-dien-ra': 'warn',
  'dang-dien-ra': 'ok',
  'da-ket-thuc': 'default',
  ngung: 'bad',
};

export function LopNhomScreen() {
  const t = useT();
  const user = useSession();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  const [tab, setTab] = useState<Tab>('lop');
  const quanLy = Boolean(locationId) && coQuyenTaiClb(user, 'CLASS_MANAGE', locationId);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap gap-2" role="tablist">
        {(['lop', 'lich', 'danh-muc'] as const).map((x) => (
          <Button key={x} role="tab" aria-selected={tab === x} variant={tab === x ? 'primary' : 'ghost'} onClick={() => setTab(x)}>
            {t(`lopNhom.tab.${x}`)}
          </Button>
        ))}
      </div>
      {!locationId ? <p className="text-xs text-muted">{t('lopNhom.chonClb')}</p> : null}
      {tab === 'lop' ? <TabLop locationId={locationId} quanLy={quanLy} /> : null}
      {tab === 'lich' ? <TabLich locationId={locationId} quanLy={quanLy} dangKy={quanLy || (Boolean(locationId) && coQuyenTaiClb(user, 'CLASS_BOOK', locationId))} /> : null}
      {tab === 'danh-muc' ? <TabDanhMuc locationId={locationId} quanLy={quanLy} /> : null}
    </div>
  );
}

/* ════════════════════════ Tab Lớp ════════════════════════ */

/* Bộ lọc mặc định — hằng ngoài component (useTrangThaiUrl). */
const LOC_LOP = { q: '', danhMucId: '', trangThai: '' };

function TabLop({ locationId, quanLy }: { locationId?: string; quanLy: boolean }) {
  const t = useT();
  /* Trang, số dòng, bộ lọc trên URL (CHUAN_UI §5); ô tìm giữ chữ tại chỗ, ghi URL sau 300ms. */
  const dsUrl = useTrangThaiUrl({ phamVi: locationId ?? '', loc: LOC_LOP });
  const [q, setQ] = useOTimUrl(dsUrl.loc.q, (v) => dsUrl.doiLoc({ q: v }));
  const { danhMucId, trangThai } = dsUrl.loc;
  const setDanhMucId = (v: string) => dsUrl.doiLoc({ danhMucId: v });
  const setTrangThai = (v: string) => dsUrl.doiLoc({ trangThai: v });
  const dm = useDanhMucLop();
  const ds = useDanhSachLop({
    locationId,
    danhMucId: danhMucId || undefined,
    trangThai: trangThai || undefined,
    q: dsUrl.loc.q || undefined,
    page: dsUrl.trang,
    pageSize: dsUrl.kichThuoc,
  });
  const khung = useRef<HTMLDivElement>(null);
  const [sua, setSua] = useState<Lop | 'moi' | null>(null);
  const [xem, setXem] = useState<Lop | null>(null);

  return (
    <>
      <Card className="flex flex-wrap items-end gap-3">
        <FormField label={t('lopNhom.danhMuc')} htmlFor="ln-dm">
          <select id="ln-dm" className="field" value={danhMucId} onChange={(e) => setDanhMucId(e.target.value)}>
            <option value="">{t('lopNhom.tatCa')}</option>
            {(dm.data ?? []).map((d) => (
              <option key={d.id} value={d.id}>
                {d.ten}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('lopNhom.trangThai')} htmlFor="ln-tt">
          <select id="ln-tt" className="field" value={trangThai} onChange={(e) => setTrangThai(e.target.value)}>
            <option value="">{t('lopNhom.tatCa')}</option>
            {(['sap-dien-ra', 'dang-dien-ra', 'da-ket-thuc', 'ngung'] as const).map((s) => (
              <option key={s} value={s}>
                {t(`lopNhom.tt.${s}`)}
              </option>
            ))}
          </select>
        </FormField>
        <div className="flex-1">
          <FormField label={t('lopNhom.tim')} htmlFor="ln-q">
            <input id="ln-q" type="search" className="field min-w-56" value={q} onChange={(e) => setQ(e.target.value)} placeholder={t('lopNhom.timGoiY')} />
          </FormField>
        </div>
        {quanLy ? (
          <Button onClick={() => setSua('moi')}>
            <Plus className="h-4 w-4" aria-hidden />
            {t('lopNhom.taoLop')}
          </Button>
        ) : null}
      </Card>

      <div ref={khung}>
      <Card className="overflow-x-auto p-0">
        <QueryState
          kieu="bang"
          isLoading={ds.isLoading}
          isError={ds.isError}
          error={ds.error}
          isEmpty={(ds.data?.items ?? []).length === 0}
          emptyText={t('lopNhom.trong')}
          onRetry={() => void ds.refetch()}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('lopNhom.tenLop')}</Th>
                <Th>{t('lopNhom.danhMuc')}</Th>
                <Th>{t('lopNhom.lich')}</Th>
                <Th>{t('lopNhom.hlv')}</Th>
                <Th>{t('lopNhom.studio')}</Th>
                <Th>{t('lopNhom.khoa')}</Th>
                <Th className="text-right">{t('lopNhom.siSo')}</Th>
                <Th>{t('lopNhom.trangThai')}</Th>
              </tr>
            </thead>
            <tbody>
              {(ds.data?.items ?? []).map((l) => (
                <tr key={l.id} className="cursor-pointer hover:bg-brand-soft" onClick={() => setXem(l)}>
                  <Td className="font-semibold">{l.ten}</Td>
                  <Td>{l.danhMucTen}</Td>
                  <Td className="text-xs">
                    {l.thu.map((x) => t(`lopNhom.thuNgan.${x}`)).join(', ')} · {l.gioBatDau} · {t('lopNhom.phut', { so: l.thoiLuongPhut })}
                  </Td>
                  <Td>{l.hlvTen}</Td>
                  <Td>{l.studioTen}</Td>
                  <Td className="whitespace-nowrap text-xs">
                    {fmtDate(l.batDau)} → {l.ketThuc ? fmtDate(l.ketThuc) : '—'}
                  </Td>
                  <Td className={cn('text-right tabular-nums', l.soDangKy >= l.siSoToiDa && 'font-bold text-bad')}>
                    {l.soDangKy}/{l.siSoToiDa}
                  </Td>
                  <Td>
                    <Pill tone={TONE[l.trangThai]}>{t(`lopNhom.tt.${l.trangThai}`)}</Pill>
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>
      </div>
      {ds.data ? (
        <Pagination
          page={ds.data.page}
          pageCount={ds.data.totalPages}
          onPageChange={dsUrl.doiTrang}
          tongSo={ds.data.total}
          kichThuoc={dsUrl.kichThuoc}
          onKichThuoc={dsUrl.doiKichThuoc}
          cuonToi={khung}
        />
      ) : null}

      {locationId && sua ? (
        <FormLop
          locationId={locationId}
          lop={sua === 'moi' ? null : sua}
          onDong={() => setSua(null)}
          onXong={(l) => {
            setSua(null);
            setXem(l);
          }}
        />
      ) : null}
      <ChiTietLop
        lop={xem}
        quanLy={quanLy}
        onDong={() => setXem(null)}
        onSua={(l) => {
          setXem(null);
          setSua(l);
        }}
      />
    </>
  );
}

function FormLop({ locationId, lop, onDong, onXong }: { locationId: string; lop: Lop | null; onDong: () => void; onXong: (l: Lop) => void }) {
  const t = useT();
  const uid = useId();
  const dm = useDanhMucLop();
  const studio = useStudio(locationId);
  const hlv = useHlvLop(locationId);
  const homNay = toIsoDate(new Date());
  const [f, setF] = useState<LuuLopInput>({
    ten: lop?.ten ?? '',
    danhMucId: lop?.danhMucId ?? '',
    locationId: lop?.locationId ?? locationId,
    hlvId: lop?.hlvId ?? '',
    studioId: lop?.studioId ?? '',
    siSoToiDa: lop?.siSoToiDa ?? 20,
    batDau: lop?.batDau ?? homNay,
    ketThuc: lop?.ketThuc ?? toIsoDate(addDays(new Date(), 90)),
    gioBatDau: lop?.gioBatDau ?? '18:00',
    thoiLuongPhut: lop?.thoiLuongPhut ?? 60,
    thu: lop?.thu ?? [2, 4, 6],
    ghiChu: lop?.ghiChu ?? '',
    hanHuyPhut: lop?.hanHuyPhut ?? 120,
  });
  const luu = useLenhLop((v: LuuLopInput) => (lop ? lopNhomApi.suaLop(lop.id, v) : lopNhomApi.taoLop(v)));
  const loi = luu.error instanceof ApiError ? luu.error.fieldErrors : {};
  const doi = <K extends keyof LuuLopInput>(k: K, v: LuuLopInput[K]) => setF((x) => ({ ...x, [k]: v }));

  return (
    <HopThoai open onOpenChange={(m) => !m && onDong()} title={lop ? t('lopNhom.suaLop') : t('lopNhom.taoLop')} description={t('lopNhom.formMoTa')} size="lg" focusODau>
      <VungNhap>
      <div className="grid gap-3 md:grid-cols-2">
        <FormField label={t('lopNhom.tenLop')} htmlFor={`${uid}-ten`} required error={loi.ten}>
          <input id={`${uid}-ten`} className="field" value={f.ten} onChange={(e) => doi('ten', e.target.value)} />
        </FormField>
        <FormField label={t('lopNhom.danhMuc')} htmlFor={`${uid}-dm`} required error={loi.danhMucId}>
          <select id={`${uid}-dm`} className="field" value={f.danhMucId} onChange={(e) => doi('danhMucId', e.target.value)}>
            <option value="">{t('lopNhom.chon')}</option>
            {(dm.data ?? []).filter((d) => d.dangDung).map((d) => (
              <option key={d.id} value={d.id}>
                {d.ten}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('lopNhom.hlv')} htmlFor={`${uid}-hlv`} required error={loi.hlvId}>
          <ChonMot
            id={`${uid}-hlv`}
            placeholder={t('lopNhom.chon')}
            giaTri={f.hlvId}
            onChange={(v) => doi('hlvId', v ?? '')}
            muc={(hlv.data ?? []).map((h) => ({ giaTri: h.id, nhan: h.hoTen }))}
          />
        </FormField>
        <FormField label={t('lopNhom.studio')} htmlFor={`${uid}-st`} required error={loi.studioId}>
          <select id={`${uid}-st`} className="field" value={f.studioId} onChange={(e) => doi('studioId', e.target.value)}>
            <option value="">{t('lopNhom.chon')}</option>
            {(studio.data ?? []).map((s) => (
              <option key={s.id} value={s.id}>
                {s.ten} ({t('lopNhom.sucChua', { so: s.sucChua })})
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('lopNhom.siSoToiDa')} htmlFor={`${uid}-ss`} required error={loi.siSoToiDa}>
          <input id={`${uid}-ss`} type="number" min={1} className="field" value={f.siSoToiDa} onChange={(e) => doi('siSoToiDa', Number(e.target.value))} />
        </FormField>
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lopNhom.gioBatDau')} htmlFor={`${uid}-gio`} required error={loi.gioBatDau}>
            <input id={`${uid}-gio`} type="time" className="field" value={f.gioBatDau} onChange={(e) => doi('gioBatDau', e.target.value)} />
          </FormField>
          <FormField label={t('lopNhom.thoiLuong')} htmlFor={`${uid}-tl`} error={loi.thoiLuongPhut}>
            <select id={`${uid}-tl`} className="field" value={f.thoiLuongPhut} onChange={(e) => doi('thoiLuongPhut', Number(e.target.value))}>
              {[30, 45, 60, 75, 90, 120].map((p) => (
                <option key={p} value={p}>
                  {t('lopNhom.phut', { so: p })}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        <FormField label={t('lopNhom.hanHuy')} htmlFor={`${uid}-hh`} error={loi.hanHuyPhut} hint={t('lopNhom.hanHuyGoiY')}>
          <input
            id={`${uid}-hh`}
            type="number"
            min={0}
            max={168}
            step={0.5}
            className="field"
            value={(f.hanHuyPhut ?? 120) / 60}
            onChange={(e) => doi('hanHuyPhut', Math.round(Number(e.target.value) * 60))}
          />
        </FormField>
        <FormField label={t('lopNhom.batDauLop')} htmlFor={`${uid}-bd`} required error={loi.batDau}>
          <NgayInput id={`${uid}-bd`} className="field" value={f.batDau} onChange={(e) => doi('batDau', e.target.value)} />
        </FormField>
        <FormField label={t('lopNhom.ketThucLop')} htmlFor={`${uid}-kt`} required error={loi.ketThuc}>
          <NgayInput id={`${uid}-kt`} className="field" value={f.ketThuc} onChange={(e) => doi('ketThuc', e.target.value)} />
        </FormField>
        <div className="md:col-span-2">
          <p className="mb-1.5 text-xs font-semibold text-muted">
            {t('lopNhom.thuTrongTuan')} <span className="text-bad">*</span>
          </p>
          <div className="flex flex-wrap gap-1.5" role="group" aria-label={t('lopNhom.thuTrongTuan')}>
            {THU.map((x) => {
              const co = f.thu.includes(x);
              return (
                <button
                  key={x}
                  type="button"
                  aria-pressed={co}
                  onClick={() => doi('thu', co ? f.thu.filter((y) => y !== x) : [...f.thu, x].sort())}
                  className={cn(
                    'h-9 min-w-12 rounded-control border px-2 text-sm font-semibold',
                    co ? 'border-brand bg-brand text-white' : 'border-line bg-surface text-ink hover:border-brand',
                  )}
                >
                  {t(`lopNhom.thuNgan.${x}`)}
                </button>
              );
            })}
          </div>
          {loi.thu ? <p className="mt-1 text-xs text-bad">{loi.thu}</p> : null}
        </div>
        <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`}>
          <input id={`${uid}-gc`} className="field" value={f.ghiChu ?? ''} onChange={(e) => doi('ghiChu', e.target.value)} />
        </FormField>
      </div>
      {lop ? <p className="mt-3 text-xs text-muted">{t('lopNhom.suaGhiChu')}</p> : null}
      <div className="mt-4 flex justify-end gap-2 border-t border-line pt-3">
        <Button variant="ghost" onClick={onDong}>
          {t('action.huy')}
        </Button>
        <Button
          data-nut-luu
          disabled={luu.isPending}
          onClick={() =>
            luu.mutate(f, {
              onSuccess: (l) => {
                toast.ok(t(lop ? 'lopNhom.daSua' : 'lopNhom.daTao', { ten: l.ten, so: l.soBuoiConLai }));
                onXong(l);
              },
            })
          }
        >
          {luu.isPending ? t('state.dangLuu') : t('action.luu')}
        </Button>
      </div>
      </VungNhap>
    </HopThoai>
  );
}

function ChiTietLop({ lop, quanLy, onDong, onSua }: { lop: Lop | null; quanLy: boolean; onDong: () => void; onSua: (l: Lop) => void }) {
  const t = useT();
  const user = useSession();
  const dk = useDangKyLop(lop?.id ?? null);
  const [q, setQ] = useState('');
  /* Gõ là lọc, 300ms sau khi dừng gõ — CHUAN_UI §5. */
  const tim = useDebouncedValue(q.trim(), 300);
  const [moThem, setMoThem] = useState(false);
  const [moNgung, setMoNgung] = useState(false);
  const [lyDo, setLyDo] = useState('');
  const dangKyDuoc = Boolean(lop) && (coQuyenTaiClb(user, 'CLASS_BOOK', lop?.locationId) || quanLy);
  const hv = useHoiVienChon(lop?.locationId, tim, moThem);
  const them = useLenhLop((khachId: string) => lopNhomApi.taoDangKy(lop?.id as string, khachId));
  const huy = useLenhLop((id: string) => lopNhomApi.huyDangKy(id));
  const [hoiHuy, setHoiHuy] = useState<{ id: string; khachTen: string } | null>(null);
  const ngung = useLenhLop((v: string) => lopNhomApi.ngungLop(lop?.id as string, v));
  const tuan = useMemo(() => {
    const d = mondayOf(new Date());
    return { tuNgay: toIsoDate(d), denNgay: toIsoDate(addDays(d, 27)) };
  }, []);
  const buoi = useBuoiLop({ locationId: lop?.locationId, ...tuan, lopId: lop?.id }, Boolean(lop));
  const dangKy = (dk.data ?? []).filter((d) => d.trangThai === 'registered');
  const conCho = lop ? lop.siSoToiDa - dangKy.length : 0;

  return (
    <Drawer open={lop !== null} onOpenChange={(m) => !m && onDong()} title={lop?.ten ?? ''} description={lop ? `${lop.danhMucTen ?? ''} · ${lop.locationTen}` : undefined} className="max-w-2xl">
      {lop ? (
        <div className="space-y-4 text-sm">
          <div className="flex flex-wrap items-center gap-2">
            <Pill tone={TONE[lop.trangThai]}>{t(`lopNhom.tt.${lop.trangThai}`)}</Pill>
            <Pill>{t('lopNhom.siSoText', { so: dangKy.length, toiDa: lop.siSoToiDa })}</Pill>
            <span className="text-xs text-muted">{t('lopNhom.soBuoiText', { tong: lop.soBuoi, con: lop.soBuoiConLai })}</span>
          </div>
          <dl className="grid grid-cols-[9rem_1fr] gap-x-3 gap-y-1">
            <dt className="text-muted">{t('lopNhom.hlv')}</dt>
            <dd>{lop.hlvTen}</dd>
            <dt className="text-muted">{t('lopNhom.studio')}</dt>
            <dd>{lop.studioTen}</dd>
            <dt className="text-muted">{t('lopNhom.lich')}</dt>
            <dd>
              {lop.thu.map((x) => t(`lopNhom.thuNgan.${x}`)).join(', ')} · {lop.gioBatDau} · {t('lopNhom.phut', { so: lop.thoiLuongPhut })}
            </dd>
            <dt className="text-muted">{t('lopNhom.khoa')}</dt>
            <dd>
              {fmtDate(lop.batDau)} → {lop.ketThuc ? fmtDate(lop.ketThuc) : '—'}
            </dd>
            {lop.ghiChu ? (
              <>
                <dt className="text-muted">{t('chung.ghiChu')}</dt>
                <dd>{lop.ghiChu}</dd>
              </>
            ) : null}
          </dl>
          {quanLy && lop.trangThai !== 'ngung' ? (
            <div className="flex gap-2">
              <Button variant="ghost" size="sm" onClick={() => onSua(lop)}>
                <Pencil className="h-4 w-4" aria-hidden />
                {t('lopNhom.suaLop')}
              </Button>
              <Button variant="danger" size="sm" onClick={() => setMoNgung(true)}>
                <XCircle className="h-4 w-4" aria-hidden />
                {t('lopNhom.ngungLop')}
              </Button>
            </div>
          ) : null}

          <section className="space-y-2">
            <div className="flex items-center justify-between">
              <h3 className="font-semibold text-ink">{t('lopNhom.hocVien', { so: dangKy.length })}</h3>
              {dangKyDuoc && (lop.trangThai === 'dang-dien-ra' || lop.trangThai === 'sap-dien-ra') ? (
                <Button size="sm" onClick={() => setMoThem(true)} disabled={conCho <= 0}>
                  <UserPlus className="h-4 w-4" aria-hidden />
                  {conCho <= 0 ? t('lopNhom.daDay') : t('lopNhom.dangKyHoiVien')}
                </Button>
              ) : null}
            </div>
            <QueryState isLoading={dk.isLoading} isError={dk.isError} error={dk.error} isEmpty={dangKy.length === 0} emptyText={t('lopNhom.chuaCoHocVien')}>
              <ul className="divide-y divide-line rounded-control border border-line">
                {dangKy.map((d) => (
                  <li key={d.id} className="flex items-center gap-2 px-3 py-2">
                    <span className="min-w-0 flex-1">
                      <span className="font-medium text-ink">{d.khachTen}</span>{' '}
                      <span className="text-xs text-muted">{[d.maKhach, d.soDienThoai, d.maGoi].filter(Boolean).join(' · ')}</span>
                      <span className="block text-xs text-muted">{t('lopNhom.dangKyLuc', { luc: fmtDateTime(d.dangKyLuc), nguoi: d.nguoiDangKy ?? '' })}</span>
                    </span>
                    {dangKyDuoc ? (
                      <Button size="sm" variant="ghost" disabled={huy.isPending} onClick={() => setHoiHuy(d)}>
                        {t('lopNhom.huyDangKy')}
                      </Button>
                    ) : null}
                  </li>
                ))}
              </ul>
            </QueryState>
          </section>

          <section className="space-y-2">
            <h3 className="font-semibold text-ink">{t('lopNhom.buoiSapToi')}</h3>
            <ul className="space-y-1">
              {(buoi.data ?? []).slice(0, 12).map((b) => (
                <li key={b.id} className="flex items-center gap-2 text-xs">
                  <span className="w-36">{fmtDateTime(b.batDau)}</span>
                  <span className="flex-1 text-muted">
                    {b.hlvTen} · {b.studioTen}
                  </span>
                  {b.trangThai === 'cancelled' ? <Pill tone="bad">{t('lopNhom.daHuyBuoi')}</Pill> : null}
                </li>
              ))}
            </ul>
          </section>

          <ConfirmDialog
            open={hoiHuy !== null}
            onOpenChange={(o) => !o && setHoiHuy(null)}
            title={t('lopNhom.huyDangKy')}
            description={hoiHuy ? `${hoiHuy.khachTen} · ${lop?.ten ?? ''}` : undefined}
            confirmLabel={t('lopNhom.huyDangKy')}
            danger
            pending={huy.isPending}
            onConfirm={() =>
              hoiHuy &&
              huy.mutate(hoiHuy.id, {
                onSuccess: () => {
                  setHoiHuy(null);
                  toast.ok(t('lopNhom.daHuyDangKy'));
                },
              })
            }
          />

          <HopThoai open={moThem} onOpenChange={setMoThem} title={t('lopNhom.dangKyHoiVien')} description={t('lopNhom.dangKyMoTa', { con: conCho })}>
            <div className="space-y-3">
              <input type="search" className="field w-full" value={q} onChange={(e) => setQ(e.target.value)} placeholder={t('lopNhom.timHoiVien')} aria-label={t('lopNhom.timHoiVien')} />
              <QueryState isLoading={hv.isLoading} isError={hv.isError} error={hv.error} isEmpty={(hv.data ?? []).length === 0} emptyText={t('lopNhom.khongCoHoiVien')}>
                <ul className="max-h-72 divide-y divide-line overflow-y-auto rounded-control border border-line">
                  {(hv.data ?? []).map((h) => {
                    const daCo = dangKy.some((d) => d.khachId === h.khachId);
                    return (
                      <li key={h.khachId} className="flex items-center gap-2 px-3 py-2 text-sm">
                        <span className="min-w-0 flex-1">
                          <span className="font-medium text-ink">{h.hoTen}</span>{' '}
                          <span className="text-xs text-muted">{[h.maKhach, h.soDienThoai].filter(Boolean).join(' · ')}</span>
                          <span className="block text-xs text-muted">
                            {h.tenGoi} {h.maGoi} {h.hetHan ? `· ${t('lopNhom.hetHan', { ngay: fmtDate(h.hetHan) })}` : ''}
                          </span>
                        </span>
                        <Button
                          size="sm"
                          disabled={daCo || them.isPending || conCho <= 0}
                          onClick={() => them.mutate(h.khachId, { onSuccess: () => toast.ok(t('lopNhom.daDangKy', { ten: h.hoTen })) })}
                        >
                          {daCo ? t('lopNhom.daCo') : t('lopNhom.dangKy')}
                        </Button>
                      </li>
                    );
                  })}
                </ul>
              </QueryState>
            </div>
          </HopThoai>

          <HopThoai open={moNgung} onOpenChange={setMoNgung} title={t('lopNhom.ngungLop')} description={t('lopNhom.ngungMoTa')}>
            <div className="space-y-3">
              <textarea className="field min-h-20" value={lyDo} onChange={(e) => setLyDo(e.target.value)} placeholder={t('lopNhom.lyDo')} />
              <div className="flex justify-end gap-2">
                <Button variant="ghost" onClick={() => setMoNgung(false)}>
                  {t('action.huy')}
                </Button>
                <Button
                  variant="danger"
                  disabled={!lyDo.trim() || ngung.isPending}
                  onClick={() =>
                    ngung.mutate(lyDo.trim(), {
                      onSuccess: () => {
                        setMoNgung(false);
                        onDong();
                      },
                    })
                  }
                >
                  {t('lopNhom.ngungLop')}
                </Button>
              </div>
            </div>
          </HopThoai>
        </div>
      ) : null}
    </Drawer>
  );
}

/* ════════════════════════ Tab Lịch tuần ════════════════════════ */

function TabLich({ locationId, quanLy, dangKy }: { locationId?: string; quanLy: boolean; dangKy: boolean }) {
  const t = useT();
  const [dau, setDau] = useState(() => mondayOf(new Date()));
  const tuNgay = toIsoDate(dau);
  const denNgay = toIsoDate(addDays(dau, 6));
  const q = useBuoiLop({ locationId, tuNgay, denNgay });
  const [sua, setSua] = useState<BuoiLop | null>(null);
  const ngay = THU.map((_, i) => addDays(dau, i));

  return (
    <>
      <Card className="flex items-center gap-2">
        <Button variant="ghost" size="sm" onClick={() => setDau(addDays(dau, -7))} aria-label={t('lopNhom.tuanTruoc')}>
          <ChevronLeft className="h-4 w-4" aria-hidden />
        </Button>
        <span className="flex items-center gap-1 text-sm font-semibold">
          <CalendarDays className="h-4 w-4" aria-hidden />
          {fmtDate(dau)} – {fmtDate(addDays(dau, 6))}
        </span>
        <Button variant="ghost" size="sm" onClick={() => setDau(addDays(dau, 7))} aria-label={t('lopNhom.tuanSau')}>
          <ChevronRight className="h-4 w-4" aria-hidden />
        </Button>
        <Button variant="ghost" size="sm" onClick={() => setDau(mondayOf(new Date()))}>
          {t('lopNhom.tuanNay')}
        </Button>
      </Card>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        <div className="grid gap-3 md:grid-cols-7">
          {ngay.map((d, i) => {
            const iso = toIsoDate(d);
            const buoi = (q.data ?? []).filter((b) => toIsoDate(new Date(b.batDau)) === iso);
            return (
              <Card key={iso} className="space-y-2 p-2">
                <p className="text-xs font-bold text-ink">
                  {t(`lopNhom.thuNgan.${i + 1}`)} {fmtDate(d)}
                </p>
                {buoi.length === 0 ? <p className="text-xs text-muted">—</p> : null}
                {buoi.map((b) => (
                  <button
                    key={b.id}
                    type="button"
                    disabled={!dangKy || b.trangThai !== 'scheduled'}
                    onClick={() => setSua(b)}
                    className={cn(
                      'block w-full rounded-control border px-2 py-1 text-left text-xs',
                      b.trangThai === 'cancelled' ? 'border-line bg-pill-bad-bg line-through opacity-70' : 'border-brand/40 bg-brand-soft hover:border-brand',
                    )}
                  >
                    <span className="block font-semibold text-ink">
                      {new Date(b.batDau).toTimeString().slice(0, 5)} {b.ten}
                    </span>
                    <span className="block text-muted">
                      {b.hlvTen} · {b.studioTen}
                    </span>
                    <span className="block text-muted">{t('lopNhom.siSoText', { so: b.soDangKy, toiDa: b.siSoToiDa })}</span>
                  </button>
                ))}
              </Card>
            );
          })}
        </div>
      </QueryState>
      {sua && locationId ? <SuaBuoi buoi={sua} locationId={locationId} quanLy={quanLy} onDong={() => setSua(null)} /> : null}
    </>
  );
}

function SuaBuoi({ buoi, locationId, quanLy, onDong }: { buoi: BuoiLop; locationId: string; quanLy: boolean; onDong: () => void }) {
  const t = useT();
  const studio = useStudio(locationId);
  const hlv = useHlvLop(locationId);
  const bd = new Date(buoi.batDau);
  const [ngay, setNgay] = useState(toIsoDate(bd));
  const [gio, setGio] = useState(bd.toTimeString().slice(0, 5));
  const [tl, setTl] = useState(Math.round((Date.parse(buoi.ketThuc) - Date.parse(buoi.batDau)) / 60000));
  const [hlvId, setHlvId] = useState(buoi.hlvId ?? '');
  const [studioId, setStudioId] = useState(buoi.studioId ?? '');
  const [lyDo, setLyDo] = useState('');
  const luu = useLenhLop(() =>
    lopNhomApi.suaBuoi(buoi.id, {
      batDau: new Date(`${ngay}T${gio}`).toISOString(),
      thoiLuongPhut: tl,
      hlvId: hlvId || undefined,
      studioId: studioId || undefined,
    }),
  );
  const huy = useLenhLop(() => lopNhomApi.huyBuoi(buoi.id, lyDo.trim()));
  const loi = luu.error instanceof ApiError ? luu.error.fieldErrors : {};

  return (
    <HopThoai open onOpenChange={(m) => !m && onDong()} title={t(quanLy ? 'lopNhom.suaBuoi' : 'lopNhom.buoiTieuDe', { ten: buoi.ten })} description={fmtDateTime(buoi.batDau)} size="lg" focusODau>
      <HocVienBuoi buoi={buoi} />
      {quanLy ? (
      <VungNhap>
      <div className="grid gap-3 md:grid-cols-2">
        <FormField label={t('lopNhom.ngay')} htmlFor="sb-ngay" error={loi.batDau}>
          <NgayInput id="sb-ngay" className="field" value={ngay} onChange={(e) => setNgay(e.target.value)} />
        </FormField>
        <FormField label={t('lopNhom.gioBatDau')} htmlFor="sb-gio">
          <input id="sb-gio" type="time" className="field" value={gio} onChange={(e) => setGio(e.target.value)} />
        </FormField>
        <FormField label={t('lopNhom.thoiLuong')} htmlFor="sb-tl" error={loi.thoiLuongPhut}>
          <input id="sb-tl" type="number" min={15} max={240} className="field" value={tl} onChange={(e) => setTl(Number(e.target.value))} />
        </FormField>
        <FormField label={t('lopNhom.hlv')} htmlFor="sb-hlv" error={loi.hlvId}>
          <ChonMot
            id="sb-hlv"
            giaTri={hlvId}
            onChange={(v) => setHlvId(v ?? '')}
            muc={(hlv.data ?? []).map((h) => ({ giaTri: h.id, nhan: h.hoTen }))}
          />
        </FormField>
        <FormField label={t('lopNhom.studio')} htmlFor="sb-st" error={loi.studioId}>
          <select id="sb-st" className="field" value={studioId} onChange={(e) => setStudioId(e.target.value)}>
            {(studio.data ?? []).map((s) => (
              <option key={s.id} value={s.id}>
                {s.ten}
              </option>
            ))}
          </select>
        </FormField>
      </div>
      <div className="mt-3 flex justify-end gap-2">
        <Button data-nut-luu disabled={luu.isPending} onClick={() => luu.mutate(undefined, { onSuccess: () => { toast.ok(t('lopNhom.daSuaBuoi')); onDong(); } })}>
          {t('action.luu')}
        </Button>
      </div>
      <div className="mt-4 space-y-2 border-t border-line pt-3">
        <p className="text-xs font-semibold text-muted">{t('lopNhom.huyBuoi')}</p>
        <div className="flex gap-2">
          {/* Ô lý do có nhãn (không chỉ placeholder); Enter ở đây không lưu buổi — nút Huỷ buổi bấm riêng. */}
          <input className="field flex-1" data-enter="rieng" value={lyDo} onChange={(e) => setLyDo(e.target.value)} placeholder={t('lopNhom.lyDo')} aria-label={t('lopNhom.lyDo')} />
          <Button variant="danger" disabled={!lyDo.trim() || huy.isPending} onClick={() => huy.mutate(undefined, { onSuccess: () => { toast.ok(t('lopNhom.daHuyBuoi')); onDong(); } })}>
            {t('lopNhom.huyBuoi')}
          </Button>
        </div>
      </div>
      </VungNhap>
      ) : null}
    </HopThoai>
  );
}

/** Học viên của một buổi: cả khoá (chỉ xem, huỷ ở chi tiết lớp) và đăng ký riêng buổi này. */
function HocVienBuoi({ buoi }: { buoi: BuoiLop }) {
  const t = useT();
  const ds = useDangKyBuoi(buoi.id);
  const [q, setQ] = useState('');
  const tim = useDebouncedValue(q.trim(), 300);
  const [moThem, setMoThem] = useState(false);
  const [hoiHuy, setHoiHuy] = useState<{ id: string; khachTen: string } | null>(null);
  const hv = useHoiVienChon(buoi.locationId, tim, moThem);
  const them = useLenhLop((khachId: string) => lopNhomApi.taoDangKyBuoi(buoi.id, khachId));
  const huy = useLenhLop((id: string) => lopNhomApi.huyDangKy(id));
  const hocVien = (ds.data ?? []).filter((d) => d.trangThai === 'registered');
  const conCho = buoi.siSoToiDa - hocVien.length;
  const [chuaBatDau] = useState(() => Date.parse(buoi.batDau) > Date.now());

  return (
    <section className="mb-4 space-y-2 border-b border-line pb-3 text-sm">
      <div className="flex items-center justify-between gap-2">
        <h3 className="font-semibold text-ink">{t('lopNhom.hocVienBuoi', { so: hocVien.length, toiDa: buoi.siSoToiDa })}</h3>
        {chuaBatDau ? (
          <Button size="sm" onClick={() => setMoThem((x) => !x)} disabled={conCho <= 0}>
            <UserPlus className="h-4 w-4" aria-hidden />
            {conCho <= 0 ? t('lopNhom.daDay') : t('lopNhom.themBuoiNay')}
          </Button>
        ) : null}
      </div>
      {moThem && conCho > 0 ? (
        <div className="space-y-2">
          <input type="search" className="field w-full" value={q} onChange={(e) => setQ(e.target.value)} placeholder={t('lopNhom.timHoiVien')} aria-label={t('lopNhom.timHoiVien')} />
          {/* Lỗi không gắn ô đã báo bằng toast (useLenhLop); ở đây chỉ lỗi gắn hội viên (NOT_ELIGIBLE). */}
          {them.error instanceof ApiError && them.error.fieldErrors.khachId ? <p className="text-xs text-bad">{them.error.fieldErrors.khachId}</p> : null}
          <QueryState isLoading={hv.isLoading} isError={hv.isError} error={hv.error} isEmpty={(hv.data ?? []).length === 0} emptyText={t('lopNhom.khongCoHoiVien')}>
            <ul className="max-h-52 divide-y divide-line overflow-y-auto rounded-control border border-line">
              {(hv.data ?? []).map((h) => {
                const daCo = hocVien.some((d) => d.khachId === h.khachId);
                return (
                  <li key={h.khachId} className="flex items-center gap-2 px-3 py-2">
                    <span className="min-w-0 flex-1">
                      <span className="font-medium text-ink">{h.hoTen}</span>{' '}
                      <span className="text-xs text-muted">{[h.maKhach, h.soDienThoai].filter(Boolean).join(' · ')}</span>
                    </span>
                    <Button size="sm" disabled={daCo || them.isPending} onClick={() => them.mutate(h.khachId, { onSuccess: () => toast.ok(t('lopNhom.daDangKy', { ten: h.hoTen })) })}>
                      {daCo ? t('lopNhom.daCo') : t('lopNhom.dangKy')}
                    </Button>
                  </li>
                );
              })}
            </ul>
          </QueryState>
        </div>
      ) : null}
      <QueryState isLoading={ds.isLoading} isError={ds.isError} error={ds.error} isEmpty={hocVien.length === 0} emptyText={t('lopNhom.chuaCoHocVien')}>
        <ul className="max-h-52 divide-y divide-line overflow-y-auto rounded-control border border-line">
          {hocVien.map((d) => (
            <li key={d.id} className="flex items-center gap-2 px-3 py-2">
              <span className="min-w-0 flex-1">
                <span className="font-medium text-ink">{d.khachTen}</span>{' '}
                <span className="text-xs text-muted">{[d.maKhach, d.soDienThoai].filter(Boolean).join(' · ')}</span>
              </span>
              {d.buoiId ? (
                <Button size="sm" variant="ghost" disabled={huy.isPending} onClick={() => setHoiHuy(d)}>
                  {t('lopNhom.huyDangKy')}
                </Button>
              ) : (
                <Pill>{t('lopNhom.caKhoa')}</Pill>
              )}
            </li>
          ))}
        </ul>
      </QueryState>
      <ConfirmDialog
        open={hoiHuy !== null}
        onOpenChange={(o) => !o && setHoiHuy(null)}
        title={t('lopNhom.huyDangKy')}
        description={hoiHuy ? `${hoiHuy.khachTen} · ${buoi.ten} · ${fmtDateTime(buoi.batDau)}` : undefined}
        confirmLabel={t('lopNhom.huyDangKy')}
        danger
        pending={huy.isPending}
        onConfirm={() =>
          hoiHuy &&
          huy.mutate(hoiHuy.id, {
            onSuccess: () => {
              setHoiHuy(null);
              toast.ok(t('lopNhom.daHuyDangKy'));
            },
          })
        }
      />
    </section>
  );
}

/* ════════════════════════ Tab Category & studio ════════════════════════ */

function TabDanhMuc({ locationId, quanLy }: { locationId?: string; quanLy: boolean }) {
  const t = useT();
  const dm = useDanhMucLop();
  const studio = useStudio(locationId);
  const [tenDm, setTenDm] = useState('');
  const [tenSt, setTenSt] = useState('');
  const [sucChua, setSucChua] = useState(30);
  const taoDm = useLenhLop((ten: string) => lopNhomApi.taoDanhMuc(ten));
  const doiDm = useLenhLop((v: { id: string; ten: string; dangDung: boolean }) => lopNhomApi.suaDanhMuc(v.id, v.ten, v.dangDung));
  const taoSt = useLenhLop(() => lopNhomApi.taoStudio({ locationId: locationId as string, ten: tenSt.trim(), sucChua }));

  return (
    <div className="grid gap-4 md:grid-cols-2">
      <Card className="space-y-3">
        <h3 className="font-semibold text-ink">{t('lopNhom.danhMucLop')}</h3>
        {quanLy ? (
          <form
            className="flex gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              if (tenDm.trim()) taoDm.mutate(tenDm.trim(), { onSuccess: () => setTenDm('') });
            }}
          >
            <input className="field flex-1" value={tenDm} onChange={(e) => setTenDm(e.target.value)} placeholder={t('lopNhom.tenDanhMuc')} aria-label={t('lopNhom.tenDanhMuc')} />
            <Button type="submit" size="icon" className="max-xl:h-11 max-xl:w-11 h-10 w-10" aria-label={`${t('action.them')} · ${t('lopNhom.tenDanhMuc')}`} disabled={taoDm.isPending}>
              <Plus className="h-4 w-4" aria-hidden />
            </Button>
          </form>
        ) : null}
        <ul className="divide-y divide-line">
          {(dm.data ?? []).map((d) => (
            <li key={d.id} className="flex items-center gap-2 py-1.5 text-sm">
              <span className={cn('flex-1', !d.dangDung && 'text-muted line-through')}>{d.ten}</span>
              {quanLy ? (
                <Button size="sm" variant="ghost" onClick={() => doiDm.mutate({ id: d.id, ten: d.ten, dangDung: !d.dangDung })}>
                  {d.dangDung ? t('lopNhom.ngungDung') : t('lopNhom.dungLai')}
                </Button>
              ) : null}
            </li>
          ))}
        </ul>
      </Card>
      <Card className="space-y-3">
        <h3 className="font-semibold text-ink">{t('lopNhom.studioClb')}</h3>
        {quanLy && locationId ? (
          <form
            className="flex gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              if (tenSt.trim()) taoSt.mutate(undefined, { onSuccess: () => setTenSt('') });
            }}
          >
            <input className="field flex-1" value={tenSt} onChange={(e) => setTenSt(e.target.value)} placeholder={t('lopNhom.tenStudio')} aria-label={t('lopNhom.tenStudio')} />
            <input type="number" min={1} className="field w-24" value={sucChua} onChange={(e) => setSucChua(Number(e.target.value))} aria-label={t('lopNhom.sucChuaNhan')} />
            <Button type="submit" size="icon" className="max-xl:h-11 max-xl:w-11 h-10 w-10" aria-label={`${t('action.them')} · ${t('lopNhom.tenStudio')}`} disabled={taoSt.isPending}>
              <Plus className="h-4 w-4" aria-hidden />
            </Button>
          </form>
        ) : null}
        <ul className="divide-y divide-line">
          {(studio.data ?? []).map((s) => (
            <li key={s.id} className="flex items-center gap-2 py-1.5 text-sm">
              <span className="flex-1">{s.ten}</span>
              <span className="font-mono text-xs text-muted">{s.ma}</span>
              <span className="text-xs text-muted">{t('lopNhom.sucChua', { so: s.sucChua })}</span>
            </li>
          ))}
        </ul>
      </Card>
    </div>
  );
}
