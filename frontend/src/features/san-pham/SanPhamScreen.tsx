'use client';

import { useMemo, useState } from 'react';
import { Plus } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Button, Drawer, QueryState, ThanhTab } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { hasMinRole } from '@/lib/auth/permissions';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { keys } from '@/lib/query/keys';
import { sanPhamApi } from './api';
import { ActivationThresholdBar } from './components/ActivationThresholdBar';
import { BangGiaTab } from './components/BangGiaTab';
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
  useDoiKichHoatKhuyenMai,
  useDoiTrangThaiSanPham,
  useUpdateKhuyenMai,
  useUpdateSanPham,
} from './hooks/useSanPhamMutations';
import { xuatDanhMucXlsx } from './xuatExcel';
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
   │   kèm số món đang bán; bấm để lọc
   ├ Công cụ (SanPhamToolbar) — tìm, trạng thái, sắp xếp, Bảng/Thẻ, xuất Excel
   ├ Danh sách (SanPhamDanhSach) — bảng mật độ cao hoặc lưới thẻ
   └ Chi tiết (Drawer) — giá niêm yết, khuyến mãi đang áp, quy cách

   MÀN NÀY KHÔNG TRÌNH BÀY DOANH SỐ. Đã bán bao nhiêu, doanh thu bao nhiêu là
   việc của màn Báo cáo & thống kê; ở đây chúng chỉ làm nặng mỗi lần đổi bộ lọc
   và kéo người đọc sang một câu hỏi khác.

   Hai tab còn lại: Bảng giá (giá sau từng chương trình, xuất Excel) và Khuyến
   mãi. CLB lấy từ thanh trên cùng; đổi CLB thì về trang 1 (useTrangThaiUrl).

   Số đếm trên thanh nhóm KHÔNG tính từ trang đang xem mà lấy ở
   `/san-pham/tong-quan`, nếu không thì bấm lọc xong số lại tự đổi theo chính bộ
   lọc vừa bấm. */

