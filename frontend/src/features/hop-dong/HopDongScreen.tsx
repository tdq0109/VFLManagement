'use client';

import { useMemo, useRef, useState } from 'react';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { ArrowRight } from 'lucide-react';
import { ConfirmDialog, Drawer, Pagination, QueryState, toast } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { taiKhoanNhanTienCua } from '@/lib/locations';
import { HopDongDetail } from './components/HopDongDetail';
import { HopDongFilters, type HopDongFilterValue } from './components/HopDongFilters';
import { HopDongForm } from './components/HopDongForm';
import { HopDongTable } from './components/HopDongTable';
import { useHopDongDetail, useHopDongList } from './hooks/useHopDong';
import {
  useChuyenTrangThai,
  useGanNguoiBan,
  useThanhToanHopDong,
  useXacNhanDaThanhToan,
  useUpdateHopDong,
} from './hooks/useHopDongMutations';
import { useKhachHangChon, useKhuyenMaiDangChay } from './hooks/useNguonChon';
import { useDanhMucLead } from '@/features/lead/hooks/useLead';
import { nguoiTuVanTuDanhMuc } from './components/SaleBanChon';
import { ContractImportActions } from '@/features/contract-import';
import { viSaoKhongChuyenDuoc } from './hop-dong';
import { lyDoThanhChu } from './lyDo';
import {
  HANH_DONG_KHOA,
  type HopDongInput,
  type HopDongListParams,
  type ThanhToanInput,
  type TrangThaiHopDong,
} from './types';

/* Container của nhóm Hợp đồng: nối hook ↔ component, giữ máy trạng thái của các
   panel. Không có quy tắc nghiệp vụ nào ở đây — mọi điều kiện đi tiếp nằm trong
   `hop-dong.ts` và đã có test.

   30/10: màn này KHÔNG lập hợp đồng mới nữa. Hợp đồng lập ở đây cho khách không có lead đang mở
   thì không gắn lead → không tính doanh số cho sale nào (5 hợp đồng tháng 10 đã phải sửa tay).
   Lập hợp đồng đi từ màn Lead ("Lập hợp đồng ngay" ở mọi bước; khách cũ mua thêm → "Khách mua
   thêm" trên lead đã thành công). Màn này còn: xem, sửa báo giá, phát hành, ký, thu, kích hoạt. */

/** Bộ lọc trên URL (CHUAN_UI §5) — hằng ngoài component. Chuỗi rỗng = không lọc. */
const LOC_HD = {
  search: '', trangThai: '', theo: '', tuNgay: '', denNgay: '', tuGio: '', denGio: '', loaiGoi: '', saleId: '', thanhToan: '',
};
const KHOA_LOC = ['trangThai', 'theo', 'tuNgay', 'denNgay', 'tuGio', 'denGio', 'loaiGoi', 'saleId', 'thanhToan'] as const;

type Panel =
  | { mode: 'closed' }
  | { mode: 'detail'; id: string }
  | { mode: 'edit'; id: string };

function fieldErrorsOf(err: unknown): Record<string, string> | undefined {
  return err instanceof ApiError ? err.fieldErrors : undefined;
}

