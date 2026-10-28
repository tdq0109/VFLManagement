import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { useT } from '@/components/shell/NgonNguProvider';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { hoiVienApi } from '../api';
import type { HoiVien, HoiVienCreateInput, HoiVienInput, HoiVienStatusCommand } from '../types';

/* Toàn bộ logic ghi của nhóm Hội viên. Component chỉ gọi hook, không tự gọi API.

   Toast lấy t từ hook chứ không gọi t() ở module scope, nếu không chuỗi bị đóng
   băng theo ngôn ngữ lúc nạp tệp. Lỗi ProblemDetails không nuốt, để component
   đọc từ mutation.error và gắn vào ô nhập. */

export function useCreateHoiVien() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: HoiVienCreateInput) => hoiVienApi.create(input),
      onSuccess: async () => {
        await invalidateAffected(qc, 'hoiVienThayDoi');
        toast.ok(t('hoiVien.daThem'));
      },
      onError: baoLoi,
    }),
  );
}

export function useUpdateHoiVien(scope: object) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: HoiVienInput }) =>
        hoiVienApi.update(vars.id, vars.input),
      onSuccess: async (updated: HoiVien) => {
        qc.setQueryData(keys.hoiVien.detail(updated.id, scope), updated);
        await invalidateAffected(qc, 'hoiVienThayDoi');
        toast.ok(t('hoiVien.daLuu'));
      },
      onError: baoLoi,
    }),
  );
}

export function useDoiTrangThaiHoiVien(scope: object) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; command: HoiVienStatusCommand }) =>
        hoiVienApi.doiTrangThai(vars.id, vars.command),
      onSuccess: async (updated: HoiVien) => {
        qc.setQueryData(keys.hoiVien.detail(updated.id, scope), updated);
        await invalidateAffected(qc, 'hoiVienThayDoi');
        toast.ok(t('chung.daDoiTrangThai'));
      },
      onError: baoLoi,
    }),
  );
}