/** Tab, kiểu xem, bộ lọc trên URL (CHUAN_UI §5) — hằng ngoài component. Bộ lọc chọn nhiều lưu dạng "a,b". */
const LOC_SP = { tab: 'danh-muc', xem: 'bang', search: '', loai: '', trangThai: '', loaiHinh: '', nhomPt: '', locationIds: '' };
const KHOA_MANG = ['loai', 'trangThai', 'loaiHinh', 'nhomPt', 'locationIds'] as const;
const tach = (v: string) => (v ? v.split(',') : []);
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

  /* Tab, kiểu xem, sắp xếp, trang, số dòng, bộ lọc nằm trên URL; đổi CLB / lọc về trang 1. */
  const ds = useTrangThaiUrl({ phamVi: locationScope, loc: LOC_SP, sapXep: 'loai' });
  const [chuTim, setChuTim] = useOTimUrl(ds.loc.search, (v) => ds.doiLoc({ search: v }));
  const tab = ds.loc.tab as Tab;
  const setTab = (x: Tab) => ds.doiLoc({ tab: x });
  const sapXep = ds.sapXep as SapXepSanPham;
  const cheDoXem = ds.loc.xem as CheDoXemSanPham;
  const setCheDoXem = (x: CheDoXemSanPham) => ds.doiLoc({ xem: x });
  const page = ds.trang;
  const boLoc: BoLocSanPham = useMemo(
    () => ({
      search: chuTim,
      loai: tach(ds.loc.loai) as BoLocSanPham['loai'],
      trangThai: tach(ds.loc.trangThai) as BoLocSanPham['trangThai'],
      loaiHinh: tach(ds.loc.loaiHinh) as BoLocSanPham['loaiHinh'],
      nhomPt: tach(ds.loc.nhomPt) as BoLocSanPham['nhomPt'],
      locationIds: tach(ds.loc.locationIds),
    }),
    [chuTim, ds.loc],
  );
  const [formChuaLuu, setFormChuaLuu] = useState(false);
  const [panel, setPanel] = useState<Panel>({ mode: 'closed' });
  /* S-15: products ticked for a bulk activation threshold; kept across pages. */
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [dangXuat, setDangXuat] = useState(false);
  /* Lỗi lúc xuất tệp hiện ngay cạnh nút chứ không nuốt vào console: người bấm
     xuất mà không thấy tệp đâu sẽ bấm tiếp năm lần nữa. */
  const [loiXuat, setLoiXuat] = useState(false);

  /* Chữ tìm trên URL đã trễ 300ms và đã cắt khoảng trắng (useOTimUrl). */
  const search = ds.loc.search;

  const params: SanPhamListParams = useMemo(
    () => ({
      page,
      pageSize: ds.kichThuoc,
      search: search || undefined,
      loai: boLoc.loai,
      trangThai: boLoc.trangThai,
      loaiHinh: boLoc.loaiHinh,
      nhomPt: boLoc.nhomPt,
      locationIds: boLoc.locationIds,
      locationId,
      sort: sapXep,
    }),
    [
      page,
      ds.kichThuoc,
      search,
      boLoc.loai,
      boLoc.trangThai,
      boLoc.loaiHinh,
      boLoc.nhomPt,
      boLoc.locationIds,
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

  /* Tab Khuyến mãi cần CẢ danh mục để ô chọn sản phẩm trong form có
     đủ món và cột phạm vi đọc được tên; lấy trang đang xem thì thiếu món ở các
     trang sau. Ngăn thêm/sửa khuyến mãi mở được từ mọi tab nên truy vấn này bật
     khi tab Khuyến mãi mở HOẶC khi ngăn đang mở. */
  const moNganKhuyenMai = panel.mode === 'km-create' || panel.mode === 'km-edit';
  const toanDanhMuc = useSanPhamList(
    { page: 1, pageSize: TOAN_BO_SIZE, locationId },
    tab === 'khuyen-mai' || moNganKhuyenMai,
  );
  const sanPhamsChoKM = useMemo(() => toanDanhMuc.data?.items ?? [], [toanDanhMuc.data]);

  const activeId = panel.mode === 'detail' || panel.mode === 'edit' ? panel.id : null;
  const detail = useSanPhamDetail(activeId);

  const createMut = useCreateSanPham();
  const updateMut = useUpdateSanPham();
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

  /** Gõ tìm: giữ chữ tại chỗ, URL ghi sau 300ms. Đổi lọc khác: một lần ghi URL (về trang 1). */
  function doiBoLoc(next: BoLocSanPham) {
    if (next.search !== chuTim) setChuTim(next.search);
    const khac = KHOA_MANG.filter((k) => next[k].join(',') !== boLoc[k].join(','));
    if (khac.length > 0) ds.doiLoc(Object.fromEntries(khac.map((k) => [k, next[k].join(',')])));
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
    Boolean(boLoc.search) ||
    boLoc.loai.length > 0 ||
    boLoc.trangThai.length > 0 ||
    boLoc.loaiHinh.length > 0 ||
    boLoc.nhomPt.length > 0 ||
    boLoc.locationIds.length > 0;

  return (
    <div className="space-y-3">
      <ThanhTab
        aria-label={t('nav.sanPham')}
        value={tab}
        onChange={setTab}
        items={tabs.map((muc) => ({ id: muc.id, label: muc.label }))}
      />

      {tab === 'danh-muc' ? (
        <>
          <SanPhamSubNav
            tongQuan={tongQuan.data}
            loai={boLoc.loai}
            onChonLoai={(loai) => doiBoLoc({ ...boLoc, loai })}
          />

          <SanPhamToolbar
            value={boLoc}
            onChange={doiBoLoc}
            locations={locationOptions}
            sapXep={sapXep}
            onSapXep={(s) => ds.doiSapXep(s)}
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
            onPage={ds.doiTrang}
            kichThuoc={ds.kichThuoc}
            onKichThuoc={ds.doiKichThuoc}
            isLoading={list.isLoading}
            isError={list.isError}
            error={list.error}
            onRetry={() => void list.refetch()}
            dangLoc={dangLoc}
            hienClb={!locationId}
            activeId={activeId}
            onOpen={(id) => setPanel({ mode: 'detail', id })}
            chon={duocSua && cheDoXem === 'bang' ? { ids: selectedIds, onChange: setSelectedIds } : undefined}
          />
          {duocSua ? <ActivationThresholdBar ids={selectedIds} onClearSelection={() => setSelectedIds([])} /> : null}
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
        size="xl"
        chuaLuu={formChuaLuu && !createMut.isPending}
      >
        <SanPhamForm
          locations={locationOptions}
          fieldErrors={fieldErrorsOf(createMut.error)}
          submitting={createMut.isPending}
          submitLabel={t('action.them')}
          onSubmit={submitCreate}
          onCancel={close}
          onChuaLuu={setFormChuaLuu}
        />
      </Drawer>

      {/* Chi tiết / sửa sản phẩm */}
      <Drawer
        open={panel.mode === 'detail' || panel.mode === 'edit'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={panel.mode === 'edit' ? t('sanPham.sua') : t('sanPham.chiTiet')}
        size={panel.mode === 'edit' ? 'xl' : 'lg'}
        chuaLuu={panel.mode === 'edit' && formChuaLuu && !updateMut.isPending}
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
              choLenLich
              locations={locationOptions}
              fieldErrors={fieldErrorsOf(updateMut.error)}
              submitting={updateMut.isPending}
              onSubmit={submitEdit}
              onCancel={() => setPanel({ mode: 'detail', id: sp.id })}
              onChuaLuu={setFormChuaLuu}
            />
          ) : null}

          {sp && panel.mode === 'detail' ? (
            <SanPhamDetail
              sanPham={sp}
              actor={actor}
              khuyenMai={dsKhuyenMai}
              changingStatus={statusMut.isPending}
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
        size="lg"
        chuaLuu={formChuaLuu && !kmCreateMut.isPending && !kmUpdateMut.isPending}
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
          onChuaLuu={setFormChuaLuu}
        />
      </Drawer>
    </div>
  );
}
