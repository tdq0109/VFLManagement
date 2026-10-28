import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected } from '@/lib/query/keys';
import { khachHangApi } from '../api';
import type {
  DuyetDoiTenInput,
  GanGiamHoInput,
  GhiDongYInput,
  KhachHangInput,
  NgungDungInput,
} from '../types';

/* Toàn bộ logic ghi của nhóm Khách hàng. Component chỉ gọi hook.

   Lỗi ProblemDetails không nuốt: component đọc mutation.error để gắn thông báo
   vào đúng ô nhập. */

export function useCreateKhachHang() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: KhachHangInput) => khachHangApi.create(input),
      onSuccess: async () => {
        await invalidateAffected(qc, 'khachHangThayDoi');
        toast.ok(t('khachHang.daThem'));
      },
      onError: baoLoi,
    }),
  );
}

export function useUpdateKhachHang() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: KhachHangInput }) =>
        khachHangApi.update(vars.id, vars.input),
      onSuccess: async (kh) => {
        // Cũng làm mới hội viên: hồ sơ hội viên hiển thị tên và SĐT của khách.
        await invalidateAffected(qc, 'khachHangThayDoi');
        toast.ok(t('khachHang.daLuu'));
        // SYS-06: họ tên đã khoá → lần sửa tạo yêu cầu chờ Quản lý CLB duyệt, tên chưa đổi.
        if (kh.ketQuaDoiTen) toast.info(t('khachHang.srs.daGuiYeuCauDoiTen'), 7000);
      },
      onError: baoLoi,
    }),
  );
}

/* ---------- SRS v1.0: đồng ý, giám hộ, ngừng dùng, duyệt đổi tên ---------- */

function useLenhHoSo<V, R>(fn: (v: V) => Promise<R>, khoaToast: string) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: fn,
      onSuccess: async () => {
        await invalidateAffected(qc, 'khachHangThayDoi');
        toast.ok(t(khoaToast));
      },
      onError: baoLoi,
    }),
  );
}

export function useGhiDongY() {
  return useLenhHoSo((v: { id: string; input: GhiDongYInput }) => khachHangApi.ghiDongY(v.id, v.input),
    'khachHang.srs.daGhiDongY');
}

export function useGanGiamHo() {
  return useLenhHoSo((v: { id: string; input: GanGiamHoInput }) => khachHangApi.ganGiamHo(v.id, v.input),
    'khachHang.srs.daLuuGiamHo');
}

export function useNgungDung() {
  return useLenhHoSo((v: { id: string; input: NgungDungInput }) => khachHangApi.ngungDung(v.id, v.input),
    'khachHang.srs.daNgungDung');
}

export function useDuyetDoiTen() {
  return useLenhHoSo((v: { id: string; input: DuyetDoiTenInput }) => khachHangApi.duyetDoiTen(v.id, v.input),
    'khachHang.srs.daXuLyYeuCau');
}
