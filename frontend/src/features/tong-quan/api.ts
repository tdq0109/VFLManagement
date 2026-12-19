import { api } from '@/lib/api';
import type { Access, DetailRow, OperationMetric, Operations, Paged, Sales, SaleLine } from './roleReport';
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

/* Role reports (bug log rows 42/43) — Operations and Sales tabs. */

const ROLE_BASE = '/v1/role-reports';

export interface PeriodQuery {
  fromDate: string;
  toDate: string;
  locationId?: string;
}

export const roleReportApi = {
  access: (locationId?: string) => api.get<Access>(`${ROLE_BASE}/access`, { query: { locationId } }),
  operations: (q: PeriodQuery) => api.get<Operations>(`${ROLE_BASE}/operations`, { query: { ...q } }),
  operationsDetail: (metric: OperationMetric, q: PeriodQuery, page: number, pageSize: number) =>
    api.get<Paged<DetailRow>>(`${ROLE_BASE}/operations/${metric}`, { query: { ...q, page, pageSize } }),
  sales: (q: PeriodQuery) => api.get<Sales>(`${ROLE_BASE}/sales`, { query: { ...q } }),
  sellerLines: (employeeId: string, q: PeriodQuery, page: number, pageSize: number) =>
    api.get<Paged<SaleLine>>(`${ROLE_BASE}/sales/sellers/${encodeURIComponent(employeeId)}`, {
      query: { ...q, page, pageSize },
    }),
};
