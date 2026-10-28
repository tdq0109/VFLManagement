import { useMutation, useQuery } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { keys } from '@/lib/query/keys';
import { taiKhoanCuaToiApi } from './api';
import type { DoiMatKhauInput } from './types';

export function useTaiKhoanCuaToi() {
  return useQuery({
    queryKey: keys.taiKhoanCuaToi.all,
    queryFn: () => taiKhoanCuaToiApi.xem(),
  });
}

export function useDoiMatKhauCuaToi() {
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: DoiMatKhauInput) => taiKhoanCuaToiApi.doiMatKhau(input),
      onSuccess: () => {
        toast.ok(t('taiKhoanCuaToi.daDoiMatKhau'));
      },
      onError: baoLoi,
    }),
  );
}
