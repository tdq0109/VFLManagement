'use client';

import { useMemo, useState } from 'react';
import { Button, Card, Drawer, PageHeader, Pagination, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { KhachHangDetail } from './components/KhachHangDetail';
import { KhachHangForm } from './components/KhachHangForm';
import { KhachHangTable } from './components/KhachHangTable';
import { TrungSdtHop } from './components/TrungSdtHop';
import { YeuCauDoiTenDrawer } from './components/YeuCauDoiTenDrawer';
import { khachHangApi } from './api';
import {
  useGoiCuaKhachHang,
  useHoSoSrs,
  useKhachHangDetail,
  useKhachHangList,
  useYeuCauDoiTen,
} from './hooks/useKhachHang';
import { useCreateKhachHang, useUpdateKhachHang } from './hooks/useKhachHangMutations';
import { MA_TRUNG_SDT, type KhachHangInput, type KhachTimThay } from './types';
import { useHoiVienPermissions } from '@/features/hoi-vien/hooks/useHoiVienPermissions';

/* Màn Khách hàng.

   Khách hàng khác hội viên: đây là danh bạ người, còn hội viên là hồ sơ tập
   luyện. Tạo hội viên từ màn này đi qua đường "chọn khách hàng đã có", là
   đường duy nhất không thể sinh ra hai bản ghi cho cùng một người. */

const PAGE_SIZE = 20;

function fieldErrorsOf(err: unknown): Record<string, string> | undefined {
  return err instanceof ApiError ? err.fieldErrors : undefined;
}

export function KhachHangScreen() {
  const t = useT();
  const { current: locationScope, options: locationOptions } = useLocationScope();
  const permissions = useHoiVienPermissions(locationScope);
  const canRead = permissions.canReadCustomers(locationScope);
  const canWrite = permissions.canWriteCustomers(locationScope);
  /* CLB được tạo khách: lọc theo CUSTOMER_CREATE từng CLB. Đang lọc một CLB cụ thể thì chỉ
     CLB đó; "Tất cả CLB" (admin) thì mọi CLB được phép — đây là chỗ admin chọn CLB tiếp nhận. */
  const clbTaoDuoc = useMemo(
    () =>
      locationOptions.filter(
        (l) =>
          (locationScope === ALL_LOCATIONS || l.id === locationScope) &&
          permissions.canCreateCustomers(l.id),
      ),
    [locationOptions, locationScope, permissions],
  );
  const canCreate = clbTaoDuoc.length > 0;

  const [page, setPage] = useState(1);
  const [search, setSearch] = useState('');
  const [searchInput, setSearchInput] = useState('');
  const [dangTao, setDangTao] = useState(false);
  const [dangSua, setDangSua] = useState(false);
  const [chonId, setChonId] = useState<string | null>(null);
  /* SYS-01: SĐT trùng — chờ người tạo chọn đúng người / người khác. */
  const [trung, setTrung] = useState<{ input: KhachHangInput; ds: KhachTimThay[] } | null>(null);
  const [moYeuCau, setMoYeuCau] = useState(false);

  const params = useMemo(
    () => ({ page, pageSize: PAGE_SIZE, search: search || undefined }),
    [page, search],
  );

  const list = useKhachHangList(params, permissions.queryScope, canRead);
  const detail = useKhachHangDetail(chonId, permissions.queryScope, canRead);
  const goi = useGoiCuaKhachHang(chonId, permissions.queryScope, canRead);
  const hoSoSrs = useHoSoSrs(chonId, permissions.queryScope, canRead);
  const yeuCau = useYeuCauDoiTen(permissions.queryScope, canRead);
  const soYeuCau = yeuCau.data?.length ?? 0;

  const createMut = useCreateKhachHang();
  const updateMut = useUpdateKhachHang();

  function timKiem(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    // Đổi từ khoá thì phải về trang 1, nếu không trang 3 của kết quả cũ sẽ rỗng.
    setPage(1);
    setSearch(searchInput.trim());
  }

  function ghiTao(input: KhachHangInput) {
    createMut.mutate(input, {
      onSuccess: (kh) => {
        setTrung(null);
        setDangTao(false);
        setChonId(kh.id);
      },
      onError: (err) => {
        // Hồ sơ trùng xuất hiện giữa lúc dò và lúc gửi: dò lại rồi hỏi.
        if (err instanceof ApiError && err.status === 409 && err.problem.code === MA_TRUNG_SDT && !input.nguoiKhac) {
          void hoiTrung(input);
        }
      },
    });
  }

  async function hoiTrung(input: KhachHangInput): Promise<boolean> {
    try {
      const ds = await khachHangApi.trungSdt(input.soDienThoai);
      if (ds.length > 0) {
        setTrung({ input, ds });
        return true;
      }
    } catch {
      // Dò lỗi thì để máy chủ kiểm khi tạo.
    }
    return false;
  }

  async function taoMoi(input: KhachHangInput) {
    if (input.soDienThoai && (await hoiTrung(input))) return;
    ghiTao(input);
  }

  function moHoSo(id: string) {
    setTrung(null);
    setDangTao(false);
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
            {canCreate ? <Button onClick={() => setDangTao(true)}>{t('khachHang.them')}</Button> : null}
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

      {/* Thêm mới */}
      <Drawer
        open={dangTao}
        onOpenChange={setDangTao}
        title={t('khachHang.them')}
        description={t('khachHang.themMoTa')}
      >
        <KhachHangForm
          fieldErrors={fieldErrorsOf(createMut.error)}
          submitting={createMut.isPending}
          submitLabelKhoa="action.them"
          locations={clbTaoDuoc}
          onSubmit={(input) => void taoMoi(input)}
          onCancel={() => setDangTao(false)}
        />
      </Drawer>

      <TrungSdtHop
        open={trung !== null}
        ds={trung?.ds ?? []}
        pending={createMut.isPending}
        loiLyDo={fieldErrorsOf(createMut.error)?.lyDoNguoiKhac}
        onMoHoSo={moHoSo}
        onNguoiKhac={(lyDo) => trung && ghiTao({ ...trung.input, nguoiKhac: true, lyDoNguoiKhac: lyDo })}
        onDong={() => setTrung(null)}
      />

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
