import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { useMotLuot } from '@/lib/query/motLuot';
import { keys } from '@/lib/query/keys';
import { xepCaApi, type BangCaParams, type CheDoXepCa, type SuaCaInput, type TaoCaInput, type TaoChanInput } from '../xepCa';

/* Truy vấn + lệnh ghi khu Xếp ca. Ghi xong làm mới bảng ca và cụm Lịch PT (Lịch HLV đọc ca làm,
   giờ CLB). Lỗi không toast — hộp thoại / thanh thao tác tự hiện bằng loiXepCa(). */

export function useBangCa(params: BangCaParams, enabled = true) {
  return useQuery({
    queryKey: keys.xepCa.bang(params),
    queryFn: () => xepCaApi.bang(params),
    placeholderData: keepPreviousData,
    enabled,
  });
}

export function loiXepCa(err: unknown, t: (k: string) => string): string | null {
  if (!err) return null;
  if (err instanceof ApiError) {
    const o = Object.values(err.fieldErrors);
    return o.length > 0 ? o.join(' ') : err.message;
  }
  return t('loi.khongLuuDuoc');
}

function useLenhCa<V, R>(goi: (v: V) => Promise<R>, khoa?: string | ((kq: R) => string | null)) {
  const qc = useQueryClient();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async (kq: R) => {
        await Promise.all([
          qc.invalidateQueries({ queryKey: keys.xepCa.all }),
          qc.invalidateQueries({ queryKey: keys.lichPt.all }),
          qc.invalidateQueries({ queryKey: keys.clb.all }),
        ]);
        const k = typeof khoa === 'function' ? khoa(kq) : khoa;
        if (k) toast.ok(k.startsWith('xepCa.') ? t(k) : k);
      },
    }),
  );
}

export const useTaoCa = (cheDo: CheDoXepCa) => useLenhCa((input: TaoCaInput) => xepCaApi.taoCa(cheDo, input));
export const useChepTuan = () => useLenhCa(xepCaApi.chepTuan);
export const useSuaCa = (cheDo: CheDoXepCa) =>
  useLenhCa((v: { id: string; input: SuaCaInput }) => xepCaApi.suaCa(cheDo, v.id, v.input), 'xepCa.tb.daSua');
export const useHuyCa = (cheDo: CheDoXepCa) => useLenhCa((id: string) => xepCaApi.huyCa(cheDo, id), 'xepCa.tb.daHuy');
export const useTaoChan = (cheDo: CheDoXepCa) => useLenhCa((input: TaoChanInput) => xepCaApi.taoChan(cheDo, input));
export const useHuyChan = (cheDo: CheDoXepCa) => useLenhCa((id: string) => xepCaApi.huyChan(cheDo, id), 'xepCa.tb.daHuyChan');
export const useLuuMau = () =>
  useLenhCa(
    (v: { id?: string; input: Parameters<typeof xepCaApi.taoMau>[0] }) =>
      v.id ? xepCaApi.suaMau(v.id, v.input) : xepCaApi.taoMau(v.input),
    'xepCa.tb.daLuuMau',
  );
export const useLuuGioMoCua = () => useLenhCa(xepCaApi.luuGioMoCua, 'xepCa.tb.daLuuGio');
