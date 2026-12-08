import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { useMotLuot } from '@/lib/query/motLuot';
import { keys } from '@/lib/query/keys';
import { lichPtApi } from './api';
import { invalidateAffected } from '@/lib/query/keys';
import type { BuoiPt, DatCauHinhInput, GoiParams, HoiVienTapThuParams, KhungTrongParams, LichParams, RatingsParams } from './types';

/* Truy vấn + lệnh ghi của cụm Lịch PT. Lệnh ghi xong làm mới cả tiền tố 'lich-pt' (lịch, buổi
   hôm nay, gói PT, lịch sử) và nhánh hội viên (số buổi còn lại hiện ở màn Hội viên). */

const TU_LAM_MOI_MS = 30_000;

export function useDanhMucPt(locationId?: string) {
  return useQuery({
    queryKey: keys.lichPt.danhMuc(locationId),
    queryFn: () => lichPtApi.danhMuc(locationId),
    staleTime: 5 * 60_000,
  });
}

export function useLichPt(params: LichParams) {
  return useQuery({
    queryKey: keys.lichPt.lich(params),
    queryFn: () => lichPtApi.lich(params),
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

/** Khung giờ trống (PTB-01) — chỉ gọi khi đã chọn CLB. */
export function useKhungTrong(params: KhungTrongParams, enabled = true) {
  return useQuery({
    queryKey: keys.lichPt.khungTrong(params),
    queryFn: () => lichPtApi.khungTrong(params),
    placeholderData: keepPreviousData,
    enabled,
  });
}

export function useGoiPt(params: GoiParams, enabled = true) {
  return useQuery({
    queryKey: keys.lichPt.goi(params),
    queryFn: () => lichPtApi.goi(params),
    placeholderData: keepPreviousData,
    enabled,
  });
}

/** 31/10 — hội viên và suất F0 / FA chu kỳ 3 tháng; `chuaDung` = danh sách cảnh báo chưa dùng. */
export function useHoiVienTapThu(params: HoiVienTapThuParams, enabled = true) {
  return useQuery({
    queryKey: keys.lichPt.tapThu(params),
    queryFn: () => lichPtApi.hoiVienTapThu(params),
    placeholderData: keepPreviousData,
    enabled,
  });
}

/** Member ratings of PT sessions: managers get reviews, a coach only their own averages. */
export function useRatings(params: RatingsParams) {
  return useQuery({
    queryKey: keys.lichPt.ratings(params),
    queryFn: () => lichPtApi.ratings(params),
    placeholderData: keepPreviousData,
  });
}

export function useLichSuGoi(entitlementId: string | null, participantId?: string) {
  return useQuery({
    queryKey: keys.lichPt.lichSu(entitlementId ?? '', participantId),
    queryFn: () => lichPtApi.lichSuGoi(entitlementId as string, participantId),
    enabled: Boolean(entitlementId),
  });
}

/** Thông điệp lỗi để hiện ngay trong hộp thoại: lỗi từng ô gộp lại, không có thì thông điệp chung. */
export function loiCua(err: unknown, t: (k: string) => string): string | null {
  if (!err) return null;
  if (err instanceof ApiError) {
    const o = Object.values(err.fieldErrors);
    return o.length > 0 ? o.join(' ') : err.message;
  }
  return t('loi.khongLuuDuoc');
}

/** Sau một lệnh trên buổi: làm mới lịch / hội viên rồi toast. */
export function useSauLenhPt(khoa: string) {
  const qc = useQueryClient();
  const t = useT();
  return async (b: BuoiPt) => {
    await Promise.all([
      qc.invalidateQueries({ queryKey: keys.lichPt.all }),
      qc.invalidateQueries({ queryKey: keys.hoiVien.all }),
      /* Buổi tập thử ghi sự kiện / đổi giai đoạn lead. */
      b.laTapThu ? invalidateAffected(qc, 'leadThayDoi') : Promise.resolve(),
    ]);
    toast.ok(t(khoa, { ten: b.khachTen }));
  };
}

/** Khuôn chung: gọi → làm mới → toast. Lỗi KHÔNG toast — hộp thoại tự hiện bằng loiCua(). */
function useLenhPt<V>(goi: (v: V) => Promise<BuoiPt>, khoa: string) {
  const sau = useSauLenhPt(khoa);
  return useMotLuot(useMutation({ mutationFn: goi, onSuccess: sau }));
}

export const useDatLichPt = () => useLenhPt(lichPtApi.datLich, 'lichPt.tb.daDat');
export const useDatTapThuPt = () => useLenhPt(lichPtApi.datTapThu, 'lichPt.tb.daDat');
export const useXacNhanPt = () => useLenhPt((id: string) => lichPtApi.xacNhan(id), 'lichPt.tb.daXacNhan');
export const useDoiLichPt = () =>
  useLenhPt((v: { id: string; input: Parameters<typeof lichPtApi.doiLich>[1] }) => lichPtApi.doiLich(v.id, v.input), 'lichPt.tb.daDoi');
export const useHuyPt = () => useLenhPt(
  (v: { id: string; ghiChu: string; clbHuy: boolean }) => lichPtApi.huy(v.id, v.ghiChu, v.clbHuy),
  'lichPt.tb.daHuy',
);
export const useCheckInPt = () =>
  useLenhPt((v: { id: string; lyDo: string }) => lichPtApi.checkIn(v.id, v.lyDo), 'lichPt.tb.daCheckIn');
/** Camera Face ID check-in: webcam frames matched against the customer's registered face (sổ lỗi #8). */
export const useFaceCameraCheckInPt = () =>
  useLenhPt((v: { id: string; photos: string[] }) => lichPtApi.faceCamera(v.id, v.photos), 'lichPt.tb.daCheckIn');
export const useHoanThanhPt = () =>
  useLenhPt((v: { id: string; ghiChu?: string }) => lichPtApi.hoanThanh(v.id, v.ghiChu), 'lichPt.tb.daXong');
export const useVangPt = () => useLenhPt((v: { id: string; ghiChu?: string }) => lichPtApi.vang(v.id, v.ghiChu), 'lichPt.tb.daVang');
export const useOverridePt = () =>
  useLenhPt((v: { id: string; input: Parameters<typeof lichPtApi.override>[1] }) => lichPtApi.override(v.id, v.input), 'lichPt.tb.daOverride');

/** Lưu luật thời gian Lịch PT; xong làm mới danh mục + lịch (nút được phép đổi theo luật). */
export function useDatCauHinhPt() {
  const qc = useQueryClient();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: (input: DatCauHinhInput) => lichPtApi.datCauHinh(input),
      onSuccess: async () => {
        await qc.invalidateQueries({ queryKey: keys.lichPt.all });
        toast.ok(t('lichPt.cauHinh.daLuu'));
      },
    }),
  );
}
