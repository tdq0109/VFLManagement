'use client';

import { useMemo, useState } from 'react';
import Link from 'next/link';
import { ArrowRight } from 'lucide-react';
import { Button, Card, Drawer, PageHeader, Pagination, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useTrangTheoPhamVi } from '@/lib/hooks/useTrangTheoPhamVi';
import { ApiError } from '@/lib/api';
import { KhachHangDetail } from './components/KhachHangDetail';
import { KhachHangFilters, type KhachHangFilterValue } from './components/KhachHangFilters';
import { KhachHangForm } from './components/KhachHangForm';
import { KhachHangTable } from './components/KhachHangTable';
import { YeuCauDoiTenDrawer } from './components/YeuCauDoiTenDrawer';
import {
  useGoiCuaKhachHang,
  useHoSoSrs,
  useKhachHangDetail,
  useKhachHangList,
  useYeuCauDoiTen,
} from './hooks/useKhachHang';
import { useUpdateKhachHang } from './hooks/useKhachHangMutations';
import type { KhachHangInput } from './types';
import { useHoiVienPermissions } from '@/features/hoi-vien/hooks/useHoiVienPermissions';

/* Màn Khách hàng.

   Khách hàng khác hội viên: đây là danh bạ người, còn hội viên là hồ sơ tập
   luyện. Tạo hội viên từ màn này đi qua đường "chọn khách hàng đã có", là
   đường duy nhất không thể sinh ra hai bản ghi cho cùng một người.

   30/10: màn này là danh bạ + hồ sơ (sửa, giám hộ, đồng ý dữ liệu, đổi tên, ngừng dùng hồ sơ trùng);
   KHÔNG tạo khách mới nữa. Khách mới vào qua Lead để luôn có lead + sale nhận doanh số. */

const PAGE_SIZE = 20;

function fieldErrorsOf(err: unknown): Record<string, string> | undefined {
  return err instanceof ApiError ? err.fieldErrors : undefined;
}