export function HopDongScreen() {
  const t = useT();
  const user = useSession();
  const { current: locationScope, options: locationOptions } = useLocationScope();
  const locationId = locationScope === ALL_LOCATIONS ? undefined : locationScope;

  /* Trang, số dòng, bộ lọc nằm trên URL: F5 / quay lại / gửi đường dẫn không mất; đổi CLB về trang 1. */
  const ds = useTrangThaiUrl({ phamVi: locationScope, loc: LOC_HD });
  const [chuTim, setChuTim] = useOTimUrl(ds.loc.search, (v) => ds.doiLoc({ search: v }));
  const filters = useMemo(
    () =>
      ({
        search: chuTim,
        ...Object.fromEntries(KHOA_LOC.filter((k) => ds.loc[k]).map((k) => [k, ds.loc[k]])),
      }) as HopDongFilterValue,
    [chuTim, ds.loc],
  );
  const page = ds.trang;
  const khung = useRef<HTMLDivElement>(null);
  const [formChuaLuu, setFormChuaLuu] = useState(false);
  /* 03/11: `?mo=<id>` (liên kết "Mở hợp đồng" ở bước Chốt đăng ký của Lead) mở sẵn chi tiết hợp đồng đó. */
  const moTuUrl = useSearchParams().get('mo');
  const router = useRouter();
  const pathname = usePathname();
  const [panel, setPanel] = useState<Panel>(() => (moTuUrl ? { mode: 'detail', id: moTuUrl } : { mode: 'closed' }));
  const [hvSearch, setHvSearch] = useState('');
  /* Mọi bước của máy trạng thái đều đi qua hộp xác nhận — hợp đồng là chứng từ,
     không có bước nào bấm nhầm mà lùi lại được ở 12a. */
  const [xacNhan, setXacNhan] = useState<TrangThaiHopDong | null>(null);
  const [ghiChu, setGhiChu] = useState('');
  /* Ảnh chữ ký giữ tạm từ lúc bấm ở khung ký tới lúc bấm xác nhận. `null` =
     ký giấy, hệ chỉ ghi nhận trạng thái như trước khi có gói `signature-pad`. */
  const [chuKy, setChuKy] = useState<string | null>(null);

  /* Chữ tìm trên URL đã trễ 300ms và đã cắt khoảng trắng (useOTimUrl). */
  const debouncedSearch = ds.loc.search;
  const debouncedHvSearch = useDebouncedValue(hvSearch.trim(), 300);

  const params: HopDongListParams = useMemo(
    () => ({
      page,
      pageSize: ds.kichThuoc,
      search: debouncedSearch || undefined,
      trangThai: filters.trangThai,
      locationId,
      /* Chỉ gửi mốc khi có lọc ngày / giờ — mặc định backend là ngày lập. */
      theo: filters.theo,
      tuNgay: filters.tuNgay,
      denNgay: filters.denNgay,
      tuGio: filters.tuGio,
      denGio: filters.denGio,
      loaiGoi: filters.loaiGoi,
      saleId: filters.saleId,
      thanhToan: filters.thanhToan,
    }),
    [page, ds.kichThuoc, debouncedSearch, filters.trangThai, filters.theo, filters.tuNgay, filters.denNgay, filters.tuGio,
      filters.denGio, filters.loaiGoi, filters.saleId, filters.thanhToan, locationId],
  );

  const list = useHopDongList(params);

  const activeId = panel.mode === 'detail' || panel.mode === 'edit' ? panel.id : null;
  const detail = useHopDongDetail(activeId);

  const dangSoanThao = panel.mode === 'edit';
  const khachHangChon = useKhachHangChon(debouncedHvSearch, dangSoanThao);
  const khuyenMaiChon = useKhuyenMaiDangChay(dangSoanThao);
  /* 30/10: nhân viên tư vấn (Sale + PT) — sửa báo giá và gán người bán ở chi tiết (31/10). */
  const danhMucLead = useDanhMucLead(locationId);
  const saleOptions = useMemo(() => nguoiTuVanTuDanhMuc(danhMucLead.data), [danhMucLead.data]);

  const updateMut = useUpdateHopDong();
  const chuyenMut = useChuyenTrangThai();
  const thuMut = useThanhToanHopDong();
  const xacNhanMut = useXacNhanDaThanhToan();
  const ganNguoiBanMut = useGanNguoiBan();

  const close = () => {
    setPanel({ mode: 'closed' });
    /* Bỏ `?mo=` để tải lại trang không mở lại hợp đồng vừa đóng — GIỮ các tham số lọc khác. */
    if (moTuUrl) {
      const moi = new URLSearchParams(window.location.search);
      moi.delete('mo');
      const qs = moi.toString();
      router.replace(qs ? `${pathname}?${qs}` : pathname, { scroll: false });
    }
  };

  /** Gõ tìm: giữ chữ tại chỗ, URL ghi sau 300ms. Đổi lọc khác: một lần ghi URL (về trang 1). */
  function changeFilters(next: HopDongFilterValue) {
    if (next.search !== chuTim) setChuTim(next.search);
    const khac = KHOA_LOC.filter((k) => (next[k] ?? '') !== (filters[k] ?? ''));
    if (khac.length > 0) ds.doiLoc(Object.fromEntries(khac.map((k) => [k, String(next[k] ?? '')])));
  }

  function submitEdit(input: HopDongInput) {
    if (panel.mode !== 'edit') return;
    const { id } = panel;
    updateMut.reset();
    updateMut.mutate({ id, input }, { onSuccess: () => setPanel({ mode: 'detail', id }) });
  }

  function submitThanhToan(input: ThanhToanInput, khoaLanThu: string) {
    if (!hd) return;
    thuMut.reset();
    thuMut.mutate({ id: hd.id, input, khoaLanThu });
  }

  function moXacNhan(den: TrangThaiHopDong, ky?: string | null) {
    setGhiChu('');
    setChuKy(ky ?? null);
    setXacNhan(den);
  }

  function chuyen() {
    if (!hd || !xacNhan) return;
    /* Chặn lần cuối trước khi gọi API — dữ liệu có thể đã đổi từ lúc mở hộp
       thoại. Backend vẫn kiểm lại và trả 409 nếu trễ hơn nữa. */
    const lyDo = viSaoKhongChuyenDuoc(hd, xacNhan, user);
    if (lyDo) {
      toast.error(lyDoThanhChu(t, lyDo));
      return;
    }
    if (xacNhan === 'da-huy' && ghiChu.trim() === '') {
      toast.error(t('hopDong.nhapLyDoHuy'));
      return;
    }
    chuyenMut.reset();
    chuyenMut.mutate(
      {
        id: hd.id,
        input: {
          den: xacNhan,
          ghiChu: ghiChu.trim() || undefined,
          /* Chỉ gửi kèm ở đúng bước ký — các bước khác mang theo ảnh là rác. */
          chuKy: xacNhan === 'da-ky' ? chuKy ?? undefined : undefined,
        },
      },
      {
        onSuccess: () => {
          setXacNhan(null);
          setChuKy(null);
        },
      },
    );
  }

  const result = list.data;
  const hd = detail.data;

  /* Tài khoản nhận chuyển khoản tra theo CLB của hợp đồng, không theo CLB đang
     chọn trên thanh trên: Giám đốc xem ở chế độ "Tất cả CLB" mà mở hợp đồng của
     Quận 7 thì hai thứ đó khác nhau, lấy nhầm là khách chuyển tiền về CLB khác.

     Dữ liệu đi kèm hồ sơ người dùng nên không cần gọi API. Không tìm thấy CLB
     thì để trống, KhoiChuyenKhoan tự nói lý do. */
  const taiKhoanCuaHopDong = hd
    ? taiKhoanNhanTienCua(hd.locationId, user.locations)
    : undefined;

  const formProps = {
    hoiVienSearch: hvSearch,
    onHoiVienSearchChange: setHvSearch,
    khachHangOptions: khachHangChon.data?.items ?? [],
    khuyenMai: khuyenMaiChon.data ?? [],
    /* Hợp đồng thuộc đúng CLB đang làm việc; ở chế độ "Tất cả CLB" thì phải chọn. */
    locations: locationId
      ? locationOptions.filter((l) => l.id === locationId)
      : locationOptions,
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <HopDongFilters value={filters} onChange={changeFilters} nguoiBan={saleOptions} />
        <div className="flex flex-wrap items-center gap-3">
          {/* 16/12/2026: nhập hợp đồng từ Excel + lịch sử nhập. */}
          <ContractImportActions />
          {/* 30/10: lập hợp đồng mới đi từ màn Lead để hợp đồng luôn gắn lead (doanh số của sale). */}
          <Link
            href="/lead"
            className="inline-flex items-center gap-1 text-sm font-medium text-brand-ink hover:underline"
          >
            {t('hopDong.lapTuLead')}
            <ArrowRight className="h-3.5 w-3.5" aria-hidden />
          </Link>
        </div>
      </div>

      <QueryState
        kieu="bang"
        isLoading={list.isLoading}
        isError={list.isError}
        error={list.error}
        isEmpty={result !== undefined && result.items.length === 0}
        onRetry={() => list.refetch()}
        emptyText={t('hopDong.khongKhopBoLoc')}
      >
        {result ? (
          <div ref={khung} className="space-y-3">
            <HopDongTable
              rows={result.items}
              onRowClick={(id) => setPanel({ mode: 'detail', id })}
            />
            <Pagination
              page={result.page}
              pageCount={result.totalPages}
              onPageChange={ds.doiTrang}
              tongSo={result.total}
              kichThuoc={ds.kichThuoc}
              onKichThuoc={ds.doiKichThuoc}
              cuonToi={khung}
            />
          </div>
        ) : null}
      </QueryState>

      <Drawer
        open={panel.mode === 'detail' || panel.mode === 'edit'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={panel.mode === 'edit' ? t('hopDong.suaBaoGia') : t('hopDong.chiTiet')}
        size="lg"
        chuaLuu={panel.mode === 'edit' && formChuaLuu && !updateMut.isPending}
      >
        <QueryState
          isLoading={detail.isLoading}
          isError={detail.isError}
          error={detail.error}
          onRetry={() => detail.refetch()}
        >
          {hd && panel.mode === 'edit' ? (
            <HopDongForm
              {...formProps}
              defaultValue={hd}
              locations={locationOptions}
              saleOptions={saleOptions}
              fieldErrors={fieldErrorsOf(updateMut.error)}
              loiLuu={updateMut.error}
              submitting={updateMut.isPending}
              submitLabel={t('hopDong.luuThayDoi')}
              onSubmit={submitEdit}
              onCancel={() => setPanel({ mode: 'detail', id: hd.id })}
              onChuaLuu={setFormChuaLuu}
            />
          ) : null}

          {hd && panel.mode === 'detail' ? (
            <HopDongDetail
              hopDong={hd}
              actor={user}
              taiKhoanNhanTien={taiKhoanCuaHopDong}
              chuyenPending={chuyenMut.isPending}
              thuPending={thuMut.isPending}
              thuFieldErrors={fieldErrorsOf(thuMut.error)}
              duocXacNhanThu={coQuyenTaiClb(user, 'PAYMENT_CONFIRM', hd.locationId)}
              xacNhanPending={xacNhanMut.isPending}
              onEdit={() => setPanel({ mode: 'edit', id: hd.id })}
              onChuyen={moXacNhan}
              onThanhToan={submitThanhToan}
              saleOptions={saleOptions}
              onGanNguoiBan={(ids) => ganNguoiBanMut.mutate({ id: hd.id, saleBanIds: ids })}
              ganNguoiBanPending={ganNguoiBanMut.isPending}
              onXacNhanDaThanhToan={() => xacNhanMut.mutate({
                id: hd.id,
                /* Khoá ổn định theo hợp đồng VÀ số phiếu thu: bấm lại sau khi mất mạng là cùng một lệnh,
                   không phải lệnh thứ hai. 04/11 (trả góp): có phiếu mới (kỳ sau) thì là lần xác nhận khác —
                   khoá chỉ theo hợp đồng sẽ trả lại kết quả của kỳ trước. */
                idempotencyKey: `confirm-payment:${hd.id}:${hd.thanhToan.length}`,
              })}
            />
          ) : null}
        </QueryState>
      </Drawer>

      <ConfirmDialog
        open={xacNhan !== null}
        onOpenChange={(open) => {
          if (!open) setXacNhan(null);
        }}
        title={xacNhan ? t(HANH_DONG_KHOA[xacNhan]) : ''}
        description={
          hd && xacNhan
            ? xacNhan === 'da-huy'
              ? t('hopDong.xacNhanHuy', { ma: hd.maHopDong })
              : xacNhan === 'da-ky'
                ? t('hopDong.xacNhanKy', {
                    ma: hd.maHopDong,
                    ten: hd.hoiVienTen,
                    chuKy: chuKy ? t('hopDong.seLuuChuKy') : t('hopDong.khongKemChuKy'),
                  })
                : t('hopDong.xacNhanChuyen', { ma: hd.maHopDong, ten: hd.hoiVienTen })
            : undefined
        }
        confirmLabel={xacNhan ? t(HANH_DONG_KHOA[xacNhan]) : t('chung.xacNhan')}
        danger={xacNhan === 'da-huy'}
        pending={chuyenMut.isPending}
        onConfirm={chuyen}
      >
        <label htmlFor="hd-ghi-chu" className="text-sm font-medium text-ink">
          {xacNhan === 'da-huy' ? t('hopDong.lyDoHuy') : t('chung.ghiChu')}
          {xacNhan === 'da-huy' ? <span className="text-bad"> *</span> : null}
        </label>
        <input
          id="hd-ghi-chu"
          className="field mt-1"
          value={ghiChu}
          onChange={(e) => setGhiChu(e.target.value)}
          placeholder={
            xacNhan === 'da-huy' ? t('hopDong.viDuLyDoHuy') : t('hopDong.viDuGhiChuChuyen')
          }
        />
      </ConfirmDialog>
    </div>
  );
}
