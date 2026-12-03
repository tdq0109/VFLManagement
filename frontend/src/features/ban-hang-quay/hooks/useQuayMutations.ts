import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { useT } from '@/components/shell/NgonNguProvider';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { banHangQuayApi } from '../api';
import { fmtDate, money } from '@/lib/format';
import type {
  BanHangInput,
  CaThuNgan,
  ChotNgay,
  ChotNgayInput,
  ChuyenCaInput,
  DongCaInput,
  KetQuaChuyenCa,
  MoCaInput,
  YeuCauHuy,
} from '../types';

/* Toàn bộ logic ghi của quầy. Mọi thao tác đều làm mới ca đang mở: bán một vé
   xong thì tiền mặt kỳ vọng cuối ca đổi ngay.

   Chữ của toast lấy qua useT() bên trong từng hook, không gọi t() ở module
   scope. */

function useLamMoiCa() {
  const qc = useQueryClient();
  return (locationId: string) =>
    Promise.all([
      qc.invalidateQueries({ queryKey: keys.banHangQuay.caDangMo(locationId) }),
      invalidateAffected(qc, 'banVeQuay'),
    ]);
}

export function useMoCa() {
  const lamMoi = useLamMoiCa();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: MoCaInput) => banHangQuayApi.moCa(input),
      onSuccess: async (ca: CaThuNgan) => {
        await lamMoi(ca.locationId);
        toast.ok(t('quay.daMoCa', { maCa: ca.maCa }));
      },
      onError: baoLoi,
    }),
  );
}

export function useDongCa() {
  const lamMoi = useLamMoiCa();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { caId: string; input: DongCaInput }) =>
        banHangQuayApi.dongCa(vars.caId, vars.input),
      onSuccess: async (ca: CaThuNgan) => {
        await lamMoi(ca.locationId);
        toast.ok(t('quay.daDongCa', { maCa: ca.maCa }));
      },
      onError: baoLoi,
    }),
  );
}

/** PAY-15: Quản lý CLB / Kế toán đối soát ca đã chốt của người khác. */
export function useDoiSoatCa() {
  const lamMoi = useLamMoiCa();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { caId: string; ghiChu?: string }) => banHangQuayApi.doiSoatCa(vars.caId, vars.ghiChu),
      onSuccess: async (ca: CaThuNgan) => {
        await lamMoi(ca.locationId);
        toast.ok(t('quay.doiSoat.daXong', { maCa: ca.maCa }));
      },
      onError: baoLoi,
    }),
  );
}

export function useBanHang(locationId: string) {
  const lamMoi = useLamMoiCa();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { caId: string; input: BanHangInput }) =>
        banHangQuayApi.banHang(vars.caId, vars.input),
      onSuccess: async () => {
        await lamMoi(locationId);
        toast.ok(t('quay.daThuTien'));
      },
      onError: baoLoi,
    }),
  );
}

/** Gửi yêu cầu huỷ giao dịch (PAY-13). Giao dịch chưa huỷ ngay: chờ người khác duyệt. */
export function useHuyGiaoDich(locationId: string) {
  const lamMoi = useLamMoiCa();
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { caId: string; giaoDichId: string; lyDo: string }) =>
        banHangQuayApi.huyGiaoDich(vars.caId, vars.giaoDichId, vars.lyDo),
      onSuccess: async () => {
        await Promise.all([
          lamMoi(locationId),
          qc.invalidateQueries({ queryKey: [...keys.banHangQuay.all, 'yeu-cau-huy'] }),
        ]);
        toast.ok(t('quay.daGuiYeuCauHuy'));
      },
      onError: baoLoi,
    }),
  );
}

/** Duyệt / từ chối / rút một yêu cầu huỷ. Làm mới cả ca lẫn hàng chờ. */
export function useQuyetYeuCauHuy() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; viec: 'duyet' | 'tu-choi' | 'rut'; ghiChu?: string }) =>
        vars.viec === 'duyet'
          ? banHangQuayApi.duyetHuy(vars.id, vars.ghiChu)
          : vars.viec === 'tu-choi'
            ? banHangQuayApi.tuChoiHuy(vars.id, vars.ghiChu ?? '')
            : banHangQuayApi.rutHuy(vars.id),
      onSuccess: async (yc: YeuCauHuy, vars) => {
        await Promise.all([
          qc.invalidateQueries({ queryKey: keys.banHangQuay.all }),
          invalidateAffected(qc, 'banVeQuay'),
        ]);
        toast.ok(
          t(
            vars.viec === 'duyet'
              ? 'quay.huy.daDuyet'
              : vars.viec === 'tu-choi'
                ? 'quay.huy.daTuChoi'
                : 'quay.huy.daRut',
            { ma: yc.maGiaoDich },
          ),
        );
      },
      onError: baoLoi,
    }),
  );
}

/** Chuyển ca: chốt ca đang chạy rồi mở ngay ca kế tiếp. Toast nói rõ cả hai
    vế và tiền bàn giao, vì chỉ báo "đã chuyển ca" thì người trực không biết
    mình đang đứng trên ca nào. */
export function useChuyenCa() {
  const lamMoi = useLamMoiCa();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { caId: string; input: ChuyenCaInput }) =>
        banHangQuayApi.chuyenCa(vars.caId, vars.input),
      onSuccess: async (kq: KetQuaChuyenCa) => {
        await lamMoi(kq.caMoi.locationId);
        toast.ok(
          t('quay.daChuyenCa', {
            maCu: kq.caDaDong.maCa,
            maMoi: kq.caMoi.maCa,
            soTien: money(kq.caMoi.tienDauCa),
          }),
        );
      },
      onError: baoLoi,
    }),
  );
}

/** V73: confirm a day closing the system saved at closing time. */
export function useReviewDayClosing() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: ({ closingId, note }: { closingId: string; note?: string }) =>
        banHangQuayApi.reviewDayClosing(closingId, note),
      onSuccess: async (ban: ChotNgay) => {
        await qc.invalidateQueries({ queryKey: keys.banHangQuay.all });
        toast.ok(t('quay.chotNgay.daDuyetToast', { ngay: fmtDate(ban.ngay) }));
      },
      onError: baoLoi,
    }),
  );
}

/** Chốt ngày: khoá ngày làm việc sau khi nhân viên xác nhận bản tổng kết. */
export function useChotNgay() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: ChotNgayInput) => banHangQuayApi.chotNgay(input),
      onSuccess: async (ban: ChotNgay) => {
        await Promise.all([
          qc.invalidateQueries({ queryKey: keys.banHangQuay.all }),
          invalidateAffected(qc, 'banVeQuay'),
        ]);
        toast.ok(t('quay.daChotNgay', { ngay: fmtDate(ban.ngay) }));
      },
      onError: baoLoi,
    }),
  );
}
