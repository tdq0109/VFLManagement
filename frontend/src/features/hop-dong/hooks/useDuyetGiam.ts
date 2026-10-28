import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { keys } from '@/lib/query/keys';
import { duyetGiamApi, type DuyetGiamListParams, type YeuCauDuyetGiam } from '../apiGiam';

/* Đọc / ghi của duyệt giảm tay (ORD-01). Duyệt / từ chối / rút đổi cả tình trạng chặn chốt bán
   của hợp đồng (HopDong.duyetGiamTay, allowedActions) nên làm mới cả nhánh hợp đồng. */

/** Hàng chờ / lịch sử của người duyệt. */
export function useDuyetGiamList(params: DuyetGiamListParams, enabled = true) {
  return useQuery({
    queryKey: keys.duyetGiam.list(params),
    queryFn: () => duyetGiamApi.list(params),
    enabled,
  });
}

/** Tình trạng + yêu cầu mới nhất của một hợp đồng. */
export function useDuyetGiamCuaHopDong(hopDongId: string | undefined, enabled = true) {
  return useQuery({
    queryKey: keys.duyetGiam.hopDong(hopDongId ?? ''),
    queryFn: () => duyetGiamApi.cuaHopDong(hopDongId as string),
    enabled: enabled && !!hopDongId,
  });
}

type LenhDuyet = { loai: 'duyet'; id: string; ghiChu?: string }
  | { loai: 'tu-choi'; id: string; ghiChu: string }
  | { loai: 'rut'; id: string };

/** Một mutation cho cả ba lệnh — màn chỉ cần một trạng thái "đang gửi". */
export function useLenhDuyetGiam() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (lenh: LenhDuyet): Promise<YeuCauDuyetGiam> => {
      switch (lenh.loai) {
        case 'duyet':
          return duyetGiamApi.duyet(lenh.id, lenh.ghiChu);
        case 'tu-choi':
          return duyetGiamApi.tuChoi(lenh.id, lenh.ghiChu);
        default:
          return duyetGiamApi.rut(lenh.id);
      }
    },
    onSuccess: async (yc, lenh) => {
      await Promise.all([
        qc.invalidateQueries({ queryKey: keys.duyetGiam.all }),
        qc.invalidateQueries({ queryKey: keys.hopDong.all }),
        qc.invalidateQueries({ queryKey: keys.thongBao.all }),
      ]);
      toast.ok(t(`dcGiam.thongBao.${lenh.loai}`, { ma: yc.maHopDong ?? yc.donHangId }));
    },
    onError: baoLoi,
  });
}
