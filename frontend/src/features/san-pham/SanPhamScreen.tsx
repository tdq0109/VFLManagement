'use client';

import { useMemo, useState } from 'react';
import { Plus } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Button, Drawer, QueryState } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { hasMinRole } from '@/lib/auth/permissions';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useTrangTheoPhamVi } from '@/lib/hooks/useTrangTheoPhamVi';
import { keys } from '@/lib/query/keys';
import { cn } from '@/lib/utils';
import { sanPhamApi } from './api';
import { BangGiaTab } from './components/BangGiaTab';
import { CanhBaoSanPhamCards } from './components/CanhBaoSanPhamCards';
import { KhuyenMaiForm } from './components/KhuyenMaiForm';
import { KhuyenMaiTable } from './components/KhuyenMaiTable';
import { SanPhamDanhSach } from './components/SanPhamDanhSach';
import { SanPhamDetail } from './components/SanPhamDetail';
import { SanPhamForm } from './components/SanPhamForm';
import { SanPhamSubNav } from './components/SanPhamSubNav';
import { SanPhamToolbar } from './components/SanPhamToolbar';
import { VoucherTab } from '@/features/voucher';
import { dungDongMan } from './gia';
import {
  useKhuyenMaiList,
  useSanPhamDetail,
  useSanPhamList,
  useTongQuanSanPham,
} from './hooks/useSanPham';
import {
  useCreateKhuyenMai,
  useCreateSanPham,
  useDatGiaSan,
  useDoiKichHoatKhuyenMai,
  useDoiTrangThaiSanPham,
  useUpdateKhuyenMai,
  useUpdateSanPham,
} from './hooks/useSanPhamMutations';
import { xuatDanhMucXlsx } from './xuatExcel';
import { BO_LOC_RONG } from './types';
import type {
  BoLocSanPham,
  CheDoXemSanPham,
  KhuyenMai,
  KhuyenMaiInput,
  SanPhamInput,
  SanPhamListParams,
  SapXepSanPham,
} from './types';

/* Màn Sản phẩm & Khuyến mãi:

   ┌ Thanh nhóm (SanPhamSubNav) — gói hội viên / dịch vụ / vé ngày / hàng quầy,
   │   kèm số món đang bán và doanh thu nhóm; bấm để lọc
   ├ Cần xử lý (CanhBaoSanPhamCards) — chưa đặt giá sàn, khuyến mãi phá sàn,
   │   biên mỏng, chưa bán được, ngừng bán
   ├ Công cụ (SanPhamToolbar) — tìm, trạng thái, sắp xếp, Bảng/Thẻ, xuất Excel
   ├ Danh sách (SanPhamDanhSach) — bảng mật độ cao hoặc lưới thẻ
   └ Chi tiết (Drawer) — giá & giá sàn, khuyến mãi đang áp, quy cách

   MÀN NÀY KHÔNG TRÌNH BÀY DOANH SỐ. Đã bán bao nhiêu, doanh thu bao nhiêu là
   việc của màn Báo cáo & thống kê; ở đây chúng chỉ làm nặng mỗi lần đổi bộ lọc
   và kéo người đọc sang một câu hỏi khác.

   Hai tab còn lại: Bảng giá (giá sau từng chương trình, xuất Excel) và Khuyến
   mãi. CLB lấy từ thanh trên cùng; đổi CLB thì về trang 1 (useTrangTheoPhamVi).

   Số đếm trên hai dải đầu KHÔNG tính từ trang đang xem mà lấy ở
   `/san-pham/tong-quan`, nếu không thì bấm lọc xong số lại tự đổi theo chính bộ
   lọc vừa bấm. */

const PAGE_SIZE = 20;
/* Bảng giá và tệp xuất lấy cả danh mục một lượt. Danh mục một chuỗi CLB là vài
   chục tới vài trăm dòng; qua ngưỡng này thì phải chuyển sang xuất ở máy chủ
   chứ không kéo thêm. */
const TOAN_BO_SIZE = 500;

type Tab = 'danh-muc' | 'bang-gia' | 'khuyen-mai' | 'voucher';

type Panel =
  | { mode: 'closed' }
  | { mode: 'create' }
  | { mode: 'detail'; id: string }
  | { mode: 'edit'; id: string }
  | { mode: 'km-create' }
  | { mode: 'km-edit'; km: KhuyenMai };

function fieldErrorsOf(err: unknown): Record<string, string> | undefined {
  return err instanceof ApiError ? err.fieldErrors : undefined;
}

