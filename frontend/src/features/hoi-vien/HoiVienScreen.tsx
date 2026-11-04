'use client';

import { useMemo, useState } from 'react';
import { Settings2 } from 'lucide-react';
import { useRouter, useSearchParams } from 'next/navigation';
import { Button, Drawer, Pagination, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useTrangTheoPhamVi } from '@/lib/hooks/useTrangTheoPhamVi';
import { HoiVienDetail } from './components/HoiVienDetail';
import { HOI_VIEN_FILTER_TRONG, HoiVienFilters, type HoiVienFilterValue } from './components/HoiVienFilters';
import { HoiVienForm } from './components/HoiVienForm';
import { HoiVienTable } from './components/HoiVienTable';
import { useHoiVienDetail } from './hooks/useHoiVienDetail';
import { useHoiVienList } from './hooks/useHoiVienList';
import { useHoiVienPermissions } from './hooks/useHoiVienPermissions';
import {
  useDoiTrangThaiHoiVien,
  useUpdateHoiVien,
} from './hooks/useHoiVienMutations';
import type { HoiVienInput, HoiVienListParams } from './types';

const PAGE_SIZE = 20;

type Panel =
  | { mode: 'closed' }
  | { mode: 'detail'; id: string; tab?: 'profile' | 'packages' }
  | { mode: 'edit'; id: string };

function fieldErrorsOf(err: unknown): Record<string, string> | undefined {
  return err instanceof ApiError ? err.fieldErrors : undefined;
}

