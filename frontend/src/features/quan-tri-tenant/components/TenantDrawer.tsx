'use client';

import { useState, type FormEvent, type ReactNode } from 'react';
import { ChevronDown, Eraser, KeyRound, Pause, Pencil, Play, RefreshCw, Trash2 } from 'lucide-react';
import { Button, ConfirmDialog, Drawer, FormField, HopThoai, MenuNut, QueryState, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, fmtDateTime, toIsoDate } from '@/lib/format';
import {
  useChiTietTenant,
  useDatLaiMatKhau,
  useDoiTrangThaiTenant,
  useSuaTenant,
  useXoaDuLieuTenant,
  useXoaTenant,
} from '../hooks/useTenant';
import { loiMatKhau, taoMatKhau } from '../tenantForm';
import type { KetQuaXoa, TaiKhoanQuanTri, TenantChiTiet } from '../types';
import { NhanTinhTrang } from './NhanTinhTrang';
import { ThongTinDangNhap } from './ThongTinDangNhap';

/* Chi tiết một doanh nghiệp — thân chỉ để xem (số liệu, cách đăng nhập, CLB,
   quản trị viên); thao tác nằm ở thanh chân và mở hộp thoại riêng:

     [Sửa thông tin] [Tạm ngưng | Kích hoạt] [Khác ▾ Xoá dữ liệu thử · Xoá doanh nghiệp]

   Tenant nền tảng (dữ liệu dev) chỉ sửa được tên / ghi chú. */

type HopMo =
  | { loai: 'sua' }
  | { loai: 'tam-ngung' }
  | { loai: 'mat-khau'; tk: TaiKhoanQuanTri }
  | { loai: 'xoa-du-lieu' }
  | { loai: 'xoa' };

interface Props {
  tenantId: string | null;
  onClose: () => void;
}

