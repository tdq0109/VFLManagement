import { api } from '@/lib/api';
import type { CommitRequest, CommitResult, ImportRow, Preview } from './types';

/* The only place that knows the contract import endpoints.
     ContractImportController  @RequestMapping("/api/v1/contract-imports") */

const BASE = '/v1/contract-imports';

export const contractImportApi = {
  /** Check the rows of a "DOANH SỐ" sheet; writes nothing. */
  preview(branchId: string, rows: ImportRow[]): Promise<Preview> {
    return api.post<Preview>(`${BASE}/preview`, { branchId, rows });
  },
  /** Check again and write: one contract per group, each on its own (a failed group does not undo others). */
  commit(req: CommitRequest): Promise<CommitResult> {
    return api.post<CommitResult>(`${BASE}/commit`, req);
  },
};
