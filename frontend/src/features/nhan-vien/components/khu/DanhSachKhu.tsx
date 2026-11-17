'use client';

import { useMemo, useRef, useState } from 'react';
import { Plus } from 'lucide-react';
import { Button, Drawer, Pagination, QueryState, VungNhap } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { hasMinRole } from '@/lib/auth/permissions';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { useDanhMucNhanVien } from '../../hooks/useNhanVienDetail';
import { useNhanVienList } from '../../hooks/useNhanVienList';
import { useCreateNhanVien } from '../../hooks/useNhanVienMutations';
import type { NhanVienInput, NhanVienListParams, NhanVienStatus } from '../../types';
import type { Role } from '@/lib/auth/permissions';
import { HoSoDrawer } from '../danh-sach/HoSoDrawer';
import { ThanhHangLoat } from '../danh-sach/ThanhHangLoat';
import { NhanVienFilters, type NhanVienFilterValue } from '../NhanVienFilters';
import { NhanVienForm } from '../NhanVienForm';
import { NhanVienTable } from '../NhanVienTable';

/* Khu "Danh sách" của màn Nhân sự — danh bạ nhân viên.

   Một hàng công cụ (tìm + Chức vụ / Bộ phận / Trạng thái, bên phải "Thêm nhân
   viên"), một bảng dày có cột chọn, phân trang. Chọn ≥ 1 người thì thanh thao
   tác hàng loạt nổi ở đáy (Chuyển CLB · Ngừng làm việc · Kích hoạt lại). Bấm
   một dòng mở ngăn hồ sơ nhiều tab (HoSoDrawer). CLB lấy từ ô chọn CLB chung.

   Ẩn/hiện theo chức vụ, backend vẫn chặn thật:
   - Thêm nhân viên: Quản lý CLB trở lên.
   - Cột chọn / hàng loạt: Trưởng nhóm trở lên (backend bỏ qua từng người ngang
     hoặc cao cấp hơn và báo lý do). */

/* Bộ lọc mặc định — hằng ngoài component (useTrangThaiUrl). Chuỗi rỗng = không lọc. */
const LOC_NV = { search: '', vaiTro: '', trangThai: '', boPhanId: '' };
const KHOA_LOC = ['vaiTro', 'trangThai', 'boPhanId'] as const;
const coGiaTri = <T extends string>(v: string): T | undefined => (v ? (v as T) : undefined);

