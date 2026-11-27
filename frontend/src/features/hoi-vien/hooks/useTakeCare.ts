import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { keys } from '@/lib/query/keys';
import { hoiVienApi } from '../api';
import type { GhiTakeCareInput } from '../types';

/** Lịch sử take care của một hội viên, mới nhất trước. */
export function useLichSuTakeCare(memberId: string, page: number, pageSize: number, scope: object) {
  return useQuery({
    queryKey: keys.hoiVien.takeCare(memberId, { page, pageSize }, scope),
    queryFn: () => hoiVienApi.takeCare(memberId, page, pageSize),
  });
}

/** Ghi một lần take care. Xong làm mới lịch sử, chi tiết và danh sách (cột take care gần nhất). */
export function useGhiTakeCare(memberId: string) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: GhiTakeCareInput) => hoiVienApi.ghiTakeCare(memberId, input),
      onSuccess: async () => {
        await qc.invalidateQueries({ queryKey: keys.hoiVien.all });
        toast.ok(t('hoiVien.takeCare.daGhi'));
      },
      onError: baoLoi,
    }),
  );
}
