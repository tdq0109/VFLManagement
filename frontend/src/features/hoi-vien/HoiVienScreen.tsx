'use client';

import { useMemo, useState } from 'react';
import { PackagePlus, Plus, Settings2 } from 'lucide-react';
import { useRouter } from 'next/navigation';
import { Button, Drawer, Pagination, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useTrangTheoPhamVi } from '@/lib/hooks/useTrangTheoPhamVi';
import { HoiVienDetail } from './components/HoiVienDetail';
import { GrantMembershipDrawer } from './components/GrantMembershipDrawer';
import { HoiVienFilters, type HoiVienFilterValue } from './components/HoiVienFilters';
import { HoiVienForm } from './components/HoiVienForm';
import { ManualMemberForm } from './components/ManualMemberForm';
import { HoiVienTable } from './components/HoiVienTable';
import { useHoiVienDetail } from './hooks/useHoiVienDetail';
import { useHoiVienList } from './hooks/useHoiVienList';
import { useHoiVienPermissions } from './hooks/useHoiVienPermissions';
import {
  useCreateHoiVien,
  useDoiTrangThaiHoiVien,
  useUpdateHoiVien,
} from './hooks/useHoiVienMutations';
import type { HoiVienCreateInput, HoiVienInput, HoiVienListParams } from './types';

const PAGE_SIZE = 20;

type Panel =
  | { mode: 'closed' }
  | { mode: 'create' }
  | { mode: 'detail'; id: string }
  | { mode: 'edit'; id: string };

function fieldErrorsOf(err: unknown): Record<string, string> | undefined {
  return err instanceof ApiError ? err.fieldErrors : undefined;
}

export function HoiVienScreen({ initialCustomerId: customerIdFromRoute }: { initialCustomerId?: string }) {
  const router = useRouter();
  const { current: locationScope, options: locationOptions } = useLocationScope();

  const [filters, setFilters] = useState<HoiVienFilterValue>({ search: '' });
  /* Số trang tự về 1 khi ĐỔI CLB — xem `useTrangTheoPhamVi`. */
  const { trang: page, doiTrang: setPage, veTrangDau } = useTrangTheoPhamVi(locationScope);
  const [panel, setPanel] = useState<Panel>(customerIdFromRoute ? { mode: 'create' } : { mode: 'closed' });
  const [initialCustomerId, setInitialCustomerId] = useState(customerIdFromRoute);
  const [grantOpen, setGrantOpen] = useState(false);

  const debouncedSearch = useDebouncedValue(filters.search.trim(), 300);

  const params: HoiVienListParams = useMemo(
    () => ({
      page,
      pageSize: PAGE_SIZE,
      search: debouncedSearch || undefined,
      trangThai: filters.trangThai,
      locationId: locationScope === ALL_LOCATIONS ? undefined : locationScope,
    }),
    [page, debouncedSearch, filters.trangThai, locationScope],
  );

  const permissions = useHoiVienPermissions(locationScope);
  const list = useHoiVienList(params, permissions.queryScope);

  const activeId = panel.mode === 'detail' || panel.mode === 'edit' ? panel.id : null;
  const detail = useHoiVienDetail(activeId, permissions.queryScope);

  const t = useT();
  const createMut = useCreateHoiVien();
  const updateMut = useUpdateHoiVien(permissions.queryScope);
  const statusMut = useDoiTrangThaiHoiVien(permissions.queryScope);

  const close = () => {
    setInitialCustomerId(undefined);
    setPanel({ mode: 'closed' });
    if (customerIdFromRoute) router.replace('/hoi-vien');
  };

  function changeFilters(next: HoiVienFilterValue) {
    setFilters(next);
    veTrangDau();
  }

  function submitCreate(input: HoiVienCreateInput) {
    createMut.reset();
    createMut.mutate(input, { onSuccess: (created) => {
      setInitialCustomerId(undefined);
      setPanel({ mode: 'detail', id: created.id });
      if (customerIdFromRoute) router.replace('/hoi-vien');
    } });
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
          {permissions.canManagePackage(locationScope) ? (
            <>
              <Button variant="ghost" onClick={() => router.push('/hoi-vien/quan-ly')}>
                <Settings2 className="h-4 w-4" />
                {t('membership.management.title')}
              </Button>
              <Button variant="ghost" onClick={() => setGrantOpen(true)}>
                <PackagePlus className="h-4 w-4" />
                {t('membership.grant.title')}
              </Button>
            </>
          ) : null}
          <Button disabled={!permissions.canManagePackage(locationScope)} onClick={() => {
            setInitialCustomerId(undefined);
            setPanel({ mode: 'create' });
          }}>
            <Plus className="h-4 w-4" />
            {t('hoiVien.them')}
          </Button>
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
        open={panel.mode === 'create'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={t('hoiVien.them')}
      >
        <ManualMemberForm
          locations={locationOptions}
          queryScope={permissions.queryScope}
          initialCustomerId={initialCustomerId}
          fieldErrors={fieldErrorsOf(createMut.error)}
          submitting={createMut.isPending}
          onSubmit={submitCreate}
          onCancel={close}
        />
      </Drawer>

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
            />
          ) : null}
        </QueryState>
      </Drawer>

      <GrantMembershipDrawer
        open={grantOpen}
        onOpenChange={setGrantOpen}
        queryScope={permissions.queryScope}
      />
    </div>
  );
}
