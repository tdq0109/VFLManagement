import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { hieuSuatApi, nguonApi } from '../api';
import type { DanhMucNguon, DatChiTieuInput, SuaChiTietInput, SuaNguonInput, TaoNguonInput } from '../types';

/* Lệnh ghi của phần báo cáo màn Khách tiềm năng: chỉ tiêu doanh số tháng và
   danh mục nguồn. Chỉ Quản lý trở lên — backend chặn thật. */

export function useDatChiTieu() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: DatChiTieuInput) => hieuSuatApi.datChiTieu(input),
      onSuccess: async (_: void, input: DatChiTieuInput) => {
        await invalidateAffected(qc, 'chiTieuThayDoi');
        toast.ok(t(input.chiTieu ? 'lead.chiTieu.daLuu' : 'lead.chiTieu.daXoa'));
      },
      onError: baoLoi,
    }),
  );
}

/** Khuôn chung: lệnh ghi danh mục trả lại cả danh mục → đặt thẳng vào cache. */
function useLenhNguon<V>(goi: (vars: V) => Promise<DanhMucNguon>, khoaThanhCong: string) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async (dm: DanhMucNguon) => {
        qc.setQueryData(keys.lead.nguon, dm);
        await invalidateAffected(qc, 'nguonThayDoi');
        toast.ok(t(khoaThanhCong));
      },
      onError: baoLoi,
    }),
  );
}

export function useTaoNguon() {
  return useLenhNguon((input: TaoNguonInput) => nguonApi.taoNguon(input), 'lead.nguonQl.daThem');
}

export function useSuaNguon() {
  return useLenhNguon(
    (v: { id: string; input: SuaNguonInput }) => nguonApi.suaNguon(v.id, v.input),
    'lead.nguonQl.daLuu',
  );
}

export function useTaoChiTiet() {
  return useLenhNguon(
    (v: { nguonId: string; input: TaoNguonInput }) => nguonApi.taoChiTiet(v.nguonId, v.input),
    'lead.nguonQl.daThem',
  );
}

export function useSuaChiTiet() {
  return useLenhNguon(
    (v: { id: string; input: SuaChiTietInput }) => nguonApi.suaChiTiet(v.id, v.input),
    'lead.nguonQl.daLuu',
  );
}
