'use client';

import { useState } from 'react';
import Link from 'next/link';
import { Building2, CalendarClock, Crosshair, MapPin, Plus } from 'lucide-react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, ConfirmDialog, Drawer, FormField, HopThoai, PageHeader, Pill, QueryState, Table, Td, Th, toast, VungNhap } from '@/components/ui';
import { GioMoCuaDialog } from '@/features/nhan-vien';
import { ApiError } from '@/lib/api';
import { currentPosition, mapLink } from '@/lib/geo';
import { keys } from '@/lib/query/keys';
import { useMotLuot } from '@/lib/query/motLuot';
import { clbApi, type ClbChiTiet, type SuaClbInput, type TaoClbInput } from './clb';

/* Quản lý CLB (SRS SYS-02, màn hình số 2) — Quản trị viên (ADMIN hoặc BRANCH_MANAGE).

   Danh mục CLB: mã (không đổi sau khi tạo), tên, địa chỉ, điện thoại, múi giờ, bật / tắt; tài khoản
   nhận chuyển khoản (VietQR); giờ hoạt động (dùng chung hộp thoại với Xếp ca, Lịch PT chặn đặt ngoài
   giờ); gói / dịch vụ đang bán được ở CLB (sửa ở màn Sản phẩm); phạm vi truy cập — tài khoản có vai
   trò ở CLB (sửa ở màn Tài khoản). Backend chặn tắt CLB còn lịch sắp tới hoặc CLB hoạt động cuối cùng.
   Position for phone punches: taken from the GPS of the device used at the club, plus the punch radius. */

const MUI_GIO = ['Asia/Ho_Chi_Minh', 'Asia/Bangkok', 'Asia/Singapore', 'Asia/Tokyo', 'UTC'];

function loiCua(err: unknown, t: (k: string) => string): string | null {
  if (!err) return null;
  if (err instanceof ApiError) {
    const o = Object.values(err.fieldErrors);
    return o.length > 0 ? o.join(' ') : err.message;
  }
  return t('loi.khongLuuDuoc');
}

function useLenhClb<V>(goi: (v: V) => Promise<ClbChiTiet>, khoa: string) {
  const qc = useQueryClient();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async () => {
        await Promise.all([
          /* Hồ sơ phiên mang theo tài khoản nhận của từng CLB. Làm mới ngay sau khi lưu
             để màn thu tiền đang mở không phải đợi hết staleTime hoặc đăng nhập lại. */
          qc.invalidateQueries({ queryKey: keys.session }),
          qc.invalidateQueries({ queryKey: keys.clb.all }),
          qc.invalidateQueries({ queryKey: keys.xepCa.all }),
          qc.invalidateQueries({ queryKey: keys.lichPt.all }),
        ]);
        toast.ok(t(khoa));
      },
    }),
  );
}