export function KhachHangScreen() {
  const t = useT();
  const { current: locationScope } = useLocationScope();
  const permissions = useHoiVienPermissions(locationScope);
  const canRead = permissions.canReadCustomers(locationScope);
  const canWrite = permissions.canWriteCustomers(locationScope);
  /* Số trang tự về 1 khi đổi CLB trên thanh trên. */
  const { trang: page, doiTrang: setPage, veTrangDau } = useTrangTheoPhamVi(locationScope);
  const [boLoc, setBoLoc] = useState<KhachHangFilterValue>({});
  const [search, setSearch] = useState('');
  const [searchInput, setSearchInput] = useState('');
  const [dangSua, setDangSua] = useState(false);
  const [chonId, setChonId] = useState<string | null>(null);
  const [moYeuCau, setMoYeuCau] = useState(false);

  const params = useMemo(
    () => ({
      page,
      pageSize: PAGE_SIZE,
      search: search || undefined,
      clbId: locationScope === ALL_LOCATIONS ? undefined : locationScope,
      ...boLoc,
    }),
    [page, search, locationScope, boLoc],
  );

  function doiBoLoc(next: KhachHangFilterValue) {
    setBoLoc(next);
    veTrangDau();
  }

  const list = useKhachHangList(params, permissions.queryScope, canRead);
  const detail = useKhachHangDetail(chonId, permissions.queryScope, canRead);
  const goi = useGoiCuaKhachHang(chonId, permissions.queryScope, canRead);
  const hoSoSrs = useHoSoSrs(chonId, permissions.queryScope, canRead);
  const yeuCau = useYeuCauDoiTen(permissions.queryScope, canRead);
  const soYeuCau = yeuCau.data?.length ?? 0;

  const updateMut = useUpdateKhachHang();

  function timKiem(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    // Đổi từ khoá thì phải về trang 1, nếu không trang 3 của kết quả cũ sẽ rỗng.
    veTrangDau();
    setSearch(searchInput.trim());
  }

  function moHoSo(id: string) {
    setDangSua(false);
    setChonId(id);
  }

  function luuSua(input: KhachHangInput) {
    if (!chonId) return;
    updateMut.mutate({ id: chonId, input }, { onSuccess: () => setDangSua(false) });
  }

  if (!canRead && !permissions.query.isLoading) {
    return <Card className="text-sm text-bad">{t('customer.noPermission')}</Card>;
  }

  return (
    <div className="space-y-4">
      <PageHeader
        title={t('khachHang.tieuDe')}
        description={t('khachHang.moTa')}
        actions={
          <div className="flex gap-2">
            {soYeuCau > 0 ? (
              <Button variant="ghost" onClick={() => setMoYeuCau(true)}>
                {t('khachHang.srs.yeuCauDoiTenNut', { so: soYeuCau })}
              </Button>
            ) : null}
            {/* 30/10: không tạo khách ở đây nữa — khách tạo ở màn Khách hàng không có lead, nên hợp đồng
                của họ không tính doanh số cho sale nào. Khách mới vào qua màn Lead. */}
            <Link href="/lead" className="inline-flex items-center gap-1 self-center text-sm font-medium text-brand-ink hover:underline">
              {t('khachHang.themQuaLead')}
              <ArrowRight className="h-3.5 w-3.5" aria-hidden />
            </Link>
          </div>
        }
      />

      <form onSubmit={timKiem} className="flex gap-2">
        <input
          className="field max-w-sm"
          placeholder={t('khachHang.timTheo')}
          value={searchInput}
          onChange={(e) => setSearchInput(e.target.value)}
        />
        <Button type="submit" variant="ghost">
          {t('action.tim')}
        </Button>
      </form>

      <KhachHangFilters value={boLoc} onChange={doiBoLoc} />

      <QueryState
        isLoading={list.isLoading}
        isError={list.isError}
        error={list.error}
        isEmpty={list.data?.items.length === 0}
        onRetry={() => void list.refetch()}
        emptyText={t('khachHang.khongCo')}
      >
        <KhachHangTable rows={list.data?.items ?? []} onRowClick={setChonId} />
        <Pagination
          page={page}
          pageCount={list.data?.totalPages ?? 1}
          onPageChange={setPage}
          className="pt-3"
        />
      </QueryState>

      <YeuCauDoiTenDrawer
        open={moYeuCau}
        onOpenChange={setMoYeuCau}
        ds={yeuCau.data ?? []}
        onMoHoSo={(id) => {
          setMoYeuCau(false);
          moHoSo(id);
        }}
      />

      {/* Chi tiết + sửa */}
      <Drawer
        open={chonId !== null}
        onOpenChange={(open) => {
          if (!open) {
            setChonId(null);
            setDangSua(false);
          }
        }}
        title={detail.data?.hoTen ?? t('khachHang.chiTiet')}
        description={detail.data?.maKhachHang}
      >
        <QueryState
          isLoading={detail.isLoading}
          isError={detail.isError}
          error={detail.error}
          onRetry={() => void detail.refetch()}
        >
          {detail.data && !dangSua && (
            <KhachHangDetail
              khachHang={detail.data}
              goi={goi.data}
              goiLoading={goi.isLoading}
              goiError={goi.isError}
              onEdit={() => setDangSua(true)}
              canEdit={canWrite}
              scope={permissions.queryScope}
              onMoHoSo={moHoSo}
              /* Sang màn hội viên kèm sẵn khách hàng, không sinh khách hàng mới. */
            />
          )}
          {detail.data && dangSua && (
            <KhachHangForm
              defaultValue={{
                hoTen: detail.data.hoTen,
                soDienThoai: detail.data.soDienThoai ?? '',
                email: detail.data.email ?? '',
                gioiTinh: detail.data.gioiTinh ?? '',
                ngaySinh: detail.data.ngaySinh ?? '',
                diaChi: detail.data.diaChi ?? '',
                ghiChu: detail.data.ghiChu ?? '',
              }}
              fieldErrors={fieldErrorsOf(updateMut.error)}
              submitting={updateMut.isPending}
              khoaTen={hoSoSrs.data?.khoaTen}
              onSubmit={luuSua}
              onCancel={() => setDangSua(false)}
            />
          )}
        </QueryState>
      </Drawer>
    </div>
  );
}
