import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { tienApi } from '../api';
import type { BoLocHoan, ChiHoanInput, LapYeuCauHoanInput, YeuCauHoan } from '../types';

/* Đọc / ghi của nhóm Tiền. Mọi lệnh ghi hoàn tiền làm mới công nợ + ca thu ngân
   (phiếu chi tiền mặt làm giảm tiền mặt kỳ vọng của ca). */

export function useCongNoHopDong(hopDongId: string | undefined) {
  return useQuery({
    queryKey: keys.tien.congNoHopDong(hopDongId ?? ''),
    queryFn: () => tienApi.congNoHopDong(hopDongId as string),
    enabled: Boolean(hopDongId),
    /* Tiền vừa thu ở máy khác phải hiện ngay — công nợ cũ dễ thu trùng. */
    staleTime: 0,
  });
}

export function useCongNoKhach(khachHangId: string | undefined) {
  return useQuery({
    queryKey: keys.tien.congNoKhach(khachHangId ?? ''),
    queryFn: () => tienApi.congNoKhach(khachHangId as string),
    enabled: Boolean(khachHangId),
    retry: false,
  });
}

export function useBienNhan(phieuThuId: string | undefined) {
  return useQuery({
    queryKey: keys.tien.bienNhan(phieuThuId ?? ''),
    queryFn: () => tienApi.bienNhan(phieuThuId as string),
    enabled: Boolean(phieuThuId),
    retry: false,
  });
}

export function useDanhSachHoan(loc: BoLocHoan, enabled = true) {
  return useQuery({
    queryKey: keys.tien.hoan(loc),
    queryFn: () => tienApi.danhSachHoan(loc),
    enabled,
  });
}

export function usePhieuThuGoc(orderId: string | undefined) {
  return useQuery({
    queryKey: keys.tien.phieuThuGoc(orderId ?? ''),
    queryFn: () => tienApi.phieuThuGoc(orderId as string),
    enabled: Boolean(orderId),
    staleTime: 0,
  });
}

/** In (đếm lần in) — trả biên nhận với cờ banSao của lần in này. */
export function useInBienNhan() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (phieuThuId: string) => tienApi.inBienNhan(phieuThuId),
      onSuccess: (bn) => qc.setQueryData(keys.tien.bienNhan(bn.phieuThuId), bn),
      onError: baoLoi,
    }),
  );
}

function useSauGhiHoan() {
  const qc = useQueryClient();
  return () => invalidateAffected(qc, 'hoanTienThayDoi');
}

export function useLapHoan() {
  const lamMoi = useSauGhiHoan();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: LapYeuCauHoanInput) => tienApi.lapHoan(input),
      onSuccess: async () => {
        await lamMoi();
        toast.ok(t('dcTien.hoan.daLap'));
      },
      onError: baoLoi,
    }),
  );
}

type LenhHoan =
  | { loai: 'duyet'; id: string; ghiChu?: string }
  | { loai: 'tu-choi'; id: string; ghiChu: string }
  | { loai: 'rut'; id: string }
  | { loai: 'chi'; id: string; input: ChiHoanInput };

function goi(l: LenhHoan): Promise<YeuCauHoan> {
  switch (l.loai) {
    case 'duyet':
      return tienApi.duyetHoan(l.id, l.ghiChu);
    case 'tu-choi':
      return tienApi.tuChoiHoan(l.id, l.ghiChu);
    case 'rut':
      return tienApi.rutHoan(l.id);
    case 'chi':
      return tienApi.chiHoan(l.id, l.input);
  }
}

/** Một hook cho bốn lệnh của hàng chờ: duyệt / từ chối / rút / chi. */
export function useLenhHoan() {
  const lamMoi = useSauGhiHoan();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async (yc) => {
        await lamMoi();
        toast.ok(t(`dcTien.hoan.trangThai.${yc.trangThai}`) + ' — ' + t('dcTien.hoan.yeuCauSo', { so: yc.id }));
      },
      onError: baoLoi,
    }),
  );
}
