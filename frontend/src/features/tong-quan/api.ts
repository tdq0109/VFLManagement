import { api } from '@/lib/api';
import type { TongQuan, TongQuanParams } from './types';

/* Nơi duy nhất biết đường dẫn endpoint của Tổng quan.

   Một lần gọi trả đủ mọi khối, kể cả số kỳ liền trước để so sánh — backend
   tính kỳ trước cùng độ dài, màn không gọi lần hai. */

const BASE = '/v1/tong-quan';

export const tongQuanApi = {
  xem(params: TongQuanParams): Promise<TongQuan> {
    return api.get<TongQuan>(BASE, {
      query: { fromDate: params.tuNgay, toDate: params.denNgay, locationId: params.locationId },
    });
  },
};
