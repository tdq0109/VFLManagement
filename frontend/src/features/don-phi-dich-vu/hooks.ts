import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { donPhiApi } from './api';
import type { PhuongThucThu, TaoDonPhiInput } from './types';

export function useDonPhiList(params: { khachHangId?: string; locationId?: string; page?: number; pageSize?: number }) {
  return useQuery({
    queryKey: keys.donPhi.list(params),
    queryFn: () => donPhiApi.list(params),
  });
}

export function useTaoDonPhi() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: TaoDonPhiInput) => donPhiApi.tao(input),
      onSuccess: async (don) => {
        await invalidateAffected(qc, 'donPhiThayDoi');
        toast.ok(t('donPhi.daTao', { ma: don.maDon }));
      },
      onError: baoLoi,
    }),
  );
}

export function useThuTienDonPhi() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; phuongThuc: PhuongThucThu; maThamChieu?: string; khoa: string }) =>
        donPhiApi.thuTien(vars.id, { phuongThuc: vars.phuongThuc, maThamChieu: vars.maThamChieu }, vars.khoa),
      onSuccess: async (kq) => {
        await invalidateAffected(qc, 'donPhiThayDoi');
        toast.ok(t('donPhi.daThu', { soTien: money(kq.soTien), phieu: kq.soPhieu }));
      },
      onError: baoLoi,
    }),
  );
}

export function useHuyDonPhi() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; lyDo: string }) => donPhiApi.huy(vars.id, vars.lyDo),
      onSuccess: async () => {
        await invalidateAffected(qc, 'donPhiThayDoi');
        toast.ok(t('donPhi.daHuy'));
      },
      onError: baoLoi,
    }),
  );
}
