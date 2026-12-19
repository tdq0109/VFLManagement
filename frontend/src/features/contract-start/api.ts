import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';

/* Contract start date rule (bug log row 16/17) — backend ContractStartController. */

const BASE = '/v1/contract-start';

export interface PendingStartApproval {
  orderItemId: string;
  contractId: string | null;
  contractNo: string | null;
  customerName: string | null;
  customerPhone: string | null;
  productName: string | null;
  branchName: string | null;
  /** ISO instant of the requested start. */
  requestedStart: string | null;
  signedAt: string | null;
  soldBy: string | null;
}

export interface StartDecisionResult {
  status: 'approved' | 'rejected';
  /** Why the package still waits after the decision (e.g. payment not complete); null = decided. */
  stillWaiting: string | null;
}

export interface EarlyActivationResult {
  membershipId: string;
  status: string;
  validFrom: string | null;
  validUntil: string | null;
}

export const contractStartApi = {
  pending(page: number, pageSize: number): Promise<Paged<PendingStartApproval>> {
    return api.get<Paged<PendingStartApproval>>(`${BASE}/approvals`, { query: { page, pageSize } });
  },
  approve(orderItemId: string, note?: string): Promise<StartDecisionResult> {
    return api.post<StartDecisionResult>(`${BASE}/approvals/${orderItemId}/approve`, { note: note ?? null });
  },
  reject(orderItemId: string, note: string): Promise<StartDecisionResult> {
    return api.post<StartDecisionResult>(`${BASE}/approvals/${orderItemId}/reject`, { note });
  },
  activateEarly(membershipId: string): Promise<EarlyActivationResult> {
    return api.post<EarlyActivationResult>(`${BASE}/early-activation/${membershipId}`, {});
  },
};