export function DanhSachKhu() {
  const t = useT();
  const actor = useSession();
  const { current: locationScope, options: locationOptions } = useLocationScope();

  /* Trang, số dòng, bộ lọc nằm trên URL: F5 / quay lại / gửi đường dẫn không mất; đổi CLB về trang 1. */
  const ds = useTrangThaiUrl({ phamVi: locationScope, loc: LOC_NV });
  const [chuTim, setChuTim] = useOTimUrl(ds.loc.search, (v) => ds.doiLoc({ search: v }));
  const filters: NhanVienFilterValue = useMemo(
    () => ({
      search: chuTim,
      vaiTro: coGiaTri<Role>(ds.loc.vaiTro),
      trangThai: coGiaTri<NhanVienStatus>(ds.loc.trangThai),
      boPhanId: coGiaTri(ds.loc.boPhanId),
    }),
    [chuTim, ds.loc],
  );
  const page = ds.trang;
  const khung = useRef<HTMLDivElement>(null);
  const [chon, setChon] = useState<string[]>([]);
  const [moId, setMoId] = useState<string | null>(null);
  const [dangThem, setDangThem] = useState(false);
  const [formChuaLuu, setFormChuaLuu] = useState(false);

  /* Chữ tìm trên URL đã trễ 300ms và đã cắt khoảng trắng (useOTimUrl). */
  const debouncedSearch = ds.loc.search;
  const locationId = locationScope === ALL_LOCATIONS ? undefined : locationScope;

  const params: NhanVienListParams = useMemo(
    () => ({
      page,
      pageSize: ds.kichThuoc,
      search: debouncedSearch || undefined,
      vaiTro: filters.vaiTro,
      trangThai: filters.trangThai,
      boPhanId: filters.boPhanId,
      locationId,
    }),
    [page, ds.kichThuoc, debouncedSearch, filters.vaiTro, filters.trangThai, filters.boPhanId, locationId],
  );

  const list = useNhanVienList(params);
  const danhMuc = useDanhMucNhanVien();
  const boPhan = danhMuc.data?.boPhan ?? [];
  const createMut = useCreateNhanVien();

  const duocThem = hasMinRole(actor, 'manager');
  const duocHangLoat = hasMinRole(actor, 'leader');

  /** Gõ tìm: giữ chữ tại chỗ, URL ghi sau 300ms. Đổi lọc khác: một lần ghi URL (về trang 1). */
  function doiLoc(next: NhanVienFilterValue) {
    if (next.search !== chuTim) setChuTim(next.search);
    const khac = KHOA_LOC.filter((k) => (next[k] ?? '') !== (filters[k] ?? ''));
    if (khac.length > 0) ds.doiLoc(Object.fromEntries(khac.map((k) => [k, next[k] ?? ''])));
  }

  function dongThem() {
    createMut.reset();
    setDangThem(false);
  }

  function them(input: NhanVienInput) {
    createMut.reset();
    createMut.mutate(input, {
      onSuccess: (nv) => {
        setDangThem(false);
        setMoId(nv.id);
      },
    });
  }

  const result = list.data;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <NhanVienFilters value={filters} onChange={doiLoc} boPhan={danhMuc.data ? boPhan : undefined} />
        <div className="flex items-center gap-3">
          {result ? (
            <span className="text-sm tabular-nums text-muted">{t('nhanSu.chung.nguoi', { so: result.total })}</span>
          ) : null}
          {duocThem ? (
            <Button onClick={() => setDangThem(true)}>
              <Plus className="h-4 w-4" aria-hidden />
              {t('nhanVien.them')}
            </Button>
          ) : null}
        </div>
      </div>

      <div ref={khung} className="rounded-card border border-line bg-surface shadow-card">
        <QueryState
          kieu="bang"
          isLoading={list.isLoading}
          isError={list.isError}
          error={list.error}
          isEmpty={result !== undefined && result.items.length === 0}
          onRetry={() => void list.refetch()}
          emptyText={t('nhanVien.khongKhopBoLoc')}
        >
          {result ? (
            <NhanVienTable
              rows={result.items}
              activeId={moId}
              onRowClick={setMoId}
              chon={duocHangLoat ? { ids: chon, onChange: setChon } : undefined}
            />
          ) : null}
        </QueryState>
      </div>

      {result ? (
        <Pagination
          page={result.page}
          pageCount={result.totalPages}
          onPageChange={ds.doiTrang}
          tongSo={result.total}
          kichThuoc={ds.kichThuoc}
          onKichThuoc={ds.doiKichThuoc}
          cuonToi={khung}
        />
      ) : null}

      {duocHangLoat ? (
        <ThanhHangLoat ids={chon} locations={locationOptions} onBoChon={() => setChon([])} />
      ) : null}

      <HoSoDrawer id={moId} onClose={() => setMoId(null)} locations={locationOptions} boPhan={boPhan} />

      <Drawer
        open={dangThem}
        onOpenChange={(o) => {
          if (!o) dongThem();
        }}
        size="lg"
        title={t('nhanVien.them')}
        description={t('nhanSu.ds.themMoTa')}
        focusODau
        chuaLuu={formChuaLuu && !createMut.isPending}
      >
        <VungNhap>
        {dangThem ? (
          <NhanVienForm
            defaultValue={{ locationId }}
            locations={locationOptions}
            boPhan={boPhan}
            hienCccd={duocThem}
            fieldErrors={createMut.error instanceof ApiError ? createMut.error.fieldErrors : undefined}
            submitting={createMut.isPending}
            submitLabel={t('action.them')}
            onSubmit={them}
            onCancel={dongThem}
            onChuaLuu={setFormChuaLuu}
          />
        ) : null}
        </VungNhap>
      </Drawer>
    </div>
  );
}