export function TenantDrawer({ tenantId, onClose }: Props) {
  const t = useT();
  const q = useChiTietTenant(tenantId);
  const tn = q.data && q.data.id === tenantId ? q.data : undefined;
  const doiTT = useDoiTrangThaiTenant();
  const [hop, setHop] = useState<HopMo | null>(null);
  const dong = () => setHop(null);

  return (
    <Drawer
      open={tenantId !== null}
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      className="max-w-2xl"
      title={
        tn ? (
          <span className="flex flex-wrap items-center gap-2">
            {tn.ten}
            <NhanTinhTrang tenant={tn} />
          </span>
        ) : (
          t('tenant.chiTiet.tieuDe')
        )
      }
      description={tn ? <span className="font-mono">{tn.ma}</span> : t('state.dangTai')}
      footer={
        tn ? (
          <div className="flex w-full flex-wrap items-center gap-2">
            <Button variant="ghost" onClick={() => setHop({ loai: 'sua' })}>
              <Pencil className="h-4 w-4" aria-hidden />
              {t('tenant.thaoTac.sua')}
            </Button>
            {tn.nenTang ? null : tn.trangThai === 'active' ? (
              <Button variant="ghost" onClick={() => setHop({ loai: 'tam-ngung' })}>
                <Pause className="h-4 w-4" aria-hidden />
                {t('tenant.thaoTac.tamNgung')}
              </Button>
            ) : (
              <Button
                variant="ghost"
                disabled={doiTT.isPending}
                onClick={() => doiTT.mutate({ id: tn.id, trangThai: 'active' })}
              >
                <Play className="h-4 w-4" aria-hidden />
                {t('tenant.thaoTac.kichHoat')}
              </Button>
            )}
            {tn.nenTang ? null : (
              <MenuNut
                nhan={
                  <>
                    {t('tenant.thaoTac.khac')}
                    <ChevronDown className="h-4 w-4" aria-hidden />
                  </>
                }
                muc={[
                  { id: 'xoa-du-lieu', nhan: t('tenant.thaoTac.xoaDuLieu'), icon: Eraser, onChon: () => setHop({ loai: 'xoa-du-lieu' }) },
                  ...(tn.dungThu
                    ? [{ id: 'xoa', nhan: t('tenant.thaoTac.xoa'), icon: Trash2, nguyHiem: true, tach: true, onChon: () => setHop({ loai: 'xoa' }) }]
                    : []),
                ]}
              />
            )}
          </div>
        ) : undefined
      }
    >
      <QueryState isLoading={!tn && q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {tn ? (
          <div className="space-y-5">
            <SoLieuLuoi tn={tn} />

            {!tn.nenTang && tn.quanTri[0] ? (
              <Khoi tieuDe={t('tenant.chiTiet.dangNhap')}>
                <ThongTinDangNhap tenant={tn} email={tn.quanTri[0].dangNhap} />
              </Khoi>
            ) : null}

            <Khoi tieuDe={t('tenant.chiTiet.thongTin')}>
              <dl className="grid gap-x-4 gap-y-2 text-sm sm:grid-cols-2">
                <Dong nhan={t('tenant.truong.ma')} gia={<span className="font-mono">{tn.ma}</span>} />
                <Dong
                  nhan={t('tenant.truong.dungThu')}
                  gia={tn.dungThu ? (tn.dungThuDen ? fmtDate(tn.dungThuDen) : t('tenant.chiTiet.khongHan')) : t('tenant.chiTiet.chinhThuc')}
                />
                <Dong nhan={t('tenant.truong.muiGio')} gia={tn.muiGio} />
                <Dong nhan={t('tenant.truong.tienTe')} gia={tn.tienTe} />
                <Dong nhan={t('tenant.truong.taoLuc')} gia={fmtDateTime(tn.taoLuc)} />
                <Dong nhan={t('tenant.truong.hoatDong')} gia={tn.hoatDongGanNhat ? fmtDateTime(tn.hoatDongGanNhat) : '—'} />
                {tn.ghiChu ? <Dong nhan={t('tenant.truong.ghiChu')} gia={tn.ghiChu} rong /> : null}
              </dl>
            </Khoi>

            <Khoi tieuDe={t('tenant.chiTiet.clb', { so: tn.clb.length })}>
              <ul className="divide-y divide-line rounded-card border border-line">
                {tn.clb.map((c) => (
                  <li key={c.id} className="flex items-center justify-between gap-3 px-3 py-2 text-sm">
                    <span className="min-w-0">
                      <span className="font-medium text-ink">{c.ten}</span>
                      <span className="ml-2 font-mono text-xs text-muted">{c.ma}</span>
                      {c.diaChi ? <span className="block truncate text-xs text-muted">{c.diaChi}</span> : null}
                    </span>
                    {c.dangDung ? null : <span className="text-xs text-muted">{t('tenant.chiTiet.ngung')}</span>}
                  </li>
                ))}
              </ul>
            </Khoi>

            <Khoi tieuDe={t('tenant.chiTiet.quanTri')}>
              {tn.quanTri.length === 0 ? (
                <p className="text-sm text-muted">{t('tenant.chiTiet.khongQuanTri')}</p>
              ) : (
                <ul className="divide-y divide-line rounded-card border border-line">
                  {tn.quanTri.map((u) => (
                    <li key={u.id} className="flex flex-wrap items-center justify-between gap-2 px-3 py-2">
                      <span className="min-w-0 text-sm">
                        <span className="font-medium text-ink">{u.hoTen ?? u.dangNhap}</span>
                        <span className="block text-xs text-muted">
                          {u.dangNhap} ·{' '}
                          {u.dangNhapGanNhat
                            ? t('tenant.chiTiet.lanCuoi', { luc: fmtDateTime(u.dangNhapGanNhat) })
                            : t('tenant.chiTiet.chuaDangNhap')}
                          {u.dangDung ? '' : ` · ${t('tenant.chiTiet.biKhoa')}`}
                        </span>
                      </span>
                      {tn.nenTang ? null : (
                        <Button size="sm" variant="ghost" onClick={() => setHop({ loai: 'mat-khau', tk: u })}>
                          <KeyRound className="h-3.5 w-3.5" aria-hidden />
                          {t('tenant.thaoTac.datLaiMk')}
                        </Button>
                      )}
                    </li>
                  ))}
                </ul>
              )}
            </Khoi>

            {hop?.loai === 'sua' ? <SuaHop tn={tn} onDong={dong} /> : null}
            {hop?.loai === 'mat-khau' ? <MatKhauHop tn={tn} tk={hop.tk} onDong={dong} /> : null}
            {hop?.loai === 'xoa-du-lieu' || hop?.loai === 'xoa' ? (
              <XoaHop
                tn={tn}
                caTenant={hop.loai === 'xoa'}
                onDong={dong}
                onDaXoaTenant={() => {
                  dong();
                  onClose();
                }}
              />
            ) : null}
            <ConfirmDialog
              open={hop?.loai === 'tam-ngung'}
              onOpenChange={(o) => {
                if (!o) dong();
              }}
              title={t('tenant.tamNgung.tieuDe', { ten: tn.ten })}
              description={t('tenant.tamNgung.moTa')}
              confirmLabel={t('tenant.thaoTac.tamNgung')}
              danger
              pending={doiTT.isPending}
              onConfirm={() => doiTT.mutate({ id: tn.id, trangThai: 'suspended' }, { onSuccess: dong })}
            />
          </div>
        ) : null}
      </QueryState>
    </Drawer>
  );
}

/* ---------------- phần xem ---------------- */

function SoLieuLuoi({ tn }: { tn: TenantChiTiet }) {
  const t = useT();
  const o: [string, number][] = [
    [t('tenant.soLieu.clb'), tn.soLieu.clb],
    [t('tenant.soLieu.taiKhoan'), tn.soLieu.taiKhoan],
    [t('tenant.soLieu.sanPham'), tn.soLieu.sanPham],
    [t('tenant.soLieu.khach'), tn.soLieu.khach],
    [t('tenant.soLieu.lead'), tn.soLieu.lead],
    [t('tenant.soLieu.donHang'), tn.soLieu.donHang],
  ];
  return (
    <div className="grid grid-cols-3 gap-2 sm:grid-cols-6">
      {o.map(([nhan, so]) => (
        <div key={nhan} className="rounded-card border border-line bg-bg/50 px-2 py-2 text-center">
          <div className="text-lg font-bold tabular-nums text-ink">{so.toLocaleString('vi-VN')}</div>
          <div className="text-[11px] text-muted">{nhan}</div>
        </div>
      ))}
    </div>
  );
}

function Khoi({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <section>
      <h3 className="mb-2 text-xs font-bold uppercase tracking-wide text-muted">{tieuDe}</h3>
      {children}
    </section>
  );
}

function Dong({ nhan, gia, rong }: { nhan: string; gia: ReactNode; rong?: boolean }) {
  return (
    <div className={rong ? 'sm:col-span-2' : undefined}>
      <dt className="text-[11px] font-medium uppercase tracking-wide text-muted">{nhan}</dt>
      <dd className="mt-0.5 whitespace-pre-line text-ink">{gia}</dd>
    </div>
  );
}

/* ---------------- hộp thoại ---------------- */

/** Gia hạn cộng từ hạn cũ nếu còn hạn, không thì từ hôm nay. */
function mocGiaHan(den: string | null | undefined): Date {
  return den && Date.parse(den) > Date.now() ? new Date(den) : new Date();
}

function SuaHop({ tn, onDong }: { tn: TenantChiTiet; onDong: () => void }) {
  const t = useT();
  const sua = useSuaTenant();
  const [ten, setTen] = useState(tn.ten);
  const [ghiChu, setGhiChu] = useState(tn.ghiChu ?? '');
  const [dungThu, setDungThu] = useState(tn.dungThu);
  const [den, setDen] = useState(() => {
    if (tn.dungThuDen) return toIsoDate(new Date(tn.dungThuDen));
    const d = new Date();
    d.setDate(d.getDate() + 30);
    return toIsoDate(d);
  });
  const loi = sua.error instanceof ApiError ? sua.error : null;

  function giaHan(ngay: number) {
    const goc = mocGiaHan(tn.dungThuDen);
    goc.setDate(goc.getDate() + ngay);
    setDen(toIsoDate(goc));
    setDungThu(true);
  }

  function gui(e: FormEvent) {
    e.preventDefault();
    sua.mutate(
      { id: tn.id, input: { ten: ten.trim(), ghiChu: ghiChu.trim() || undefined, dungThu, dungThuDen: dungThu ? den : undefined } },
      { onSuccess: onDong },
    );
  }

  return (
    <HopThoai open onOpenChange={(o) => !o && onDong()} title={t('tenant.thaoTac.sua')} description={tn.ma}>
      <form onSubmit={gui} className="space-y-4" noValidate>
        <FormField label={t('tenant.truong.ten')} htmlFor="st-ten" required error={loi?.fieldError('ten')}>
          <input id="st-ten" className="field" value={ten} onChange={(e) => setTen(e.target.value)} />
        </FormField>
        {tn.nenTang ? null : (
          <div className="space-y-2">
            <label className="flex items-center gap-2 text-sm text-ink">
              <input type="checkbox" className="h-4 w-4 accent-brand" checked={dungThu} onChange={(e) => setDungThu(e.target.checked)} />
              {t('tenant.tao.laDungThu')}
            </label>
            {dungThu ? (
              <FormField label={t('tenant.truong.dungThuDen')} htmlFor="st-den" error={loi?.fieldError('dungThuDen')}>
                <div className="flex flex-wrap items-center gap-1.5">
                  <NgayInput id="st-den" className="field w-auto" value={den} onChange={(e) => setDen(e.target.value)} />
                  {[7, 30].map((n) => (
                    <button
                      key={n}
                      type="button"
                      onClick={() => giaHan(n)}
                      className="rounded-full border border-line px-2.5 py-1 text-xs text-ink hover:border-brand"
                    >
                      {t('tenant.sua.giaHan', { so: n })}
                    </button>
                  ))}
                </div>
              </FormField>
            ) : (
              <p className="text-xs text-muted">{t('tenant.tao.khongDungThuGoiY')}</p>
            )}
          </div>
        )}
        <FormField label={t('tenant.truong.ghiChu')} htmlFor="st-gc" error={loi?.fieldError('ghiChu')}>
          <textarea id="st-gc" rows={3} className="field resize-none" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
        </FormField>
        <div className="flex justify-end gap-2 border-t border-line pt-3">
          <Button variant="ghost" onClick={onDong}>
            {t('action.huy')}
          </Button>
          <Button type="submit" disabled={sua.isPending || ten.trim().length < 2}>
            {sua.isPending ? t('state.dangLuu') : t('action.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}

function MatKhauHop({ tn, tk, onDong }: { tn: TenantChiTiet; tk: TaiKhoanQuanTri; onDong: () => void }) {
  const t = useT();
  const dat = useDatLaiMatKhau();
  const [mk, setMk] = useState(() => taoMatKhau());
  const [xong, setXong] = useState(false);
  const loiNhap = loiMatKhau(mk);
  const loi = dat.error instanceof ApiError ? dat.error.fieldError('matKhau') : undefined;

  return (
    <HopThoai open onOpenChange={(o) => !o && onDong()} title={t('tenant.thaoTac.datLaiMk')} description={`${tk.hoTen ?? tk.dangNhap} · ${tn.ma}`}>
      {xong ? (
        <div className="space-y-4">
          <ThongTinDangNhap tenant={tn} email={tk.dangNhap} matKhau={mk} />
          <div className="flex justify-end border-t border-line pt-3">
            <Button onClick={onDong}>{t('action.dong')}</Button>
          </div>
        </div>
      ) : (
        <form
          className="space-y-4"
          noValidate
          onSubmit={(e) => {
            e.preventDefault();
            if (loiNhap) return;
            dat.mutate({ id: tn.id, taiKhoanId: tk.id, matKhau: mk }, { onSuccess: () => setXong(true) });
          }}
        >
          <FormField label={t('tenant.mk.moi')} htmlFor="mk-moi" required error={loi ?? (loiNhap ? t(loiNhap) : undefined)} hint={t('tenant.mk.goiY')}>
            <div className="flex gap-1.5">
              <input id="mk-moi" className="field font-mono" value={mk} onChange={(e) => setMk(e.target.value)} autoComplete="new-password" />
              <button
                type="button"
                aria-label={t('tenant.tao.taoMk')}
                title={t('tenant.tao.taoMk')}
                onClick={() => setMk(taoMatKhau())}
                className="shrink-0 rounded-control border border-line px-2.5 text-muted hover:text-ink"
              >
                <RefreshCw className="h-4 w-4" aria-hidden />
              </button>
            </div>
          </FormField>
          <div className="flex justify-end gap-2 border-t border-line pt-3">
            <Button variant="ghost" onClick={onDong}>
              {t('action.huy')}
            </Button>
            <Button type="submit" disabled={dat.isPending || Boolean(loiNhap)}>
              {dat.isPending ? t('state.dangLuu') : t('tenant.mk.nut')}
            </Button>
          </div>
        </form>
      )}
    </HopThoai>
  );
}

function XoaHop({
  tn,
  caTenant,
  onDong,
  onDaXoaTenant,
}: {
  tn: TenantChiTiet;
  caTenant: boolean;
  onDong: () => void;
  onDaXoaTenant: () => void;
}) {
  const t = useT();
  const xoaDl = useXoaDuLieuTenant();
  const xoaTn = useXoaTenant();
  const m = caTenant ? xoaTn : xoaDl;
  const [go, setGo] = useState('');
  const [kq, setKq] = useState<KetQuaXoa | null>(null);
  const khop = go.trim().toUpperCase() === tn.ma;
  const loi = m.error instanceof ApiError ? m.error.fieldError('ma') : undefined;

  return (
    <HopThoai
      open
      onOpenChange={(o) => {
        if (!o) onDong();
      }}
      title={caTenant ? t('tenant.xoa.tieuDe', { ten: tn.ten }) : t('tenant.xoaDl.tieuDe', { ten: tn.ten })}
      description={caTenant ? t('tenant.xoa.moTa') : t('tenant.xoaDl.moTa')}
    >
      {kq ? (
        <div className="space-y-4">
          <p className="text-sm text-ink">{t('tenant.xoa.ketQua', { so: kq.tongDong.toLocaleString('vi-VN') })}</p>
          {Object.keys(kq.theoBang).length ? (
            <ul className="max-h-48 overflow-auto rounded-control bg-bg px-3 py-2 text-xs text-muted">
              {Object.entries(kq.theoBang)
                .sort((a, b) => b[1] - a[1])
                .map(([bang, so]) => (
                  <li key={bang} className="flex justify-between gap-2">
                    <span className="font-mono">{bang}</span>
                    <span className="tabular-nums">{so}</span>
                  </li>
                ))}
            </ul>
          ) : null}
          <div className="flex justify-end border-t border-line pt-3">
            <Button onClick={onDong}>{t('action.dong')}</Button>
          </div>
        </div>
      ) : (
        <form
          className="space-y-4"
          noValidate
          onSubmit={(e) => {
            e.preventDefault();
            if (!khop) return;
            /* Xoá cả doanh nghiệp thì đóng luôn ngăn kéo (chi tiết không còn để xem);
               xoá dữ liệu thì hiện số dòng đã xoá. */
            m.mutate({ id: tn.id, ma: go.trim() }, { onSuccess: (r) => (caTenant ? onDaXoaTenant() : setKq(r)) });
          }}
        >
          <ul className="list-disc space-y-1 pl-5 text-sm text-ink">
            {caTenant ? (
              <li>{t('tenant.xoa.y1')}</li>
            ) : (
              <>
                <li>{t('tenant.xoaDl.y1')}</li>
                <li>{t('tenant.xoaDl.y2')}</li>
              </>
            )}
            <li className="text-bad">{t('tenant.xoa.khongHoiPhuc')}</li>
          </ul>
          <FormField label={t('tenant.xoa.goMa', { ma: tn.ma })} htmlFor="xoa-ma" error={loi}>
            <input
              id="xoa-ma"
              className="field font-mono uppercase"
              value={go}
              onChange={(e) => setGo(e.target.value)}
              autoComplete="off"
              autoFocus
            />
          </FormField>
          <div className="flex justify-end gap-2 border-t border-line pt-3">
            <Button variant="ghost" onClick={onDong}>
              {t('action.huy')}
            </Button>
            <Button type="submit" variant="danger" disabled={!khop || m.isPending}>
              {m.isPending ? t('state.dangXuLy') : caTenant ? t('tenant.thaoTac.xoa') : t('tenant.thaoTac.xoaDuLieu')}
            </Button>
          </div>
        </form>
      )}
    </HopThoai>
  );
}
