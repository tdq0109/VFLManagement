import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { taiTucApi } from './api';

export function useGoiSapHetHan(locationId?: string, cuaToi = false, enabled = true) {
  return useQuery({
    queryKey: keys.taiTuc.list({ locationId, cuaToi }),
    queryFn: () => taiTucApi.sapHetHan(locationId, cuaToi),
    enabled,
  });
}

export function useQuetTaiTuc() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: () => taiTucApi.quet(),
      onSuccess: async (kq) => {
        await invalidateAffected(qc, 'taiTucQuet');
        toast.ok(t('taiTuc.daQuet', { lead: kq.leadMoi, viec: kq.viecNhac }));
      },
      onError: baoLoi,
    }),
  );
}
