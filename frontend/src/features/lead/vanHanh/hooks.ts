import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { keys } from '@/lib/query/keys';
import { vanHanhApi } from './api';
import type { DatNguongSlaInput, LichParams, TapThuParams } from './types';

/* Truy vấn của các màn vận hành. Khoá nằm dưới tiền tố 'lead' nên mọi lệnh ghi trên lead
   (đến CLB, kết quả hẹn, kết quả tập thử…) tự làm mới lịch, quầy lễ tân, tập thử và SLA. */

const TU_LAM_MOI_MS = 60_000;

export function useLich(params: LichParams) {
  return useQuery({
    queryKey: keys.lead.lich(params),
    queryFn: () => vanHanhApi.lich(params),
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

/** Quầy lễ tân làm mới dày hơn: khách đến liên tục. */
export function useLeTan(params: { locationId?: string; ngay?: string }) {
  return useQuery({
    queryKey: keys.lead.leTan(params),
    queryFn: () => vanHanhApi.leTan(params),
    placeholderData: keepPreviousData,
    refetchInterval: 30_000,
  });
}

export function useDanhSachTapThu(params: TapThuParams) {
  return useQuery({
    queryKey: keys.lead.tapThu(params),
    queryFn: () => vanHanhApi.tapThu(params),
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

export function useBangSla(params: { locationId?: string }) {
  return useQuery({
    queryKey: keys.lead.sla(params),
    queryFn: () => vanHanhApi.sla(params),
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

export function useDatNguongSla() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (input: DatNguongSlaInput) => vanHanhApi.datNguongSla(input),
    onSuccess: async (bang, input) => {
      qc.setQueryData(keys.lead.sla({ locationId: input.locationId }), bang);
      await qc.invalidateQueries({ queryKey: ['lead', 'sla'] });
      toast.ok(t('vanHanh.sla.daLuuNguong'));
    },
    onError: baoLoi,
  });
}
