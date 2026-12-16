import { api } from '@/lib/api';
import type {
  BatchDetail,
  BatchSummary,
  Choices,
  CommitRequest,
  CommitResult,
  ImportRow,
  Preview,
} from './types';
import type { Paged } from '@/lib/api/types';

/* The only place that knows the contract import endpoints.
     ContractImportController  @RequestMapping("/api/v1/contract-imports") */

const BASE = '/v1/contract-imports';

export const contractImportApi = {
  /** Check the rows of a "DOANH SỐ" sheet, with the choices made in the window; writes nothing. */
  preview(branchId: string, rows: ImportRow[], choices: Pick<Choices, 'sellers' | 'customers'>): Promise<Preview> {
    return api.post<Preview>(`${BASE}/preview`, { branchId, rows, ...choices });
  },
  /** Check again and write: one contract per group, each on its own (a failed group does not undo others). */
  commit(req: CommitRequest): Promise<CommitResult> {
    return api.post<CommitResult>(`${BASE}/commit`, req);
  },
  /** Past imports of a club, newest first. */
  batches(locationId: string, page: number, pageSize: number): Promise<Paged<BatchSummary>> {
    return api.get<Paged<BatchSummary>>(`${BASE}/batches`, { query: { locationId, page, pageSize } });
  },
  batch(id: string): Promise<BatchDetail> {
    return api.get<BatchDetail>(`${BASE}/batches/${id}`);
  },
};
