'use client';

import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { useId, useMemo, useRef, useState } from 'react';
import { Eye, Pencil, Plus, Printer, X, XCircle } from 'lucide-react';
import { Button, Card, Drawer, FormField, GioInput, HopThoai, MoneyInput, NgayInput, Pagination, Pill, QueryState, Table, Td, Th, ThanhLoc, toast, VungNhap } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { ApiError } from '@/lib/api';
import { fmtDateTime, money, toIsoDate } from '@/lib/format';
import { moPdf } from '@/features/hop-dong/moPdf';
import { khoaChongLap, phieuThuApi } from './api';
import {
  useDanhSachPhieu,
  useDatAnhBill,
  useHopDongConNo,
  useHuyPhieu,
  useInPhieu,
  useLapPhieu,
  usePhieu,
  useSuaPhieu,
} from './hooks';
import type { HopDongConNo, PhieuThu, TrangThaiPhieu } from './types';
import { ChonAnhBill, OSoBienNhan, useKiemSoBienNhan } from './components';

/* Quản lý phiếu thu (PAY-22, SRS v2.2 — sau demo 24/10/2026).

   Mỗi lần khách trả là một phiếu thu số BN-<mã CLB>-0001 theo mẫu biên nhận CLB đang dùng. Một phiếu gộp được nhiều
   hợp đồng, kể cả của nhiều khách (người nộp tiền đứng tên phiếu). Người thu xác nhận ngay — không chờ
   kế toán; cuối tháng kế toán đối soát ở màn Đối soát tháng.

   CRUD: Lập · Xem · Sửa (người nộp, ghi chú, ảnh bill — không sửa tiền) · Huỷ có lý do, Quản lý CLB
   duyệt (thay cho xoá: chứng từ tiền không xoá). In lại lần 2 trở đi là bản sao và báo Quản lý CLB. */

const TONE: Record<TrangThaiPhieu, 'ok' | 'warn' | 'bad' | 'default'> = {
  'da-xac-nhan': 'ok',
  'cho-xac-nhan': 'warn',
  'huy-mot-phan': 'warn',
  'da-huy': 'bad',
};

function dauThang(): string {
  const d = new Date();
  return toIsoDate(new Date(d.getFullYear(), d.getMonth(), 1));
}

/** Bộ lọc trên URL — hằng ngoài component. Mặc định: từ đầu tháng tới hôm nay. Chuỗi rỗng = không lọc. */
const LOC_PT = {
  q: '',
  tuNgay: dauThang(),
  denNgay: toIsoDate(new Date()),
  phuongThuc: '',
  trangThai: '',
  tuGio: '',
  denGio: '',
  loaiTT: '',
  nguoiThu: '',
  tienTu: '',
  tienDen: '',
};