export function HoiVienScreen() {
  const router = useRouter();
  const { current: locationScope, options: locationOptions } = useLocationScope();

  const [filters, setFilters] = useState<HoiVienFilterValue>(HOI_VIEN_FILTER_TRONG);
  /* Số trang tự về 1 khi ĐỔI CLB — xem `useTrangTheoPhamVi`. */
  const { trang: page, doiTrang: setPage, veTrangDau } = useTrangTheoPhamVi(locationScope);
  /* Deep-link từ chi tiết hợp đồng: `/hoi-vien?hoiVien=<id>&goi=<id>`.

     Trước đây liên kết chỉ mang `?goi=` và màn bỏ qua hoàn toàn — người bấm vào mã gói chỉ thấy
     danh sách, phải tự tìm lại hội viên rồi bấm sang tab Gói (F-03, kiểm thử UI 25/09). Mở
     đúng hồ sơ ở đúng tab là cả việc mà liên kết ấy hứa.

     Đọc ở HÀM KHỞI TẠO state, không trong một effect: đây là trạng thái ban đầu, và một effect
     gọi setState sẽ mở lại drawer mỗi lần effect chạy — kể cả sau khi người dùng vừa đóng nó. */
  const searchParams = useSearchParams();
  const [panel, setPanel] = useState<Panel>(() => {
    const id = searchParams.get('hoiVien');
    return id ? { mode: 'detail', id, tab: 'packages' } : { mode: 'closed' };
  });

  const debouncedSearch = useDebouncedValue(filters.search.trim(), 300);

  const params: HoiVienListParams = useMemo(
    () => ({
      page,
      pageSize: PAGE_SIZE,
      search: debouncedSearch || undefined,
      trangThai: filters.trangThai,
      locationId: locationScope === ALL_LOCATIONS ? undefined : locationScope,
      goi: filters.goi,
      loaiGoi: filters.loaiGoi,
      thamGiaTu: filters.thamGiaTu,
      thamGiaDen: filters.thamGiaDen,
    }),
    [page, debouncedSearch, filters.trangThai, filters.goi, filters.loaiGoi, filters.thamGiaTu, filters.thamGiaDen, locationScope],
  );

  const permissions = useHoiVienPermissions(locationScope);
  const list = useHoiVienList(params, permissions.queryScope);

  const activeId = panel.mode === 'detail' || panel.mode === 'edit' ? panel.id : null;
  const detail = useHoiVienDetail(activeId, permissions.queryScope);

  const t = useT();
  const updateMut = useUpdateHoiVien(permissions.queryScope);
  const statusMut = useDoiTrangThaiHoiVien(permissions.queryScope);

  const close = () => setPanel({ mode: 'closed' });

  function changeFilters(next: HoiVienFilterValue) {
    setFilters(next);
    veTrangDau();
  }

  function submitEdit(input: HoiVienInput) {
    if (panel.mode !== 'edit') return;
    const { id } = panel;
    updateMut.reset();
    updateMut.mutate({ id, input }, { onSuccess: () => setPanel({ mode: 'detail', id }) });
  }

  const result = list.data;
  const hv = detail.data;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <HoiVienFilters value={filters} onChange={changeFilters} />
        <div className="flex flex-wrap gap-2">
          {/* KHÔNG còn nút "Thêm hội viên" và "Cấp gói từ đơn".

              Quyết định nghiệp vụ 24/09 (docs/contracts/contract-flow-and-permissions.md §3.4):
              hội viên và gói hội viên CHỈ sinh từ luồng hợp đồng.

              Hai nút cũ là ngõ cụt có thật: "Thêm hội viên" mở form rồi bị P01 từ chối lúc
              lưu, còn "Cấp gói từ đơn" với đơn đã cấp thì không tạo trùng nhưng vẫn báo "Đã
              cấp gói từ đơn" — người dùng tin là vừa cấp thêm một gói. */}
          {permissions.canManagePackage(locationScope) ? (
            <Button variant="ghost" onClick={() => router.push('/hoi-vien/quan-ly')}>
              <Settings2 className="h-4 w-4" />
              {t('membership.management.title')}
            </Button>
          ) : null}
        </div>
      </div>

      <QueryState
        isLoading={list.isLoading}
        isError={list.isError}
        error={list.error}
        isEmpty={result !== undefined && result.items.length === 0}
        onRetry={() => list.refetch()}
        emptyText={t('hoiVien.khongKhopBoLoc')}
      >
        {result ? (
          <div className="space-y-3">
            <HoiVienTable
              rows={result.items}
              onRowClick={(id) => setPanel({ mode: 'detail', id })}
            />
            <Pagination
              page={result.page}
              pageCount={result.totalPages}
              onPageChange={setPage}
            />
          </div>
        ) : null}
      </QueryState>


      <Drawer
        open={panel.mode === 'detail' || panel.mode === 'edit'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={panel.mode === 'edit' ? t('hoiVien.sua') : t('hoiVien.chiTiet')}
      >
        <QueryState
          isLoading={detail.isLoading}
          isError={detail.isError}
          error={detail.error}
          onRetry={() => detail.refetch()}
        >
          {hv && panel.mode === 'edit' ? (
            <HoiVienForm
              defaultValue={hv}
              locations={locationOptions}
              fieldErrors={fieldErrorsOf(updateMut.error)}
              submitting={updateMut.isPending}
              onSubmit={submitEdit}
              onCancel={() => setPanel({ mode: 'detail', id: hv.id })}
            />
          ) : null}

          {hv && panel.mode === 'detail' ? (
            <HoiVienDetail
              hoiVien={hv}
              canEdit={permissions.canUpdate(hv.locationId) && !hv.contactMasked}
              canChangeStatus={permissions.canChangeStatus(hv.locationId)}
              changingStatus={statusMut.isPending}
              queryScope={permissions.queryScope}
              permissions={permissions}
              onDoiTrangThai={(status, reason) =>
                statusMut.mutate({
                  id: hv.id,
                  command: {
                    status,
                    reason,
                    expectedUpdatedAt: hv.updatedAt,
                  },
                })
              }
              onEdit={() => setPanel({ mode: 'edit', id: hv.id })}
              tabMacDinh={panel.tab}
            />
          ) : null}
        </QueryState>
      </Drawer>

    </div>
  );
}
