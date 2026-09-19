import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected } from '@/lib/query/keys';
import { khachHangApi } from '../api';
import type { KhachHangInput } from '../types';

/* Toàn bộ logic ghi của nhóm Khách hàng. Component chỉ gọi hook.

   Lỗi ProblemDetails không nuốt: component đọc mutation.error để gắn thông báo
   vào đúng ô nhập. */

export function useCreateKhachHang() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: KhachHangInput) => khachHangApi.create(input),
      onSuccess: async () => {
        await invalidateAffected(qc, 'khachHangThayDoi');
        toast.ok(t('khachHang.daThem'));
      },
      onError: baoLoi,
    }),
  );
}

export function useUpdateKhachHang() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: KhachHangInput }) =>
        khachHangApi.update(vars.id, vars.input),
      onSuccess: async () => {
        // Cũng làm mới hội viên: hồ sơ hội viên hiển thị tên và SĐT của khách.
        await invalidateAffected(qc, 'khachHangThayDoi');
        toast.ok(t('khachHang.daLuu'));
      },
      onError: baoLoi,
    }),
  );
}
