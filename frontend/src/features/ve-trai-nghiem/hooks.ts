import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import type { LeadChiTiet } from '@/features/lead/types';
import { veTraiNghiemApi } from './api';
import type { PhuongThucThuVe } from './types';

/** Vé trải nghiệm của khách gắn với lead. */
export function useVeCuaLead(leadId: string | null) {
  return useQuery({
    queryKey: keys.lead.veTraiNghiem(leadId ?? ''),
    queryFn: () => veTraiNghiemApi.cuaLead(leadId as string),
    enabled: leadId !== null,
  });
}

/** Loại vé đang cấp được, kèm số lần khách đã nhận. */
export function useLoaiVe(params: { khachHangId?: string; locationId?: string }, enabled = true) {
  return useQuery({
    queryKey: keys.lead.loaiVe(params),
    queryFn: () => veTraiNghiemApi.loaiVe(params),
    enabled,
  });
}

export function useCapVe() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { leadId: string; sanPhamId: string; locationId?: string }) =>
        veTraiNghiemApi.capTuLead(vars.leadId, { sanPhamId: vars.sanPhamId, locationId: vars.locationId }),
      onSuccess: async (lead: LeadChiTiet) => {
        qc.setQueryData(keys.lead.detail(lead.id), lead);
        await invalidateAffected(qc, 'leadThayDoi');
        toast.ok(t('veTraiNghiem.daCap'));
      },
      onError: baoLoi,
    }),
  );
}

export function useVaoCuaVe() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; locationId: string }) => veTraiNghiemApi.vaoCua(vars.id, vars.locationId),
      onSuccess: async (kq) => {
        await invalidateAffected(qc, 'leadThayDoi');
        toast.ok(
          kq.vaoLaiTrongNgay
            ? t('veTraiNghiem.daVaoLai')
            : kq.truBuoi > 0
              ? t('veTraiNghiem.daVaoTruBuoi', { conLai: kq.ve.conLai ?? 0 })
              : t('veTraiNghiem.daVao'),
        );
      },
      onError: baoLoi,
    }),
  );
}

export function useHuyVe() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; lyDo: string }) => veTraiNghiemApi.huy(vars.id, vars.lyDo),
      onSuccess: async () => {
        await invalidateAffected(qc, 'leadThayDoi');
        toast.ok(t('veTraiNghiem.daHuy'));
      },
      onError: baoLoi,
    }),
  );
}

export function useThuTienVe() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; phuongThuc: PhuongThucThuVe; maThamChieu?: string; khoa: string }) =>
        veTraiNghiemApi.thuTien(vars.id, { phuongThuc: vars.phuongThuc, maThamChieu: vars.maThamChieu }, vars.khoa),
      onSuccess: async (ve) => {
        await invalidateAffected(qc, 'leadThayDoi');
        toast.ok(t('veTraiNghiem.daThu', { soTien: money(ve.gia) }));
      },
      onError: baoLoi,
    }),
  );
}
