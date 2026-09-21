'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { voucherApi } from './api';
import type {
  DotVoucher,
  DotVoucherInput,
  KiemMaInput,
  LoaiDotVoucher,
  MaListParams,
  MaVoucher,
  PhatHanhInput,
  SuDungInput,
  TrangThaiDot,
} from './types';

/* Đọc và ghi của nhóm Voucher. Lỗi ProblemDetails không nuốt: màn đọc
   `mutation.error` để gắn vào đúng ô nhập, giống nhóm Sản phẩm. */

export function useDotVoucher(
  params: { search?: string; loai?: LoaiDotVoucher; trangThai?: TrangThaiDot } = {},
  enabled = true,
) {
  return useQuery({
    queryKey: keys.voucher.dot(params),
    queryFn: () => voucherApi.listDot(params),
    enabled,
  });
}

export function useMaVoucher(params: MaListParams, enabled = true) {
  return useQuery({
    queryKey: keys.voucher.ma(params),
    queryFn: () => voucherApi.listMa(params),
    enabled,
  });
}

export function useTaoDotVoucher() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: DotVoucherInput) => voucherApi.createDot(input),
      onSuccess: async () => {
        await invalidateAffected(qc, 'voucherThayDoi');
        toast.ok(t('voucher.daTaoDot'));
      },
      onError: baoLoi,
    }),
  );
}

export function useSuaDotVoucher() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: DotVoucherInput }) =>
        voucherApi.updateDot(vars.id, vars.input),
      onSuccess: async () => {
        await invalidateAffected(qc, 'voucherThayDoi');
        toast.ok(t('voucher.daLuuDot'));
      },
      onError: baoLoi,
    }),
  );
}

export function useDoiKichHoatDot() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; kichHoat: boolean }) =>
        voucherApi.doiKichHoat(vars.id, vars.kichHoat),
      onSuccess: async (_d: DotVoucher) => {
        await invalidateAffected(qc, 'voucherThayDoi');
      },
      onError: baoLoi,
    }),
  );
}

export function usePhatHanhVoucher() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: PhatHanhInput }) =>
        voucherApi.phatHanh(vars.id, vars.input),
      onSuccess: async (ds: MaVoucher[]) => {
        await invalidateAffected(qc, 'voucherThayDoi');
        toast.ok(t('voucher.daPhatHanhSo', { so: ds.length }));
      },
      onError: baoLoi,
    }),
  );
}

export function useThuHoiVoucher() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; lyDo?: string }) => voucherApi.thuHoi(vars.id, vars.lyDo),
      onSuccess: async () => {
        await invalidateAffected(qc, 'voucherThayDoi');
        toast.ok(t('voucher.daThuHoi'));
      },
      onError: baoLoi,
    }),
  );
}

/** Kiểm mã: KHÔNG cache theo khoá query vì mã gõ tay đổi liên tục và kết quả
    phụ thuộc số lượt đã tiêu ở thời điểm bấm. */
export function useKiemMa() {
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (input: KiemMaInput) => voucherApi.kiemMa(input),
    onError: baoLoi,
  });
}

export function useSuDungVoucher() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: SuDungInput) => voucherApi.suDung(input),
      onSuccess: async () => {
        await invalidateAffected(qc, 'voucherThayDoi');
        toast.ok(t('voucher.daTieu'));
      },
      onError: baoLoi,
    }),
  );
}