export function PhieuThuScreen() {
  const t = useT();
  const user = useSession();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  /* Bộ lọc nằm trên URL (CHUAN_UI §5): F5 / quay lại / gửi đường dẫn giữ nguyên. Mở từ hợp đồng:
     ?q=<mã HĐ>&tuNgay= (rỗng = mọi ngày) lọc sẵn các phiếu của hợp đồng đó. */
  const loc = useTrangThaiUrl({ phamVi: current, loc: LOC_PT });
  const [q, setQ] = useOTimUrl(loc.loc.q, (v) => loc.doiLoc({ q: v }));
  const tim = loc.loc.q;
  const { tuNgay, denNgay, phuongThuc, trangThai, tuGio, denGio, loaiTT, nguoiThu } = loc.loc;
  const tienTu = Number(loc.loc.tienTu) || null;
  const tienDen = Number(loc.loc.tienDen) || null;
  const doi = (k: keyof typeof LOC_PT) => (v: string) => loc.doiLoc({ [k]: v });
  const setTuNgay = doi('tuNgay');
  const setDenNgay = doi('denNgay');
  const setPhuongThuc = doi('phuongThuc');
  const setTrangThai = doi('trangThai');
  const setTuGio = doi('tuGio');
  const setDenGio = doi('denGio');
  const setLoaiTT = doi('loaiTT');
  const setNguoiThu = doi('nguoiThu');
  const setTienTu = (v: number | null) => loc.doiLoc({ tienTu: v ? String(v) : '' });
  const setTienDen = (v: number | null) => loc.doiLoc({ tienDen: v ? String(v) : '' });
  const [chon, setChon] = useState<string | null>(null);
  const [moLap, setMoLap] = useState(false);

  const ds = useDanhSachPhieu({
    locationId,
    tuNgay: tuNgay || undefined,
    denNgay: denNgay || undefined,
    phuongThuc: phuongThuc || undefined,
    trangThai: trangThai || undefined,
    q: tim || undefined,
    tuGio: tuGio || undefined,
    denGio: denGio || undefined,
    loaiThanhToan: loaiTT || undefined,
    nguoiThuId: nguoiThu || undefined,
    soTienTu: tienTu || undefined,
    soTienDen: tienDen || undefined,
    page: loc.trang,
    pageSize: loc.kichThuoc,
  });
  const khung = useRef<HTMLDivElement>(null);
  const dsPhieu = ds.data?.items ?? [];
  /* Người thu chọn được: gom từ mọi lần tải danh sách (không có API riêng), để lọc theo một người
     rồi vẫn đổi sang người khác được. */
  const [daGap, setDaGap] = useState<Record<string, string>>({});
  const nguoiThuMoi = dsPhieu.filter((p) => p.nguoiThuId && !daGap[p.nguoiThuId]);
  if (nguoiThuMoi.length > 0) {
    setDaGap((cu) => {
      const ra = { ...cu };
      for (const p of nguoiThuMoi) ra[p.nguoiThuId] = p.nguoiThuTen || p.nguoiThuId;
      return ra;
    });
  }
  const dangLocThem = Boolean(tuGio || denGio || loaiTT || nguoiThu || tienTu || tienDen);
  const quaDem = Boolean(tuGio && denGio && tuGio > denGio);
  /** Một lần ghi URL — gọi từng setter liền nhau thì lần sau đè lần trước. */
  function xoaLocThem() {
    loc.doiLoc({ tuGio: '', denGio: '', loaiTT: '', nguoiThu: '', tienTu: '', tienDen: '' });
  }
  const lapDuoc = Boolean(locationId) && coQuyenTaiClb(user, 'PAYMENT_COLLECT', locationId);
  /* Tổng của MỌI phiếu khớp bộ lọc (server cộng), không chỉ trang đang xem. */
  const tong = ds.data?.tongTien ?? 0;

  return (
    <div className="space-y-4">
      <Card>
        {/* Điện thoại: chỉ còn ô tìm + "Bộ lọc" + nút lập; máy tính giữ thứ tự cũ (ô tìm ở cuối nhờ order). */}
        <ThanhLoc
          className="items-end gap-3"
          soDangLoc={[tuNgay, denNgay, tuGio || denGio, phuongThuc, trangThai, loaiTT, nguoiThu, tienTu || tienDen].filter(Boolean).length}
          tim={
            <div className="flex-1 md:order-1">
              <FormField label={t('phieuThu.loc.tim')} htmlFor="pt-q">
                <input
                  id="pt-q"
                  type="search"
                  className="field min-w-56"
                  value={q}
                  onChange={(e) => setQ(e.target.value)}
                  placeholder={t('phieuThu.loc.timGoiY')}
                />
              </FormField>
            </div>
          }
          cuoi={
            <>
              {dangLocThem ? (
                <Button variant="ghost" onClick={xoaLocThem}>
                  <X className="h-4 w-4" aria-hidden />
                  {t('loc.xoaLocThem')}
                </Button>
              ) : null}
              {lapDuoc ? (
                <Button className="md:order-2" onClick={() => setMoLap(true)}>
                  <Plus className="h-4 w-4" aria-hidden />
                  {t('phieuThu.lap')}
                </Button>
              ) : null}
            </>
          }
        >
        <FormField label={t('phieuThu.loc.tuNgay')} htmlFor="pt-tu">
          <NgayInput id="pt-tu" className="field" value={tuNgay} onChange={(e) => setTuNgay(e.target.value)} />
        </FormField>
        <FormField label={t('phieuThu.loc.denNgay')} htmlFor="pt-den">
          <NgayInput id="pt-den" className="field" value={denNgay} onChange={(e) => setDenNgay(e.target.value)} />
        </FormField>
        <FormField label={t('loc.khungGio')} htmlFor="pt-tu-gio">
          <div className="flex items-center gap-1.5">
            <GioInput id="pt-tu-gio" aria-label={t('loc.tuGio')} className="field" value={tuGio} onChange={(e) => setTuGio(e.target.value)} />
            <span aria-hidden className="text-muted">–</span>
            <GioInput aria-label={t('loc.denGio')} className="field" value={denGio} onChange={(e) => setDenGio(e.target.value)} />
            {quaDem ? <span className="text-xs text-warn">{t('loc.quaDem')}</span> : null}
          </div>
        </FormField>
        <FormField label={t('phieuThu.phuongThuc')} htmlFor="pt-pt">
          <select id="pt-pt" className="field" value={phuongThuc} onChange={(e) => setPhuongThuc(e.target.value)}>
            <option value="">{t('phieuThu.loc.tatCa')}</option>
            {(['tien-mat', 'chuyen-khoan', 'the'] as const).map((p) => (
              <option key={p} value={p}>
                {t(`phieuThu.pt.${p}`)}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('phieuThu.trangThai')} htmlFor="pt-tt">
          <select id="pt-tt" className="field" value={trangThai} onChange={(e) => setTrangThai(e.target.value)}>
            <option value="">{t('phieuThu.loc.tatCa')}</option>
            {(['da-xac-nhan', 'cho-xac-nhan', 'huy-mot-phan', 'da-huy'] as const).map((s) => (
              <option key={s} value={s}>
                {t(`phieuThu.tt.${s}`)}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('phieuThu.loai')} htmlFor="pt-loai">
          <select id="pt-loai" className="field" value={loaiTT} onChange={(e) => setLoaiTT(e.target.value)}>
            <option value="">{t('phieuThu.loc.tatCa')}</option>
            {(['dat_coc', 'thanh_toan_du', 'thanh_toan_phan_thieu'] as const).map((l) => (
              <option key={l} value={l}>
                {t(`phieuThu.loaiTT.${l}`)}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('phieuThu.nguoiThu')} htmlFor="pt-nguoi">
          <select id="pt-nguoi" className="field" value={nguoiThu} onChange={(e) => setNguoiThu(e.target.value)}>
            <option value="">{t('phieuThu.loc.tatCa')}</option>
            {Object.entries(daGap)
              .sort((a, b) => a[1].localeCompare(b[1], 'vi'))
              .map(([id, ten]) => (
                <option key={id} value={id}>
                  {ten}
                </option>
              ))}
          </select>
        </FormField>
        <FormField label={t('phieuThu.loc.soTien')} htmlFor="pt-tien-tu">
          <div className="flex items-center gap-1.5">
            <MoneyInput id="pt-tien-tu" className="w-32" placeholder={t('phieuThu.loc.tienTu')} value={tienTu}
              onValueChange={(v) => setTienTu(v || null)} />
            <span aria-hidden className="text-muted">–</span>
            <MoneyInput className="w-32" placeholder={t('phieuThu.loc.tienDen')} value={tienDen}
              onValueChange={(v) => setTienDen(v || null)} />
          </div>
        </FormField>
        </ThanhLoc>
        {/* Gõ là lọc (300ms sau khi dừng gõ) — CHUAN_UI §5. */}
      </Card>

      {!locationId ? <p className="text-xs text-muted">{t('phieuThu.chonClbDeLap')}</p> : null}

      <div ref={khung}>
      <Card className="overflow-x-auto p-0">
        <QueryState
          isLoading={ds.isLoading}
          isError={ds.isError}
          error={ds.error}
          isEmpty={dsPhieu.length === 0}
          emptyText={t('phieuThu.trong')}
          onRetry={() => void ds.refetch()}
          kieu="bang"
        >
          <Table dinhTieuDe dinhCotDau>
            <thead>
              <tr>
                <Th>{t('phieuThu.so')}</Th>
                <Th>{t('phieuThu.ngay')}</Th>
                <Th>{t('phieuThu.nguoiNop')}</Th>
                <Th>{t('phieuThu.hopDong')}</Th>
                <Th>{t('phieuThu.phuongThuc')}</Th>
                <Th>{t('phieuThu.loai')}</Th>
                <Th className="text-right">{t('phieuThu.tongTien')}</Th>
                <Th>{t('phieuThu.trangThai')}</Th>
                <Th>{t('phieuThu.nguoiThu')}</Th>
              </tr>
            </thead>
            <tbody>
              {dsPhieu.map((p) => (
                <tr key={p.id} className="cursor-pointer hover:bg-brand-soft" onClick={() => setChon(p.id)}>
                  <Td className="font-mono text-xs font-semibold">{p.soPhieu}</Td>
                  <Td className="whitespace-nowrap text-xs">{fmtDateTime(p.lucThu)}</Td>
                  <Td>{p.nguoiNopTen}</Td>
                  <Td className="text-xs">{[...new Set(p.dong.map((d) => d.maHopDong).filter(Boolean))].join(', ')}</Td>
                  <Td>{t(`phieuThu.pt.${p.phuongThuc}`)}</Td>
                  <Td className="text-xs">{t(`phieuThu.loaiTT.${p.loaiThanhToan}`)}</Td>
                  <Td className="text-right font-semibold tabular-nums">{money(p.tongTien)}</Td>
                  <Td>
                    <Pill tone={TONE[p.trangThai]}>{t(`phieuThu.tt.${p.trangThai}`)}</Pill>
                  </Td>
                  <Td className="text-xs">{p.nguoiThuTen}</Td>
                </tr>
              ))}
            </tbody>
          </Table>
          <p className="border-t border-line px-3 py-2 text-right text-sm text-muted">
            {t('phieuThu.tongCong', { so: ds.data?.total ?? 0 })}{' '}
            <span className="font-bold tabular-nums text-ink">{money(tong)}</span>
          </p>
        </QueryState>
      </Card>
      </div>
      {ds.data ? (
        <Pagination
          page={ds.data.page}
          pageCount={ds.data.totalPages}
          onPageChange={loc.doiTrang}
          tongSo={ds.data.total}
          kichThuoc={loc.kichThuoc}
          onKichThuoc={loc.doiKichThuoc}
          cuonToi={khung}
        />
      ) : null}

      <ChiTietPhieu id={chon} onDong={() => setChon(null)} />
      {locationId ? (
        <LapPhieuForm
          open={moLap}
          onOpenChange={setMoLap}
          locationId={locationId}
          onXong={(ph) => {
            setMoLap(false);
            setChon(ph.id);
          }}
        />
      ) : null}
    </div>
  );
}

/* ════════════════════════ Lập phiếu ════════════════════════ */

export function LapPhieuForm({
  open,
  onOpenChange,
  locationId,
  onXong,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  locationId: string;
  onXong: (ph: PhieuThu) => void;
}) {
  const t = useT();
  const uid = useId();
  const lap = useLapPhieu();
  const [q, setQ] = useState('');
  const tim = useDebouncedValue(q.trim(), 300);
  const conNo = useHopDongConNo(open ? locationId : undefined, tim);
  const [chon, setChon] = useState<Record<string, number>>({});
  const [nguoiNop, setNguoiNop] = useState('');
  const [sdt, setSdt] = useState('');
  const [khachNop, setKhachNop] = useState<string | undefined>(undefined);
  const [phuongThuc, setPhuongThuc] = useState<'tien-mat' | 'chuyen-khoan' | 'the'>('tien-mat');
  const [soBienNhan, setSoBienNhan] = useState('');
  const [soDaGui, setSoDaGui] = useState<string | null>(null);
  const [anhBill, setAnhBill] = useState<string | null>(null);
  const kiemSo = useKiemSoBienNhan(open ? locationId : undefined, soBienNhan);
  const coBill = phuongThuc !== 'tien-mat';
  const [ghiChu, setGhiChu] = useState('');
  const [khoa, setKhoa] = useState(khoaChongLap);
  const [nho, setNho] = useState<Record<string, HopDongConNo>>({});

  const ds = useMemo(() => conNo.data ?? [], [conNo.data]);
  const dong = Object.entries(chon);
  const tong = dong.reduce((s, [, v]) => s + (v || 0), 0);
  const coDongVuotNo = dong.some(([id, soTien]) => {
    const hopDong = nho[id];
    return hopDong !== undefined && soTien > hopDong.conPhaiThu;
  });
  const loi = lap.error instanceof ApiError ? lap.error.fieldErrors : {};

  const datLai = () => {
    setChon({});
    setNho({});
    setNguoiNop('');
    setSdt('');
    setKhachNop(undefined);
    setSoBienNhan('');
    setSoDaGui(null);
    setAnhBill(null);
    setGhiChu('');
    setQ('');
    setKhoa(khoaChongLap());
    lap.reset();
  };

  const bat = (hd: HopDongConNo) => {
    setChon((c) => {
      const moi = { ...c };
      if (hd.hopDongId in moi) delete moi[hd.hopDongId];
      else moi[hd.hopDongId] = hd.conPhaiThu;
      return moi;
    });
    setNho((n) => ({ ...n, [hd.hopDongId]: hd }));
    if (!nguoiNop && hd.khachHangTen) {
      setNguoiNop(hd.khachHangTen);
      setSdt(hd.sdt ?? '');
      setKhachNop(hd.khachHangId ?? undefined);
    }
  };

  const gui = () => {
    if (dong.length === 0 || !nguoiNop.trim() || coDongVuotNo || kiemSo.chan) return;
    setSoDaGui(soBienNhan);
    lap.mutate(
      {
        locationId,
        nguoiNopKhachId: khachNop,
        nguoiNopTen: nguoiNop.trim(),
        nguoiNopSdt: sdt.trim() || undefined,
        phuongThuc,
        ghiChu: ghiChu.trim() || undefined,
        dong: dong.map(([hopDongId, soTien]) => ({ hopDongId, soTien })),
        idempotencyKey: khoa,
        soBienNhan: soBienNhan.trim() || undefined,
        anhBill: coBill && anhBill ? anhBill : undefined,
      },
      {
        onSuccess: (ph) => {
          toast.ok(t('phieuThu.daLap', { so: ph.soPhieu, tien: money(ph.tongTien) }));
          datLai();
          onXong(ph);
        },
      },
    );
  };

  /* Đang lập dở (đã chọn hợp đồng hoặc gõ thông tin) → đóng hộp thì hỏi "Bỏ thay đổi?". */
  const chuaLuu = Object.keys(chon).length > 0 || Boolean(nguoiNop.trim() || sdt.trim() || soBienNhan.trim() || ghiChu.trim() || anhBill);
  return (
    <HopThoai
      open={open}
      onOpenChange={(m) => {
        if (!m) datLai();
        onOpenChange(m);
      }}
      title={t('phieuThu.lap')}
      description={t('phieuThu.lapMoTa')}
      size="lg"
      focusODau
      chuaLuu={chuaLuu && !lap.isPending}
    >
      <VungNhap className="space-y-4">
        <section className="space-y-2">
          <input
            type="search"
            data-enter="rieng"
            className="field w-full"
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder={t('phieuThu.timHopDong')}
            aria-label={t('phieuThu.timHopDong')}
          />
          <QueryState
            isLoading={conNo.isLoading}
            isError={conNo.isError}
            error={conNo.error}
            isEmpty={ds.length === 0}
            emptyText={t('phieuThu.khongCoHopDongNo')}
          >
            <ul className="max-h-56 divide-y divide-line overflow-y-auto rounded-control border border-line">
              {ds.map((hd) => (
                <li key={hd.hopDongId}>
                  <label className="flex cursor-pointer items-center gap-3 px-3 py-2 text-sm hover:bg-brand-soft">
                    <input type="checkbox" checked={hd.hopDongId in chon} onChange={() => bat(hd)} />
                    <span className="min-w-0 flex-1">
                      <span className="font-semibold text-ink">{hd.maHopDong}</span>{' '}
                      <span className="text-ink">{hd.khachHangTen}</span>{' '}
                      <span className="text-xs text-muted">{hd.sdt}</span>
                      <span className="block truncate text-xs text-muted">{hd.sanPham.join(', ')}</span>
                    </span>
                    <span className="text-right text-xs text-muted">
                      {t('phieuThu.conNo')}
                      <span className="block font-semibold tabular-nums text-bad">{money(hd.conPhaiThu)}</span>
                    </span>
                  </label>
                </li>
              ))}
            </ul>
          </QueryState>
        </section>

        {dong.length > 0 ? (
          <section className="space-y-2">
            <h4 className="text-sm font-semibold text-ink">{t('phieuThu.soTienTungHopDong')}</h4>
            {dong.map(([id, soTien]) => {
              const hd = nho[id];
              const i = dong.findIndex(([x]) => x === id);
              return (
                <div key={id} className="flex flex-wrap items-center gap-2 text-sm">
                  <span className="w-28 font-semibold">{hd?.maHopDong}</span>
                  <span className="min-w-0 flex-1 truncate text-muted">{hd?.khachHangTen}</span>
                  <MoneyInput
                    className="w-44"
                    value={soTien}
                    onValueChange={(v) => setChon((c) => ({ ...c, [id]: v ?? 0 }))}
                    aria-label={t('phieuThu.soTien')}
                  />
                  {loi[`dong[${i}].soTien`] ? <span className="w-full text-xs text-bad">{loi[`dong[${i}].soTien`]}</span> : null}
                  {hd && soTien > hd.conPhaiThu ? (
                    <span className="w-full text-xs text-bad">{t('phieuThu.vuotNo', { con: money(hd.conPhaiThu) })}</span>
                  ) : null}
                </div>
              );
            })}
          </section>
        ) : null}

        <div className="grid gap-3 md:grid-cols-2">
          <FormField label={t('phieuThu.nguoiNop')} htmlFor={`${uid}-nn`} required error={loi.nguoiNopTen}>
            <input
              id={`${uid}-nn`}
              className="field"
              value={nguoiNop}
              onChange={(e) => {
                setNguoiNop(e.target.value);
                setKhachNop(undefined);
              }}
            />
          </FormField>
          <FormField label={t('phieuThu.sdt')} htmlFor={`${uid}-sdt`}>
            <input id={`${uid}-sdt`} className="field" value={sdt} onChange={(e) => setSdt(e.target.value)} />
          </FormField>
          <FormField label={t('phieuThu.phuongThuc')} htmlFor={`${uid}-pt`} required error={loi.phuongThuc}>
            <select
              id={`${uid}-pt`}
              className="field"
              value={phuongThuc}
              onChange={(e) => setPhuongThuc(e.target.value as typeof phuongThuc)}
            >
              {(['tien-mat', 'chuyen-khoan', 'the'] as const).map((p) => (
                <option key={p} value={p}>
                  {t(`phieuThu.pt.${p}`)}
                </option>
              ))}
            </select>
          </FormField>
          <OSoBienNhan
            value={soBienNhan}
            onChange={setSoBienNhan}
            kiem={kiemSo}
            error={soDaGui === soBienNhan ? loi.soBienNhan : undefined}
            disabled={lap.isPending}
          />
        </div>
        {coBill ? (
          <ChonAnhBill value={anhBill} onChange={setAnhBill} error={loi.anhBill} disabled={lap.isPending} />
        ) : null}
        <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`}>
          <input id={`${uid}-gc`} className="field" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
        </FormField>
        {loi.dong ? <p className="text-xs text-bad">{loi.dong}</p> : null}
        <p className="rounded-control bg-brand-tint px-3 py-2 text-xs text-brand-ink">{t('phieuThu.xacNhanNgay')}</p>

        <div className="flex items-center justify-between gap-2 border-t border-line pt-3">
          <span className="text-sm text-muted">
            {t('phieuThu.tongPhieu')} <span className="text-lg font-bold tabular-nums text-ink">{money(tong)}</span>
          </span>
          <Button
            data-nut-luu
            onClick={gui}
            disabled={lap.isPending || dong.length === 0 || !nguoiNop.trim() || tong <= 0 || coDongVuotNo || kiemSo.chan}
          >
            {lap.isPending ? t('state.dangLuu') : t('phieuThu.lapNut', { so: dong.length })}
          </Button>
        </div>
      </VungNhap>
    </HopThoai>
  );
}

/* ════════════════════════ Ảnh bill ════════════════════════ */

/** Xem / đính kèm / thay ảnh bill của một phiếu đã lập (khách gửi bill muộn). */
function AnhBillPhieu({ phieu, suaDuoc }: { phieu: PhieuThu; suaDuoc: boolean }) {
  const t = useT();
  const dat = useDatAnhBill();
  const [mo, setMo] = useState(false);
  const [anh, setAnh] = useState<string | null>(null);
  const loi = dat.error instanceof ApiError ? dat.error.fieldErrors.anhBill : undefined;

  return (
    <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
      {phieu.coAnhBill ? (
        <Button variant="link"
          className="min-h-0 px-0"
          onClick={() => void moPdf(() => phieuThuApi.anhBill(phieu.id)).catch(() => toast.error(t('phieuThu.anhBill.khongMo')))}
        >
          {t('phieuThu.anhBill.xem')}
        </Button>
      ) : (
        <span className="text-muted">{t('phieuThu.anhBill.chua')}</span>
      )}
      {suaDuoc ? (
        <Button variant="link"
          className="min-h-0 px-0 text-xs text-muted hover:text-brand"
          onClick={() => {
            setAnh(null);
            dat.reset();
            setMo(true);
          }}
        >
          {phieu.coAnhBill ? t('phieuThu.anhBill.thay') : t('phieuThu.anhBill.dinhKem')}
        </Button>
      ) : null}
      <HopThoai open={mo} onOpenChange={setMo} title={t('phieuThu.anhBill.dinhKemTieuDe', { so: phieu.soPhieu })}>
        <div className="space-y-3">
          <ChonAnhBill value={anh} onChange={setAnh} error={loi} disabled={dat.isPending} />
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => setMo(false)}>
              {t('action.huy')}
            </Button>
            <Button
              disabled={!anh || dat.isPending}
              onClick={() =>
                anh &&
                dat.mutate(
                  { id: phieu.id, anhBill: anh },
                  {
                    onSuccess: () => {
                      setMo(false);
                      toast.ok(t('phieuThu.anhBill.daLuu'));
                    },
                  },
                )
              }
            >
              {dat.isPending ? t('state.dangLuu') : t('action.luu')}
            </Button>
          </div>
        </div>
      </HopThoai>
    </span>
  );
}

/* ════════════════════════ Chi tiết ════════════════════════ */

function ChiTietPhieu({ id, onDong }: { id: string | null; onDong: () => void }) {
  const t = useT();
  const user = useSession();
  const q = usePhieu(id);
  const inPhieu = useInPhieu();
  const sua = useSuaPhieu();
  const huy = useHuyPhieu();
  const [dangSua, setDangSua] = useState(false);
  const [moHuy, setMoHuy] = useState(false);
  const [lyDo, setLyDo] = useState('');
  const [f, setF] = useState({ nguoiNopTen: '', nguoiNopSdt: '', maGiaoDich: '', ghiChu: '' });
  const p = q.data;
  const b = p?.clb.id;
  const inDuoc = Boolean(b) && (coQuyenTaiClb(user, 'RECEIPT_PRINT', b) || coQuyenTaiClb(user, 'PAYMENT_COLLECT', b));
  const suaDuoc = Boolean(p?.suaDuoc) && (coQuyenTaiClb(user, 'PAYMENT_COLLECT', b) || coQuyenTaiClb(user, 'PAYMENT_VOID_APPROVE', b));
  const huyDuoc =
    Boolean(p) && p?.trangThai !== 'da-huy' &&
    (coQuyenTaiClb(user, 'PAYMENT_VOID_REQUEST', b) || coQuyenTaiClb(user, 'PAYMENT_VOID_APPROVE', b));

  const bamIn = () => {
    if (!p) return;
    inPhieu.mutate(p.id, {
      onSuccess: (kq) => {
        if (kq.banSao) toast.info(t('phieuThu.inLaiBao'));
        void moPdf(() => phieuThuApi.pdf(p.id));
      },
    });
  };

  return (
    <Drawer
      open={id !== null}
      onOpenChange={(m) => {
        if (!m) {
          setDangSua(false);
          onDong();
        }
      }}
      title={p ? p.soPhieu : t('phieuThu.chiTiet')}
      description={p ? `${p.clb.ten} · ${fmtDateTime(p.lucThu)}` : undefined}
      size="lg"
    >
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {p ? (
          <div className="space-y-4 text-sm">
            <div className="flex flex-wrap items-center gap-2">
              <Pill tone={TONE[p.trangThai]}>{t(`phieuThu.tt.${p.trangThai}`)}</Pill>
              <Pill>{t(`phieuThu.loaiTT.${p.loaiThanhToan}`)}</Pill>
              <Pill>{t(`phieuThu.pt.${p.phuongThuc}`)}</Pill>
              {p.soLanIn > 0 ? <span className="text-xs text-muted">{t('phieuThu.daIn', { lan: p.soLanIn })}</span> : null}
            </div>

            {dangSua ? (
              <VungNhap className="grid gap-2 rounded-control border border-line p-3 md:grid-cols-2">
                <FormField label={t('phieuThu.nguoiNop')} htmlFor="sp-nn">
                  <input id="sp-nn" className="field" value={f.nguoiNopTen} onChange={(e) => setF({ ...f, nguoiNopTen: e.target.value })} />
                </FormField>
                <FormField label={t('phieuThu.sdt')} htmlFor="sp-sdt">
                  <input id="sp-sdt" className="field" value={f.nguoiNopSdt} onChange={(e) => setF({ ...f, nguoiNopSdt: e.target.value })} />
                </FormField>
                <FormField label={t('chung.ghiChu')} htmlFor="sp-gc">
                  <input id="sp-gc" className="field" value={f.ghiChu} onChange={(e) => setF({ ...f, ghiChu: e.target.value })} />
                </FormField>
                <p className="text-xs text-muted md:col-span-2">{t('phieuThu.suaGhiChu')}</p>
                <div className="flex justify-end gap-2 md:col-span-2">
                  <Button variant="ghost" size="sm" onClick={() => setDangSua(false)}>
                    {t('action.huy')}
                  </Button>
                  <Button
                    data-nut-luu
                    size="sm"
                    disabled={sua.isPending || !f.nguoiNopTen.trim()}
                    onClick={() =>
                      sua.mutate(
                        { id: p.id, input: f },
                        {
                          onSuccess: () => {
                            setDangSua(false);
                            toast.ok(t('phieuThu.daSua'));
                          },
                        },
                      )
                    }
                  >
                    {t('action.luu')}
                  </Button>
                </div>
              </VungNhap>
            ) : (
              <dl className="grid grid-cols-[10rem_1fr] gap-x-3 gap-y-1">
                <dt className="text-muted">{t('phieuThu.nguoiNop')}</dt>
                <dd>{p.nguoiNopTen}</dd>
                <dt className="text-muted">{t('phieuThu.sdt')}</dt>
                <dd>{p.nguoiNopSdt ?? '—'}</dd>
                <dt className="text-muted">{t('phieuThu.loaiThe')}</dt>
                <dd>{p.loaiThe.join('; ') || '—'}</dd>
                <dt className="text-muted">{t('phieuThu.nguoiThu')}</dt>
                <dd>{p.nguoiThuTen}</dd>
                {/* Phiếu cũ còn mã giao dịch gõ tay; phiếu mới dùng ảnh bill. */}
                {p.maGiaoDich ? (
                  <>
                    <dt className="text-muted">{t('phieuThu.maGiaoDich')}</dt>
                    <dd>{p.maGiaoDich}</dd>
                  </>
                ) : null}
                <dt className="text-muted">{t('phieuThu.anhBill.nhan')}</dt>
                <dd>
                  <AnhBillPhieu phieu={p} suaDuoc={suaDuoc} />
                </dd>
                <dt className="text-muted">{t('chung.ghiChu')}</dt>
                <dd>{p.ghiChu ?? '—'}</dd>
              </dl>
            )}

            <Table>
              <thead>
                <tr>
                  <Th>{t('phieuThu.hopDong')}</Th>
                  <Th>{t('phieuThu.khach')}</Th>
                  <Th className="text-right">{t('phieuThu.soTien')}</Th>
                  <Th>{t('phieuThu.trangThai')}</Th>
                </tr>
              </thead>
              <tbody>
                {p.dong.map((d) => (
                  <tr key={d.khoanThuId}>
                    <Td>
                      <span className="font-semibold">{d.maHopDong ?? '—'}</span>
                      <span className="block text-xs text-muted">{d.sanPham}</span>
                    </Td>
                    <Td>{d.khachHangTen}</Td>
                    <Td className="text-right tabular-nums">{money(d.soTien)}</Td>
                    <Td>
                      <Pill tone={d.trangThai === 'da-xac-nhan' ? 'ok' : d.trangThai === 'cho-xac-nhan' ? 'warn' : 'bad'}>
                        {t(`phieuThu.ttKhoan.${d.trangThai}`)}
                      </Pill>
                      {d.choDuyetHuy ? <span className="ml-1 text-xs text-warn">{t('phieuThu.choDuyetHuy')}</span> : null}
                      {d.doiSoat ? (
                        <span className="block text-xs text-muted">{t(`phieuThu.doiSoat.${d.doiSoat}`)}</span>
                      ) : null}
                    </Td>
                  </tr>
                ))}
              </tbody>
            </Table>

            <dl className="grid grid-cols-[1fr_auto] gap-x-3 gap-y-1 rounded-control bg-brand-tint/50 p-3">
              <dt>{t('phieuThu.phiHoiVien')}</dt>
              <dd className="text-right tabular-nums">{money(p.phiHoiVien)}</dd>
              <dt>{t('phieuThu.phiPt')}</dt>
              <dd className="text-right tabular-nums">{money(p.phiPt)}</dd>
              <dt>{t('phieuThu.phiKhac')}</dt>
              <dd className="text-right tabular-nums">{money(p.phiKhac)}</dd>
              <dt className="text-xs text-muted">{t('phieuThu.truocThueThue')}</dt>
              <dd className="text-right text-xs tabular-nums text-muted">
                {money(p.tienTruocThue)} / {money(p.tienThue)}
              </dd>
              <dt className="font-bold">{t('phieuThu.tongTien')}</dt>
              <dd className="text-right text-base font-bold tabular-nums">{money(p.tongTien)}</dd>
              <dt className="col-span-2 text-xs italic text-muted">{p.bangChu}</dt>
            </dl>

            <div className="flex flex-wrap gap-2 border-t border-line pt-3">
              {/* 18/12/2026: view the receipt PDF without counting a print (anyone who can open the receipt). */}
              <Button
                variant={inDuoc && p.trangThai !== 'da-huy' ? 'ghost' : 'primary'}
                onClick={() => void moPdf(() => phieuThuApi.pdf(p.id)).catch(() => toast.error(t('phieuThu.khongMoPdf')))}
              >
                <Eye className="h-4 w-4" aria-hidden />
                {t('phieuThu.xemPhieu')}
              </Button>
              {inDuoc && p.trangThai !== 'da-huy' ? (
                <Button onClick={bamIn} disabled={inPhieu.isPending}>
                  <Printer className="h-4 w-4" aria-hidden />
                  {p.soLanIn > 0 ? t('phieuThu.inLai') : t('phieuThu.in')}
                </Button>
              ) : null}
              {suaDuoc && !dangSua ? (
                <Button
                  variant="ghost"
                  onClick={() => {
                    setF({
                      nguoiNopTen: p.nguoiNopTen,
                      nguoiNopSdt: p.nguoiNopSdt ?? '',
                      maGiaoDich: p.maGiaoDich ?? '',
                      ghiChu: p.ghiChu ?? '',
                    });
                    setDangSua(true);
                  }}
                >
                  <Pencil className="h-4 w-4" aria-hidden />
                  {t('phieuThu.sua')}
                </Button>
              ) : null}
              {huyDuoc ? (
                <Button variant="danger" onClick={() => setMoHuy(true)}>
                  <XCircle className="h-4 w-4" aria-hidden />
                  {t('phieuThu.huy')}
                </Button>
              ) : null}
            </div>

            <HopThoai open={moHuy} onOpenChange={setMoHuy} title={t('phieuThu.huyTieuDe', { so: p.soPhieu })} description={t('phieuThu.huyMoTa')}>
              <div className="space-y-3">
                <textarea className="field min-h-24" value={lyDo} onChange={(e) => setLyDo(e.target.value)} placeholder={t('phieuThu.lyDoHuy')} />
                <div className="flex justify-end gap-2">
                  <Button variant="ghost" onClick={() => setMoHuy(false)}>
                    {t('action.huy')}
                  </Button>
                  <Button
                    variant="danger"
                    disabled={!lyDo.trim() || huy.isPending}
                    onClick={() =>
                      huy.mutate(
                        { id: p.id, lyDo: lyDo.trim() },
                        {
                          onSuccess: () => {
                            setMoHuy(false);
                            setLyDo('');
                            toast.ok(t('phieuThu.daGuiHuy'));
                          },
                        },
                      )
                    }
                  >
                    {t('phieuThu.guiHuy')}
                  </Button>
                </div>
              </div>
            </HopThoai>
          </div>
        ) : null}
      </QueryState>
    </Drawer>
  );
}