export function ClbScreen() {
  const t = useT();
  const q = useQuery({ queryKey: keys.clb.ds(), queryFn: clbApi.danhSach, placeholderData: keepPreviousData });
  const [chon, setChon] = useState<string | null>(null);
  const [moTao, setMoTao] = useState(false);

  return (
    <div className="space-y-4">
      <PageHeader
        title={t('clb.tieuDe')}
        description={t('clb.moTa')}
        actions={
          <Button onClick={() => setMoTao(true)}>
            <Plus className="h-4 w-4" aria-hidden />
            {t('clb.them')}
          </Button>
        }
      />
      <Card className="p-0">
        <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
          <Table>
            <thead>
              <tr>
                <Th>{t('clb.cot.ma')}</Th>
                <Th tieuDeThe>{t('clb.cot.ten')}</Th>
                <Th>{t('clb.cot.diaChi')}</Th>
                <Th align="right">{t('clb.cot.nhanVien')}</Th>
                <Th align="right">{t('clb.cot.taiKhoan')}</Th>
                <Th>{t('clb.cot.gio')}</Th>
                <Th align="right">{t('clb.cot.goi')}</Th>
                <Th>{t('clb.cot.tkNhan')}</Th>
                <Th>{t('clb.cot.trangThai')}</Th>
              </tr>
            </thead>
            <tbody>
              {(q.data ?? []).map((c) => (
                <tr key={c.id} className="cursor-pointer hover:bg-brand-tint" onClick={() => setChon(c.id)}>
                  <Td className="font-mono text-xs">{c.ma}</Td>
                  <Td className="font-medium">{c.ten}</Td>
                  <Td className="max-w-64 truncate text-muted">{c.diaChi ?? '—'}</Td>
                  <Td align="right">{c.soNhanVien}</Td>
                  <Td align="right">{c.soTaiKhoan}</Td>
                  <Td>
                    {c.soNgayKhaiGio >= 7 ? (
                      <Pill tone="ok">{t('clb.gioDu')}</Pill>
                    ) : (
                      <Pill tone="warn">{t('clb.gioChuaKhai')}</Pill>
                    )}
                  </Td>
                  <Td align="right">{c.soGoiKhaDung}</Td>
                  <Td>{c.coTaiKhoanNhan ? <Pill tone="ok">{t('clb.co')}</Pill> : <span className="text-muted">—</span>}</Td>
                  <Td>{c.hoatDong ? <Pill tone="ok">{t('clb.hoatDong')}</Pill> : <Pill tone="bad">{t('clb.daTat')}</Pill>}</Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>
      {chon ? <ClbDrawer id={chon} onClose={() => setChon(null)} /> : null}
      {moTao ? <TaoClbDialog onClose={() => setMoTao(false)} onTao={(id) => setChon(id)} /> : null}
    </div>
  );
}

/* ───────────────────────── Tạo CLB ───────────────────────── */

function TaoClbDialog({ onClose, onTao }: { onClose: () => void; onTao: (id: string) => void }) {
  const t = useT();
  const [f, setF] = useState<TaoClbInput>({ ma: '', ten: '', diaChi: '', dienThoai: '', muiGio: MUI_GIO[0] });
  const tao = useLenhClb((v: TaoClbInput) => clbApi.tao(v), 'clb.tb.daTao');
  const loi = loiCua(tao.error, t);
  return (
    <HopThoai
      open
      onOpenChange={(o) => (!o ? onClose() : undefined)}
      title={t('clb.them')}
      description={t('clb.themMoTa')}
      size="lg"
      focusODau
      chuaLuu={Boolean(f.ma.trim() || f.ten.trim() || f.diaChi?.trim() || f.dienThoai?.trim()) && !tao.isPending}
    >
      <VungNhap className="space-y-3">
        <div className="grid gap-3 sm:grid-cols-2">
          <FormField label={t('clb.cot.ma')} htmlFor="clb-ma" required hint={t('clb.maGoiY')}>
            <input id="clb-ma" className="field text-sm uppercase" maxLength={30} value={f.ma} onChange={(e) => setF({ ...f, ma: e.target.value })} />
          </FormField>
          <FormField label={t('clb.cot.ten')} htmlFor="clb-ten" required>
            <input id="clb-ten" className="field text-sm" maxLength={150} value={f.ten} onChange={(e) => setF({ ...f, ten: e.target.value })} />
          </FormField>
          <div className="sm:col-span-2">
            <FormField label={t('clb.cot.diaChi')} htmlFor="clb-dc">
              <input id="clb-dc" className="field text-sm" maxLength={500} value={f.diaChi} onChange={(e) => setF({ ...f, diaChi: e.target.value })} />
            </FormField>
          </div>
          <FormField label={t('clb.dienThoai')} htmlFor="clb-dt">
            <input id="clb-dt" className="field text-sm" maxLength={30} value={f.dienThoai} onChange={(e) => setF({ ...f, dienThoai: e.target.value })} />
          </FormField>
          <FormField label={t('clb.muiGio')} htmlFor="clb-tz">
            <select id="clb-tz" className="field text-sm" value={f.muiGio} onChange={(e) => setF({ ...f, muiGio: e.target.value })}>
              {MUI_GIO.map((z) => (
                <option key={z} value={z}>
                  {z}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        {loi ? <p className="text-sm text-bad">{loi}</p> : null}
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={onClose}>
            {t('xepCa.dong')}
          </Button>
          <Button
            data-nut-luu
            disabled={tao.isPending || !f.ma.trim() || !f.ten.trim()}
            onClick={() =>
              tao.mutate(f, {
                onSuccess: (kq) => {
                  onClose();
                  onTao(kq.clb.id);
                },
              })
            }
          >
            {t('clb.taoNut')}
          </Button>
        </div>
      </VungNhap>
    </HopThoai>
  );
}

/* ───────────────────────── Chi tiết / sửa ───────────────────────── */

function ClbDrawer({ id, onClose }: { id: string; onClose: () => void }) {
  const t = useT();
  const q = useQuery({ queryKey: keys.clb.chiTiet(id), queryFn: () => clbApi.chiTiet(id) });
  const d = q.data;
  return (
    <Drawer open size="lg" onOpenChange={(o) => (!o ? onClose() : undefined)} title={d ? d.clb.ten : t('clb.tieuDe')} description={d ? `${d.clb.ma} · ${d.clb.muiGio}` : undefined}>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {d ? <NoiDung key={`${d.clb.id}-${d.clb.hoatDong}`} d={d} /> : null}
      </QueryState>
    </Drawer>
  );
}

function NoiDung({ d }: { d: ClbChiTiet }) {
  const t = useT();
  const c = d.clb;
  const sua = useLenhClb((v: SuaClbInput) => clbApi.sua(c.id, v), 'clb.tb.daLuu');
  const [f, setF] = useState({ ten: c.ten, diaChi: c.diaChi ?? '', dienThoai: c.dienThoai ?? '', muiGio: c.muiGio });
  const [nh, setNh] = useState({ bin: d.nganHang?.bin ?? '', so: d.nganHang?.soTaiKhoan ?? '', ten: d.nganHang?.tenTaiKhoan ?? '' });
  const [hoiTat, setHoiTat] = useState(false);
  const [moGio, setMoGio] = useState(false);
  const [banKinh, setBanKinh] = useState(String(c.punchRadiusMeters));
  const [hoiGps, setHoiGps] = useState(false);
  const [dangLay, setDangLay] = useState(false);
  const [doChinhXac, setDoChinhXac] = useState<number | null>(null);
  const coViTri = c.latitude != null && c.longitude != null;
  const loi = loiCua(sua.error, t);

  async function layGps() {
    setHoiGps(false);
    setDangLay(true);
    try {
      const f = await currentPosition();
      setDoChinhXac(Math.round(f.accuracy));
      sua.mutate({ latitude: f.latitude, longitude: f.longitude });
    } catch (e) {
      toast.error(t((e as Error).message));
    } finally {
      setDangLay(false);
    }
  }
  const muiGio = MUI_GIO.includes(c.muiGio) ? MUI_GIO : [c.muiGio, ...MUI_GIO];

  return (
    <div className="space-y-6">
      {loi ? <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">{loi}</p> : null}

      <VungNhap className="space-y-3">
        <h3 className="flex items-center gap-2 text-sm font-semibold text-ink">
          <Building2 className="h-4 w-4" aria-hidden />
          {t('clb.thongTin')}
          {c.hoatDong ? <Pill tone="ok">{t('clb.hoatDong')}</Pill> : <Pill tone="bad">{t('clb.daTat')}</Pill>}
        </h3>
        <div className="grid gap-3 sm:grid-cols-2">
          <FormField label={t('clb.cot.ten')} htmlFor="cd-ten" required>
            <input id="cd-ten" className="field text-sm" maxLength={150} value={f.ten} onChange={(e) => setF({ ...f, ten: e.target.value })} />
          </FormField>
          <FormField label={t('clb.cot.ma')} htmlFor="cd-ma" hint={t('clb.maKhongDoi')}>
            <input id="cd-ma" className="field text-sm" value={c.ma} disabled />
          </FormField>
          <div className="sm:col-span-2">
            <FormField label={t('clb.cot.diaChi')} htmlFor="cd-dc">
              <input id="cd-dc" className="field text-sm" maxLength={500} value={f.diaChi} onChange={(e) => setF({ ...f, diaChi: e.target.value })} />
            </FormField>
          </div>
          <FormField label={t('clb.dienThoai')} htmlFor="cd-dt">
            <input id="cd-dt" className="field text-sm" maxLength={30} value={f.dienThoai} onChange={(e) => setF({ ...f, dienThoai: e.target.value })} />
          </FormField>
          <FormField label={t('clb.muiGio')} htmlFor="cd-tz">
            <select id="cd-tz" className="field text-sm" value={f.muiGio} onChange={(e) => setF({ ...f, muiGio: e.target.value })}>
              {muiGio.map((z) => (
                <option key={z} value={z}>
                  {z}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        <div className="flex flex-wrap justify-between gap-2">
          <Button variant={c.hoatDong ? 'danger' : 'subtle'} size="sm" onClick={() => setHoiTat(true)} disabled={sua.isPending}>
            {t(c.hoatDong ? 'clb.tat' : 'clb.bat')}
          </Button>
          <Button data-nut-luu size="sm" disabled={sua.isPending || !f.ten.trim()} onClick={() => sua.mutate(f)}>
            {t('xepCa.luu')}
          </Button>
        </div>
      </VungNhap>

      <VungNhap className="space-y-3">
        <h3 className="text-sm font-semibold text-ink">{t('clb.nganHang')}</h3>
        <p className="text-xs text-muted">{t('clb.nganHangMoTa')}</p>
        <div className="grid gap-3 sm:grid-cols-3">
          <FormField label={t('clb.bin')} htmlFor="cd-bin" hint={t('clb.binGoiY')}>
            <input id="cd-bin" className="field text-sm tabular-nums" inputMode="numeric" maxLength={6} value={nh.bin} onChange={(e) => setNh({ ...nh, bin: e.target.value })} />
          </FormField>
          <FormField label={t('clb.soTk')} htmlFor="cd-so">
            <input id="cd-so" className="field text-sm tabular-nums" maxLength={30} value={nh.so} onChange={(e) => setNh({ ...nh, so: e.target.value })} />
          </FormField>
          <FormField label={t('clb.tenTk')} htmlFor="cd-tentk">
            <input id="cd-tentk" className="field text-sm uppercase" maxLength={100} value={nh.ten} onChange={(e) => setNh({ ...nh, ten: e.target.value })} />
          </FormField>
        </div>
        <div className="flex justify-end gap-2">
          {d.nganHang ? (
            <Button variant="ghost" size="sm" disabled={sua.isPending} onClick={() => sua.mutate({ nganHangBin: '', soTaiKhoan: '', tenTaiKhoan: '' })}>
              {t('clb.xoaTk')}
            </Button>
          ) : null}
          <Button data-nut-luu size="sm" disabled={sua.isPending} onClick={() => sua.mutate({ nganHangBin: nh.bin, soTaiKhoan: nh.so, tenTaiKhoan: nh.ten })}>
            {t('clb.luuTk')}
          </Button>
        </div>
      </VungNhap>

      <VungNhap className="space-y-3">
        <h3 className="flex items-center gap-2 text-sm font-semibold text-ink">
          <MapPin className="h-4 w-4" aria-hidden />
          {t('clb.viTri.tieuDe')}
        </h3>
        <p className="text-xs text-muted">{t('clb.viTri.moTa')}</p>
        <p className="text-sm">
          {coViTri ? (
            <>
              <span className="tabular-nums text-ink">
                {c.latitude?.toFixed(6)}, {c.longitude?.toFixed(6)}
              </span>{' '}
              <a href={mapLink(c.latitude as number, c.longitude as number)} target="_blank" rel="noreferrer" className="text-xs text-brand hover:underline">
                {t('clb.viTri.xemBanDo')}
              </a>
            </>
          ) : (
            <span className="text-warn">{t('clb.viTri.chuaDat')}</span>
          )}
          {doChinhXac != null ? <span className="ml-2 text-xs text-muted">{t('clb.viTri.doChinhXac', { m: doChinhXac })}</span> : null}
        </p>
        <div className="flex flex-wrap items-end justify-between gap-2">
          <FormField label={t('clb.viTri.banKinh')} htmlFor="cd-bk" hint={t('clb.viTri.banKinhGoiY')}>
            <input
              id="cd-bk"
              type="number"
              inputMode="numeric"
              min={20}
              max={5000}
              className="field w-32 text-sm tabular-nums"
              value={banKinh}
              onChange={(e) => setBanKinh(e.target.value)}
            />
          </FormField>
          <div className="flex flex-wrap gap-2">
            <Button variant="subtle" size="sm" disabled={sua.isPending || dangLay} onClick={() => (coViTri ? setHoiGps(true) : void layGps())}>
              <Crosshair className="h-4 w-4" aria-hidden />
              {t(dangLay ? 'clb.viTri.dangLay' : 'clb.viTri.layGps')}
            </Button>
            <Button
              data-nut-luu
              size="sm"
              disabled={sua.isPending || !banKinh || Number(banKinh) === c.punchRadiusMeters}
              onClick={() => sua.mutate({ punchRadiusMeters: Number(banKinh) })}
            >
              {t('clb.viTri.luuBanKinh')}
            </Button>
          </div>
        </div>
      </VungNhap>

      <section className="space-y-2">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-sm font-semibold text-ink">{t('xepCa.gioMoCua')}</h3>
          {c.hoatDong ? (
            <Button size="sm" variant="ghost" onClick={() => setMoGio(true)}>
              <CalendarClock className="h-4 w-4" aria-hidden />
              {t('clb.suaGio')}
            </Button>
          ) : null}
        </div>
        {d.gioMoCua.length === 0 ? (
          <p className="text-sm text-warn">{t('clb.chuaKhaiGio')}</p>
        ) : (
          <ul className="grid gap-x-4 gap-y-0.5 text-sm sm:grid-cols-2">
            {d.gioMoCua.map((g) => (
              <li key={g.thu} className="flex justify-between gap-2 border-b border-line/60 py-1">
                <span className="text-muted">{t(`xepCa.thuDai.${g.thu}`)}</span>
                <span className="tabular-nums text-ink">{g.nghi ? t('xepCa.clbNghi') : `${g.mo}–${g.dong}${g.quaDem ? ' (+1)' : ''}`}</span>
              </li>
            ))}
          </ul>
        )}
        <p className="text-xs text-muted">{t('xepCa.gioMoTa')}</p>
      </section>

      <section className="space-y-2">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-sm font-semibold text-ink">{t('clb.goi', { so: d.goi.filter((g) => g.dangBan).length })}</h3>
          <Link href="/san-pham" className="text-xs text-brand hover:underline">
            {t('clb.suaOSanPham')}
          </Link>
        </div>
        {d.goi.length === 0 ? (
          <p className="text-sm text-muted">{t('clb.chuaCoGoi')}</p>
        ) : (
          <ul className="max-h-56 divide-y divide-line overflow-y-auto rounded-card border border-line text-sm">
            {d.goi.map((g) => (
              <li key={g.productVersionId} className="flex items-center justify-between gap-2 px-3 py-1.5">
                <span className="min-w-0 truncate">
                  <span className="font-medium text-ink">{g.tenSanPham}</span>
                  <span className="ml-2 text-xs text-muted">
                    {g.maSanPham} · v{g.phienBan}
                  </span>
                </span>
                {g.dangBan ? <Pill tone="ok">{t('clb.dangBan')}</Pill> : <Pill>{t('clb.ngungBan')}</Pill>}
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="space-y-2">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-sm font-semibold text-ink">{t('clb.phamVi', { so: d.taiKhoan.length })}</h3>
          <Link href="/tai-khoan" className="text-xs text-brand hover:underline">
            {t('clb.suaOTaiKhoan')}
          </Link>
        </div>
        {d.taiKhoan.length === 0 ? (
          <p className="text-sm text-muted">{t('clb.chuaCoTaiKhoan')}</p>
        ) : (
          <ul className="max-h-56 divide-y divide-line overflow-y-auto rounded-card border border-line text-sm">
            {d.taiKhoan.map((k) => (
              <li key={k.userId} className="flex items-center justify-between gap-2 px-3 py-1.5">
                <span className={k.hoatDong ? 'text-ink' : 'text-muted line-through'}>{k.login}</span>
                <span className="text-xs text-muted">{k.vaiTro}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <ConfirmDialog
        open={hoiTat}
        onOpenChange={setHoiTat}
        title={t(c.hoatDong ? 'clb.tat' : 'clb.bat')}
        description={t(c.hoatDong ? 'clb.tatMoTa' : 'clb.batMoTa')}
        danger={c.hoatDong}
        pending={sua.isPending}
        onConfirm={() => sua.mutate({ hoatDong: !c.hoatDong }, { onSettled: () => setHoiTat(false) })}
      />
      <ConfirmDialog
        open={hoiGps}
        onOpenChange={setHoiGps}
        title={t('clb.viTri.layGps')}
        description={t('clb.viTri.ghiDe')}
        onConfirm={() => void layGps()}
      />
      {moGio ? <GioMoCuaDialog clb={{ id: c.id, ten: c.ten }} gio={d.gioMoCua} suaDuoc onClose={() => setMoGio(false)} /> : null}
    </div>
  );
}