export function SanPhamScreen() {
  const t = useT();
  const actor = useSession();
  const qc = useQueryClient();
  const { current: locationScope, options: locationOptions } = useLocationScope();
  const locationId = locationScope === ALL_LOCATIONS ? undefined : locationScope;

  const [tab, setTab] = useState<Tab>('danh-muc');
  const [boLoc, setBoLoc] = useState<BoLocSanPham>(BO_LOC_RONG);
  const [sapXep, setSapXep] = useState<SapXepSanPham>('loai');
  const [cheDoXem, setCheDoXem] = useState<CheDoXemSanPham>('bang');
  /* Số trang tự về 1 khi ĐỔI CLB — xem `useTrangTheoPhamVi`. */
  const { trang: page, doiTrang: setPage, veTrangDau } = useTrangTheoPhamVi(locationScope);
  const [panel, setPanel] = useState<Panel>({ mode: 'closed' });
  const [dangXuat, setDangXuat] = useState(false);
  /* Lỗi lúc xuất tệp hiện ngay cạnh nút chứ không nuốt vào console: người bấm
     xuất mà không thấy tệp đâu sẽ bấm tiếp năm lần nữa. */
  const [loiXuat, setLoiXuat] = useState(false);

  const search = useDebouncedValue(boLoc.search.trim(), 300);

  const params: SanPhamListParams = useMemo(
    () => ({
      page,
      pageSize: PAGE_SIZE,
      search: search || undefined,
      loai: boLoc.loai,
      trangThai: boLoc.trangThai,
      loaiHinh: boLoc.loaiHinh,
      locationIds: boLoc.locationIds,
      canhBao: boLoc.canhBao,
      locationId,
      sort: sapXep,
    }),
    [
      page,
      search,
      boLoc.loai,
      boLoc.trangThai,
      boLoc.loaiHinh,
      boLoc.locationIds,
      boLoc.canhBao,
      locationId,
      sapXep,
    ],
  );

  const list = useSanPhamList(params);
  const tongQuan = useTongQuanSanPham({ locationId, search: search || undefined });
  const khuyenMai = useKhuyenMaiList();

  /* Bảng giá cần cả danh mục đang bán, không chỉ trang hiện tại — và chỉ tải
     khi người dùng thật sự mở tab đó. */
  const bangGiaParams: SanPhamListParams = useMemo(
    () => ({ page: 1, pageSize: TOAN_BO_SIZE, trangThai: ['dang-ban'], locationId, sort: 'loai' }),
    [locationId],
  );
  const bangGia = useSanPhamList(bangGiaParams, tab === 'bang-gia');

  /* Tab Khuyến mãi cần giá của CẢ danh mục để tính cảnh báo phá giá sàn và để
     ô chọn sản phẩm trong form có đủ món; lấy trang đang xem thì một chương
     trình phá sàn ở trang sau sẽ hiện "không vi phạm". Ngăn thêm/sửa khuyến mãi
     mở được từ mọi tab nên truy vấn này bật khi tab Khuyến mãi mở HOẶC khi ngăn
     đang mở. */
  const moNganKhuyenMai = panel.mode === 'km-create' || panel.mode === 'km-edit';
  const khoKiemGia = useSanPhamList(
    { page: 1, pageSize: TOAN_BO_SIZE, locationId },
    tab === 'khuyen-mai' || moNganKhuyenMai,
  );
  const sanPhamsChoKM = useMemo(() => khoKiemGia.data?.items ?? [], [khoKiemGia.data]);

  const activeId = panel.mode === 'detail' || panel.mode === 'edit' ? panel.id : null;
  const detail = useSanPhamDetail(activeId);

  const createMut = useCreateSanPham();
  const updateMut = useUpdateSanPham();
  const giaSanMut = useDatGiaSan();
  const statusMut = useDoiTrangThaiSanPham();
  const kmCreateMut = useCreateKhuyenMai();
  const kmUpdateMut = useUpdateKhuyenMai();
  const kmToggleMut = useDoiKichHoatKhuyenMai();

  const duocSua = hasMinRole(actor, 'manager');
  const close = () => setPanel({ mode: 'closed' });

  const dsKhuyenMai = useMemo(() => khuyenMai.data ?? [], [khuyenMai.data]);
  const rows = useMemo(
    () => dungDongMan(list.data?.items ?? [], dsKhuyenMai),
    [list.data, dsKhuyenMai],
  );

  function doiBoLoc(next: BoLocSanPham) {
    setBoLoc(next);
    veTrangDau();
  }

  /* Xuất theo BỘ LỌC ĐANG CHỌN, không phải theo trang đang xem: người bấm "xuất
     Excel" muốn cả danh sách họ vừa lọc ra, không phải hai chục dòng đầu. Lấy
     thêm một lượt qua fetchQuery để không phải nuôi sẵn một truy vấn nữa. */
  async function xuatExcel() {
    const p: SanPhamListParams = { ...params, page: 1, pageSize: TOAN_BO_SIZE };
    setDangXuat(true);
    setLoiXuat(false);
    try {
      const data = await qc.fetchQuery({
        queryKey: keys.sanPham.list(p),
        queryFn: () => sanPhamApi.list(p),
      });
      xuatDanhMucXlsx(dungDongMan(data.items, dsKhuyenMai), t, { hienClb: !locationId });
    } catch {
      setLoiXuat(true);
    } finally {
      setDangXuat(false);
    }
  }

  function submitCreate(input: SanPhamInput) {
    createMut.reset();
    createMut.mutate(input, { onSuccess: close });
  }

  function submitEdit(input: SanPhamInput) {
    if (panel.mode !== 'edit') return;
    const { id } = panel;
    updateMut.reset();
    updateMut.mutate({ id, input }, { onSuccess: () => setPanel({ mode: 'detail', id }) });
  }

  function submitKhuyenMai(input: KhuyenMaiInput) {
    if (panel.mode === 'km-create') {
      kmCreateMut.reset();
      kmCreateMut.mutate(input, { onSuccess: close });
    } else if (panel.mode === 'km-edit') {
      const { id } = panel.km;
      kmUpdateMut.reset();
      kmUpdateMut.mutate({ id, input }, { onSuccess: close });
    }
  }

  const sp = detail.data;

  const tabs: { id: Tab; label: string }[] = [
    { id: 'danh-muc', label: t('sanPham.danhMuc.tieuDe') },
    { id: 'bang-gia', label: t('sanPham.bangGia') },
    { id: 'khuyen-mai', label: t('khuyenMai.nhom') },
    { id: 'voucher', label: t('voucher.nhom') },
  ];

  const dangLoc =
    Boolean(boLoc.search || boLoc.canhBao) ||
    boLoc.loai.length > 0 ||
    boLoc.trangThai.length > 0 ||
    boLoc.loaiHinh.length > 0 ||
    boLoc.locationIds.length > 0;

  return (
    <div className="space-y-3">
      <div className="flex gap-1 border-b border-line">
        {/* Biến vòng lặp KHÔNG đặt tên `t` — `t` nay là hàm dịch của `useT()`. */}
        {tabs.map((muc) => (
          <button
            key={muc.id}
            type="button"
            onClick={() => setTab(muc.id)}
            className={cn(
              '-mb-px border-b-2 px-3 py-2 text-sm',
              tab === muc.id
                ? 'border-brand font-semibold text-brand-ink'
                : 'border-transparent text-muted hover:text-ink',
            )}
          >
            {muc.label}
          </button>
        ))}
      </div>

      {tab === 'danh-muc' ? (
        <>
          <SanPhamSubNav
            tongQuan={tongQuan.data}
            loai={boLoc.loai}
            onChonLoai={(loai) => doiBoLoc({ ...boLoc, loai })}
          />

          <CanhBaoSanPhamCards
            tongQuan={tongQuan.data}
            active={boLoc.canhBao}
            onChon={(canhBao) => doiBoLoc({ ...boLoc, canhBao })}
          />

          <SanPhamToolbar
            value={boLoc}
            onChange={doiBoLoc}
            locations={locationOptions}
            sapXep={sapXep}
            onSapXep={(s) => {
              setSapXep(s);
              veTrangDau();
            }}
            cheDoXem={cheDoXem}
            onCheDoXem={setCheDoXem}
            onXuatExcel={xuatExcel}
            xuatDuoc={!dangXuat && (list.data?.total ?? 0) > 0}
            onThem={duocSua ? () => setPanel({ mode: 'create' }) : undefined}
          />

          {loiXuat ? (
            <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-xs text-pill-bad-fg">
              {t('sanPham.xuatLoi')}
            </p>
          ) : null}

          <SanPhamDanhSach
            cheDoXem={cheDoXem}
            rows={rows}
            total={list.data?.total ?? 0}
            page={page}
            pageCount={list.data?.totalPages ?? 1}
            onPage={setPage}
            isLoading={list.isLoading}
            isError={list.isError}
            error={list.error}
            onRetry={() => void list.refetch()}
            dangLoc={dangLoc}
            hienClb={!locationId}
            activeId={activeId}
            onOpen={(id) => setPanel({ mode: 'detail', id })}
          />
        </>
      ) : null}

      {tab === 'bang-gia' ? (
        <BangGiaTab
          sanPhams={bangGia.data?.items ?? []}
          khuyenMai={dsKhuyenMai}
          isLoading={bangGia.isLoading || khuyenMai.isLoading}
          isError={bangGia.isError}
          error={bangGia.error}
          onRetry={() => void bangGia.refetch()}
          hienClb={!locationId}
        />
      ) : null}

      {tab === 'khuyen-mai' ? (
        <>
          <div className="flex justify-end">
            {duocSua ? (
              <Button onClick={() => setPanel({ mode: 'km-create' })}>
                <Plus className="h-4 w-4" />
                {t('khuyenMai.them')}
              </Button>
            ) : null}
          </div>

          <div className="overflow-hidden rounded-card border border-line bg-surface shadow-card">
            <QueryState
              isLoading={khuyenMai.isLoading}
              isError={khuyenMai.isError}
              error={khuyenMai.error}
              isEmpty={khuyenMai.data?.length === 0}
              onRetry={() => void khuyenMai.refetch()}
              emptyText={t('khuyenMai.chuaCo')}
            >
              {khuyenMai.data ? (
                <KhuyenMaiTable
                  rows={khuyenMai.data}
                  sanPhams={sanPhamsChoKM}
                  canEdit={duocSua}
                  togglingId={kmToggleMut.isPending ? kmToggleMut.variables?.id : undefined}
                  onEdit={(km) => setPanel({ mode: 'km-edit', km })}
                  onToggle={(km) => kmToggleMut.mutate({ id: km.id, kichHoat: !km.kichHoat })}
                />
              ) : null}
            </QueryState>
          </div>
        </>
      ) : null}

      {tab === 'voucher' ? <VoucherTab sanPhams={sanPhamsChoKM} canEdit={duocSua} /> : null}

      {/* Thêm sản phẩm */}
      <Drawer
        open={panel.mode === 'create'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={t('sanPham.them')}
        description={t('sanPham.giaSanDatSau')}
      >
        <SanPhamForm
          locations={locationOptions}
          fieldErrors={fieldErrorsOf(createMut.error)}
          submitting={createMut.isPending}
          submitLabel={t('action.them')}
          onSubmit={submitCreate}
          onCancel={close}
        />
      </Drawer>

      {/* Chi tiết / sửa sản phẩm */}
      <Drawer
        open={panel.mode === 'detail' || panel.mode === 'edit'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={panel.mode === 'edit' ? t('sanPham.sua') : t('sanPham.chiTiet')}
        className="max-w-xl"
      >
        <QueryState
          isLoading={detail.isLoading}
          isError={detail.isError}
          error={detail.error}
          onRetry={() => void detail.refetch()}
        >
          {sp && panel.mode === 'edit' ? (
            <SanPhamForm
              defaultValue={sp}
              giaSanHienTai={sp.giaSan}
              locations={locationOptions}
              fieldErrors={fieldErrorsOf(updateMut.error)}
              submitting={updateMut.isPending}
              onSubmit={submitEdit}
              onCancel={() => setPanel({ mode: 'detail', id: sp.id })}
            />
          ) : null}

          {sp && panel.mode === 'detail' ? (
            <SanPhamDetail
              sanPham={sp}
              actor={actor}
              khuyenMai={dsKhuyenMai}
              changingStatus={statusMut.isPending}
              settingFloor={giaSanMut.isPending}
              floorFieldErrors={fieldErrorsOf(giaSanMut.error)}
              onDatGiaSan={(nguong) => {
                giaSanMut.reset();
                // nguong là NguongGiaInput { giaSan?, uuDaiToiDa? } — phải trải ra,
                // không nhét cả object vào trường giaSan.
                giaSanMut.mutate({ id: sp.id, ...nguong });
              }}
              onDoiTrangThai={(trangThai) => statusMut.mutate({ id: sp.id, trangThai })}
              onEdit={() => setPanel({ mode: 'edit', id: sp.id })}
            />
          ) : null}
        </QueryState>
      </Drawer>

      {/* Thêm / sửa khuyến mãi */}
      <Drawer
        open={panel.mode === 'km-create' || panel.mode === 'km-edit'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={panel.mode === 'km-edit' ? t('khuyenMai.sua') : t('khuyenMai.them')}
        className="max-w-lg"
      >
        <KhuyenMaiForm
          defaultValue={panel.mode === 'km-edit' ? panel.km : undefined}
          sanPhams={sanPhamsChoKM}
          fieldErrors={fieldErrorsOf(
            panel.mode === 'km-edit' ? kmUpdateMut.error : kmCreateMut.error,
          )}
          submitting={kmCreateMut.isPending || kmUpdateMut.isPending}
          submitLabel={panel.mode === 'km-edit' ? t('action.luu') : t('action.them')}
          onSubmit={submitKhuyenMai}
          onCancel={close}
        />
      </Drawer>
    </div>
  );
}
