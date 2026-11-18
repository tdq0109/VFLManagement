import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { tenantApi } from '../api';
import type { SuaTenantInput, TaoTenantInput, TrangThaiTenant, BoLocTenant } from '../types';

/* Đọc + ghi của màn Quản trị doanh nghiệp. Ghi xong invalidate cả nhánh
   'quan-tri-tenant' (danh sách + chi tiết) rồi toast. */

export function useDanhSachTenant(loc: BoLocTenant, batDau = true) {
  return useQuery({ queryKey: keys.quanTriTenant.list(loc), queryFn: () => tenantApi.danhSach(loc), enabled: batDau });
}

export function useChiTietTenant(id: string | null) {
  return useQuery({
    queryKey: keys.quanTriTenant.detail(id ?? ''),
    queryFn: () => tenantApi.chiTiet(id as string),
    enabled: id !== null,
  });
}

function useLenh<V, R>(goi: (vars: V) => Promise<R>, khoaThanhCong: (kq: R, vars: V) => string | null) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async (kq: R, vars: V) => {
        await invalidateAffected(qc, 'tenantThayDoi');
        const khoa = khoaThanhCong(kq, vars);
        if (khoa) toast.ok(t(khoa));
      },
      onError: baoLoi,
    }),
  );
}

export function useTaoTenant() {
  return useLenh((input: TaoTenantInput) => tenantApi.tao(input), () => 'tenant.thongBao.daTao');
}

export function useSuaTenant() {
  return useLenh(
    ({ id, input }: { id: string; input: SuaTenantInput }) => tenantApi.sua(id, input),
    () => 'tenant.thongBao.daLuu',
  );
}

export function useDoiTrangThaiTenant() {
  return useLenh(
    ({ id, trangThai }: { id: string; trangThai: TrangThaiTenant }) => tenantApi.doiTrangThai(id, trangThai),
    (_, v) => (v.trangThai === 'suspended' ? 'tenant.thongBao.daTamNgung' : 'tenant.thongBao.daKichHoat'),
  );
}

export function useDatLaiMatKhau() {
  return useLenh(
    ({ id, taiKhoanId, matKhau }: { id: string; taiKhoanId: string; matKhau: string }) =>
      tenantApi.datLaiMatKhau(id, taiKhoanId, matKhau),
    () => 'tenant.thongBao.daDatLaiMatKhau',
  );
}

export function useXoaDuLieuTenant() {
  return useLenh(
    ({ id, ma }: { id: string; ma: string }) => tenantApi.xoaDuLieu(id, ma),
    () => 'tenant.thongBao.daXoaDuLieu',
  );
}

export function useXoaTenant() {
  return useLenh(({ id, ma }: { id: string; ma: string }) => tenantApi.xoa(id, ma), () => 'tenant.thongBao.daXoa');
}
