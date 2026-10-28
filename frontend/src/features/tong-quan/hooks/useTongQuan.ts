import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { tongQuanApi } from '../api';
import { kyHopLe } from '../tong-quan';
import type { Ky, TongQuanParams } from '../types';

/* Toàn bộ logic đọc của Tổng quan.

   `keepPreviousData`: đổi kỳ mà bảng số nhấp nháy về "đang tải" thì người xem
   mất mạch so sánh. Số cũ mờ đi rồi thay bằng số mới dễ theo dõi hơn.
   staleTime 0: khối "hôm nay" (ca, tiền trong ngày) phải tươi mỗi lần mở màn. */

export function useTongQuan(ky: Ky, locationId: string | undefined) {
  const p: TongQuanParams = { tuNgay: ky.tuNgay, denNgay: ky.denNgay, locationId };
  return useQuery({
    queryKey: keys.tongQuan.xem(p),
    queryFn: () => tongQuanApi.xem(p),
    enabled: kyHopLe(ky),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });
}
