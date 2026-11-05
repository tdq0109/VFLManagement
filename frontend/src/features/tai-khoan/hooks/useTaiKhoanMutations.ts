import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { taiKhoanApi } from '../api';
import type { DoiVaiTroTaiKhoanInput, TaiKhoan, TaoTaiKhoanInput } from '../types';

/* Toàn bộ logic ghi của nhóm Tài khoản. Lỗi ProblemDetails không nuốt: màn đọc
   `mutation.error` để gắn vào ô nhập (tên đăng nhập trùng, vai trò lạ…).

   Toast lấy chữ qua useT() BÊN TRONG hook — gọi t() ở module scope là đóng băng
   chuỗi theo ngôn ngữ lúc nạp tệp. */

export function useTaoTaiKhoan() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: TaoTaiKhoanInput) => taiKhoanApi.tao(input),
      onSuccess: async () => {
        await invalidateAffected(qc, 'taiKhoanThayDoi');
        toast.ok(t('taiKhoan.daCap'));
      },
      onError: baoLoi,
    }),
  );
}

export function useDoiVaiTroTaiKhoan() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: DoiVaiTroTaiKhoanInput }) =>
        taiKhoanApi.doiVaiTro(vars.id, vars.input),
      onSuccess: async (updated: TaiKhoan) => {
        qc.setQueryData(keys.taiKhoan.detail(updated.id), updated);
        await invalidateAffected(qc, 'taiKhoanThayDoi');
        toast.ok(t('taiKhoan.daDoiVaiTro'));
      },
      onError: baoLoi,
    }),
  );
}

export function useDoiTrangThaiTaiKhoan() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; dangHoatDong: boolean }) =>
        taiKhoanApi.doiTrangThai(vars.id, vars.dangHoatDong),
      onSuccess: async (updated: TaiKhoan) => {
        qc.setQueryData(keys.taiKhoan.detail(updated.id), updated);
        await invalidateAffected(qc, 'taiKhoanThayDoi');
        toast.ok(updated.dangHoatDong ? t('taiKhoan.daMoKhoa') : t('taiKhoan.daKhoa'));
      },
      onError: baoLoi,
    }),
  );
}

export function useDatLaiMatKhau() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; matKhauMoi: string }) =>
        taiKhoanApi.datLaiMatKhau(vars.id, vars.matKhauMoi),
      /* Đặt lại mật khẩu không đổi gì trong danh sách, nhưng vẫn làm mới chi tiết:
         người vận hành cần thấy màn phản hồi rằng lệnh đã tới nơi. */
      onSuccess: async (_data, vars) => {
        await qc.invalidateQueries({ queryKey: keys.taiKhoan.detail(vars.id) });
        toast.ok(t('taiKhoan.daDatLaiMatKhau'));
      },
      onError: baoLoi,
    }),
  );
}

/** V55 — lưu quyền riêng. Có hiệu lực khi người được cấp đăng nhập lại / làm mới phiên. */
export function useDoiQuyenRieng() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; quyen: string[] }) => taiKhoanApi.doiQuyenRieng(vars.id, vars.quyen),
      onSuccess: (data, vars) => {
        qc.setQueryData(keys.taiKhoan.quyenRieng(vars.id), data);
        toast.ok(t('taiKhoan.quyenRieng.daLuu'));
      },
      onError: baoLoi,
    }),
  );
}
