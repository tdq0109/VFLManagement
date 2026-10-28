import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { hopDongApi } from '../api';
import { chuanHoaHopDong, type HopDongListParams } from '../types';

/** Danh sách hợp đồng có lọc + phân trang. */
export function useHopDongList(params: HopDongListParams) {
  return useQuery({
    queryKey: keys.hopDong.list(params),
    queryFn: () => hopDongApi.list(params),
    /* Backend trước đợt C trả 'dang-hieu-luc' — đổi về 'da-kich-hoat' ngay khi đọc. */
    select: (d) => ({ ...d, items: d.items.map(chuanHoaHopDong) }),
    placeholderData: keepPreviousData,
  });
}

/** Chi tiết một hợp đồng. id = null thì không gọi (ngăn kéo đang đóng).

    staleTime: 0 vì hợp đồng là chứng từ chạy qua nhiều người — sales chốt, thu
    ngân thu, kế toán xác minh. Đọc bản cũ rồi bấm bước tiếp là nhận 409. */
export function useHopDongDetail(id: string | null) {
  return useQuery({
    queryKey: keys.hopDong.detail(id ?? ''),
    queryFn: () => hopDongApi.detail(id as string),
    select: chuanHoaHopDong,
    enabled: id !== null,
    staleTime: 0,
  });
}
