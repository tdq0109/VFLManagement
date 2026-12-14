import { api } from '@/lib/api';
import type { ImportRow, Preview } from './types';

/* The only place that knows the contract import endpoints.
     ContractImportController  @RequestMapping("/api/v1/contract-imports") */

const BASE = '/v1/contract-imports';

export const contractImportApi = {
  /** Check the rows of a "DOANH SỐ" sheet; writes nothing. */
  preview(branchId: string, rows: ImportRow[]): Promise<Preview> {
    return api.post<Preview>(`${BASE}/preview`, { branchId, rows });
  },
};
