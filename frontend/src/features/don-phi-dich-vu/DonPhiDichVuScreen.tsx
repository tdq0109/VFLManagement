'use client';

import { useRef, useState } from 'react';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { Button, Drawer, FormField, Pagination, Pill, QueryState, Table, Td, Th, ThanhTab, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { khachHangApi } from '@/features/khach-hang/api';
import { sanPhamApi } from '@/features/san-pham';
import { PackageServiceList } from '@/features/package-services/PackageServiceList';
import { khoaChongLap } from './api';
import { useDonPhiList, useHuyDonPhi, useTaoDonPhi, useThuTienDonPhi } from './hooks';
import { PHUONG_THUC_THU, type DonPhi, type PhuongThucThu, type ThanhToanDonPhi } from './types';

/* ORD-06 — Đơn phí dịch vụ.

   Bán khoản phí không qua hợp đồng: phí tạm khóa, phí chuyển nhượng, phí làm
   lại thẻ… Đơn chỉ nhận sản phẩm loại "Phí dịch vụ", không sinh gói. Lập xong
   là Đã chốt; thu tiền một nút (cần quyền xác nhận thanh toán tại CLB).

   Gắn yêu cầu thay đổi gói là tùy chọn: khi gắn, yêu cầu phải Đã duyệt và mỗi
   yêu cầu chỉ có một đơn phí — backend chặn cả hai. */

const TONE: Record<ThanhToanDonPhi, 'ok' | 'warn' | 'default'> = {
  'chua-thu': 'warn',
  'thu-mot-phan': 'warn',
  'da-thu-du': 'ok',
};

type Tab = 'don' | 'goi';

/* 15/12/2026: transfers / upgrades / freezes are started and handled here (tab "goi"), no longer in the
   package's Requests tab. Tab on the URL (?tab=). */
export function DonPhiDichVuScreen() {
  const t = useT();
  const router = useRouter();
  const pathname = usePathname();
  const tab: Tab = useSearchParams().get('tab') === 'goi' ? 'goi' : 'don';
  const setTab = (x: Tab) => router.replace(x === 'don' ? pathname : `${pathname}?tab=${x}`, { scroll: false });

  return (
    <div className="space-y-3">
      <ThanhTab
        aria-label={t('trang.donPhiTieuDe')}
        value={tab}
        onChange={setTab}
        items={[
          { id: 'don', label: t('packageServices.tab.orders') },
          { id: 'goi', label: t('packageServices.tab.services') },
        ]}
      />
      {tab === 'goi' ? <PackageServiceList /> : <FeeOrders />}
    </div>
  );
}

function FeeOrders() {
  const t = useT();
  const { current } = useLocationScope();
  /* Trang + số dòng trên URL (CHUAN_UI §5); đổi CLB về trang 1. */
  const dsUrl = useTrangThaiUrl({ phamVi: current });
  const ds = useDonPhiList({
    locationId: current !== ALL_LOCATIONS ? current : undefined,
    page: dsUrl.trang,
    pageSize: dsUrl.kichThuoc,
  });
  const khung = useRef<HTMLDivElement>(null);
  const [moTao, setMoTao] = useState(false);

  return (
    <div className="space-y-3">
      <div className="flex justify-end">
        <Button onClick={() => setMoTao(true)}>
          <Plus className="h-4 w-4" aria-hidden />
          {t('donPhi.lapDon')}
        </Button>
      </div>

      <div ref={khung} className="rounded-card border border-line bg-surface shadow-card">
        <QueryState
          kieu="bang"
          isLoading={ds.isLoading}
          isError={ds.isError}
          error={ds.error}
          isEmpty={(ds.data?.items ?? []).length === 0}
          emptyText={t('donPhi.chuaCo')}
          onRetry={() => void ds.refetch()}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('donPhi.maDon')}</Th>
                <Th tieuDeThe>{t('donPhi.khachHang')}</Th>
                <Th>{t('donPhi.khoanPhi')}</Th>
                <Th align="right">{t('donPhi.tong')}</Th>
                <Th align="right">{t('donPhi.daThuCot')}</Th>
                <Th>{t('donPhi.trangThai')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {(ds.data?.items ?? []).map((d) => (
                <DongDon key={d.id} don={d} />
              ))}
            </tbody>
          </Table>
        </QueryState>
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

      <Drawer open={moTao} onOpenChange={setMoTao} title={t('donPhi.lapDon')} description={t('donPhi.lapDonMoTa')} focusODau>
        {moTao ? (
          <VungNhap>
            <TaoDonForm onXong={() => setMoTao(false)} />
          </VungNhap>
        ) : null}
      </Drawer>
    </div>
  );
}

function DongDon({ don }: { don: DonPhi }) {
  const t = useT();
  const thu = useThuTienDonPhi();
  const huy = useHuyDonPhi();
  const [mo, setMo] = useState<'thu' | 'huy' | null>(null);
  const [phuongThuc, setPhuongThuc] = useState<PhuongThucThu>('cash');
  const [maThamChieu, setMaThamChieu] = useState('');
  const [khoa, setKhoa] = useState(khoaChongLap);
  const [lyDo, setLyDo] = useState('');
  const daHuy = don.trangThai === 'da-huy';

  return (
    <>
      <tr className="border-b border-line align-top">
        <Td>
          <span className="font-mono text-xs">{don.maDon}</span>
          <span className="block text-xs text-muted">{don.ngayTao} · {don.locationTen}</span>
        </Td>
        <Td>
          <span className="block">{don.khachHangTen}</span>
          {don.khachHangSdt ? <span className="block text-xs text-muted">{don.khachHangSdt}</span> : null}
        </Td>
        <Td>
          {don.dong.map((d) => (
            <span key={d.sanPhamId} className="block text-sm">
              {d.ten}
              {d.soLuong > 1 ? ` × ${d.soLuong}` : ''}
            </span>
          ))}
          {don.yeuCauId ? (
            <span className="block text-xs text-muted">{t('donPhi.yeuCauSo', { so: don.yeuCauId })}</span>
          ) : null}
        </Td>
        <Td align="right">{money(don.tongTien)}</Td>
        <Td align="right">{money(don.daThu)}</Td>
        <Td>
          {daHuy ? (
            <Pill tone="bad">{t('donPhi.trangThai.da-huy')}</Pill>
          ) : (
            <Pill tone={TONE[don.thanhToan]}>{t(`donPhi.thanhToan.${don.thanhToan}`)}</Pill>
          )}
        </Td>
        <Td align="right">
          <div className="flex justify-end gap-1.5">
            {!daHuy && don.conLai > 0 ? (
              <Button size="sm" onClick={() => setMo(mo === 'thu' ? null : 'thu')}>
                {t('donPhi.thuTien')}
              </Button>
            ) : null}
            {!daHuy && don.daThu === 0 ? (
              <Button size="sm" variant="ghost" onClick={() => setMo(mo === 'huy' ? null : 'huy')}>
                {t('donPhi.huyDon')}
              </Button>
            ) : null}
          </div>
        </Td>
      </tr>
      {mo ? (
        <tr className="border-b border-line bg-bg/60">
          <td colSpan={7} className="px-3 py-2">
            {mo === 'thu' ? (
              <div className="flex flex-wrap items-center justify-end gap-2">
                <select
                  aria-label={t('donPhi.phuongThuc')}
                  className="field h-8 w-auto py-0 text-sm"
                  value={phuongThuc}
                  onChange={(e) => setPhuongThuc(e.target.value as PhuongThucThu)}
                >
                  {PHUONG_THUC_THU.map((p) => (
                    <option key={p} value={p}>
                      {t(`veTraiNghiem.phuongThuc.${p}`)}
                    </option>
                  ))}
                </select>
                {phuongThuc !== 'cash' ? (
                  <input
                    className="field h-8 w-44 py-0 text-sm"
                    placeholder={t('donPhi.maThamChieu')}
                    aria-label={t('donPhi.maThamChieu')}
                    value={maThamChieu}
                    onChange={(e) => setMaThamChieu(e.target.value)}
                  />
                ) : null}
                <Button
                  size="sm"
                  disabled={thu.isPending}
                  onClick={() =>
                    thu.mutate(
                      { id: don.id, phuongThuc, maThamChieu: maThamChieu.trim() || undefined, khoa },
                      {
                        onSuccess: () => {
                          setMo(null);
                          setKhoa(khoaChongLap());
                        },
                      },
                    )
                  }
                >
                  {thu.isPending ? t('state.dangLuu') : t('donPhi.xacNhanThu', { soTien: money(don.conLai) })}
                </Button>
              </div>
            ) : (
              <div className="flex flex-wrap items-center justify-end gap-2">
                <input
                  className="field h-8 min-w-0 flex-1 py-0 text-sm"
                  placeholder={t('donPhi.lyDoHuy')}
                  aria-label={t('donPhi.lyDoHuy')}
                  value={lyDo}
                  onChange={(e) => setLyDo(e.target.value)}
                />
                <Button
                  size="sm"
                  variant="danger"
                  disabled={!lyDo.trim() || huy.isPending}
                  onClick={() => huy.mutate({ id: don.id, lyDo: lyDo.trim() }, { onSuccess: () => setMo(null) })}
                >
                  {t('donPhi.xacNhanHuy')}
                </Button>
              </div>
            )}
          </td>
        </tr>
      ) : null}
    </>
  );
}

function TaoDonForm({ onXong }: { onXong: () => void }) {
  const t = useT();
  const { current, options } = useLocationScope();
  const [clb, setClb] = useState(current !== ALL_LOCATIONS ? current : (options.length === 1 ? options[0]?.id : '') ?? '');
  const [tim, setTim] = useState('');
  const [khach, setKhach] = useState<{ id: string; ten: string } | null>(null);
  const [soLuong, setSoLuong] = useState<Record<string, number>>({});
  const [yeuCauId, setYeuCauId] = useState('');
  const [ghiChu, setGhiChu] = useState('');
  const tao = useTaoDonPhi();
  const loi = tao.error instanceof ApiError ? tao.error : null;

  const timKhach = useQuery({
    queryKey: ['khach-hang', 'tim-don-phi', tim],
    queryFn: () => khachHangApi.list({ page: 1, pageSize: 8, search: tim }),
    enabled: !khach && tim.trim().length >= 3,
  });
  const phiParams = {
    page: 1,
    pageSize: 100,
    loai: ['phi-dich-vu' as const],
    trangThai: ['dang-ban' as const],
    locationId: clb || undefined,
  };
  const phi = useQuery({
    queryKey: keys.sanPham.list(phiParams),
    queryFn: () => sanPhamApi.list(phiParams),
    select: (p) => p.items.filter((sp) => sp.phienBanConHieuLuc !== false),
  });

  const dong = Object.entries(soLuong)
    .filter(([, n]) => n > 0)
    .map(([sanPhamId, n]) => ({ sanPhamId, soLuong: n }));
  const tong = dong.reduce((s, d) => {
    const sp = phi.data?.find((x) => x.id === d.sanPhamId);
    /* QĐ1: giá niêm yết CHƯA VAT; backend cộng VAT theo dòng = round(tiền dòng × thuế suất)
       (ThueVat) — tính cùng cách để tổng ở đây khớp số tiền sẽ thu. */
    if (!sp) return s;
    const tienDong = sp.giaNiemYet * d.soLuong;
    return s + tienDong + Math.round(tienDong * (sp.thueSuat ?? 0));
  }, 0);

  function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!khach || !clb || dong.length === 0) return;
    tao.mutate(
      {
        khachHangId: khach.id,
        locationId: clb,
        yeuCauId: yeuCauId.trim() || undefined,
        ghiChu: ghiChu.trim() || undefined,
        dong,
      },
      { onSuccess: onXong },
    );
  }

  return (
    <form onSubmit={submit} className="space-y-4" noValidate>
      <FormField label={t('donPhi.khachHang')} htmlFor="dp-kh" error={loi?.fieldError('khachHangId')} required>
        {khach ? (
          <div className="flex items-center justify-between gap-2 rounded-control border border-line px-3 py-2 text-sm">
            <span className="text-ink">{khach.ten}</span>
            <Button type="button" size="sm" variant="ghost" onClick={() => setKhach(null)}>
              {t('donPhi.doiKhach')}
            </Button>
          </div>
        ) : (
          <>
            <input
              id="dp-kh"
              className="field"
              placeholder={t('donPhi.timKhach')}
              value={tim}
              onChange={(e) => setTim(e.target.value)}
            />
            {timKhach.data && timKhach.data.items.length > 0 ? (
              <ul className="mt-1 divide-y divide-line rounded-control border border-line">
                {timKhach.data.items.map((k) => (
                  <li key={k.id}>
                    <button
                      type="button"
                      className="w-full px-3 py-1.5 text-left text-sm hover:bg-brand-tint"
                      onClick={() => setKhach({ id: k.id, ten: `${k.hoTen}${k.soDienThoai ? ` · ${k.soDienThoai}` : ''}` })}
                    >
                      {k.hoTen} <span className="text-xs text-muted">{k.soDienThoai ?? ''} · {k.maKhachHang}</span>
                    </button>
                  </li>
                ))}
              </ul>
            ) : null}
          </>
        )}
      </FormField>

      <FormField label={t('chung.cauLacBo')} htmlFor="dp-clb" error={loi?.fieldError('locationId')} required>
        <select id="dp-clb" className="field" value={clb} onChange={(e) => setClb(e.target.value)}>
          <option value="">{t('veTraiNghiem.chonClb')}</option>
          {options.map((o) => (
            <option key={o.id} value={o.id}>
              {o.name}
            </option>
          ))}
        </select>
      </FormField>

      <FormField label={t('donPhi.khoanPhi')} error={loi?.fieldError('dong')} required>
        {phi.isLoading ? (
          <p className="text-sm text-muted">{t('state.dangTai')}</p>
        ) : (phi.data ?? []).length === 0 ? (
          <p className="rounded-control border border-line bg-bg/60 px-3 py-2 text-sm text-muted">{t('donPhi.chuaCoPhi')}</p>
        ) : (
          <ul className="divide-y divide-line rounded-control border border-line">
            {(phi.data ?? []).map((sp) => (
              <li key={sp.id} className="flex items-center justify-between gap-3 px-3 py-2">
                <span className="min-w-0">
                  <span className="block truncate text-sm text-ink">{sp.ten}</span>
                  <span className="text-xs text-muted">
                    {money(sp.giaNiemYet)}
                    {sp.thueSuat ? ` ${t('quay.congVat', { phanTram: Math.round(sp.thueSuat * 100) })}` : ''}
                  </span>
                </span>
                <input
                  type="number"
                  min={0}
                  aria-label={t('donPhi.soLuong')}
                  className="field h-8 w-20 py-0 text-right text-sm"
                  value={soLuong[sp.id] ?? 0}
                  onChange={(e) => setSoLuong((s) => ({ ...s, [sp.id]: Math.max(0, Number(e.target.value) || 0) }))}
                />
              </li>
            ))}
          </ul>
        )}
      </FormField>

      <FormField label={t('donPhi.yeuCau')} htmlFor="dp-yc" error={loi?.fieldError('yeuCauId')} hint={t('donPhi.yeuCauGoiY')}>
        <input id="dp-yc" className="field" inputMode="numeric" value={yeuCauId} onChange={(e) => setYeuCauId(e.target.value)} />
      </FormField>

      <FormField label={t('chung.moTa')} htmlFor="dp-gc">
        <textarea id="dp-gc" className="field min-h-16" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
      </FormField>

      <div className="flex items-center justify-between gap-2 border-t border-line pt-3">
        <span className="text-sm text-muted">
          {t('donPhi.tong')}: <b className="tabular-nums text-ink">{money(tong)}</b>
        </span>
        <div className="flex gap-2">
          <Button type="button" variant="ghost" onClick={onXong}>
            {t('action.huy')}
          </Button>
          <Button type="submit" disabled={!khach || !clb || dong.length === 0 || tao.isPending}>
            {tao.isPending ? t('state.dangLuu') : t('donPhi.lapDonNut')}
          </Button>
        </div>
      </div>
    </form>
  );
}
