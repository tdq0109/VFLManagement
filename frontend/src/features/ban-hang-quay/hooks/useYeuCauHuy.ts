import { useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { banHangQuayApi } from '../api';
import type { TrangThaiYeuCauHuy } from '../types';

/** Yêu cầu huỷ phiếu thu (PAY-13) của một CLB (hoặc mọi CLB xem được khi để trống). */
export function useYeuCauHuy(
  locationId: string | undefined,
  trangThai: TrangThaiYeuCauHuy | 'tat-ca' = 'cho-duyet',
  batDau = true,
) {
  return useQuery({
    queryKey: keys.banHangQuay.yeuCauHuy({ locationId: locationId ?? null, trangThai }),
    queryFn: () => banHangQuayApi.yeuCauHuy(locationId, trangThai),
    enabled: batDau,
    /* Hàng chờ duyệt đổi theo thao tác của người khác ở quầy — giữ mới. */
    staleTime: 10_000,
  });
}
