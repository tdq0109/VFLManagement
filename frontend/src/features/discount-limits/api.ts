import { api } from '@/lib/api';

/* Company discount limits. Backend: controller/sales/DiscountLimitController.java
   (GET / PUT /api/v1/discount-limits, plain JSON). Rates are ratios 0..1 of the list-price total. */

export interface DiscountLimits {
  /** Total discount anyone applies without approval. */
  selfApplyRate: number;
  /** Hard ceiling of the total discount, even with approval. */
  ceilingRate: number;
  canEdit: boolean;
}

export interface DiscountLimitsInput {
  selfApplyRate: number;
  ceilingRate: number;
}

export const discountLimitsApi = {
  get(): Promise<DiscountLimits> {
    return api.get('/v1/discount-limits');
  },
  save(input: DiscountLimitsInput): Promise<DiscountLimits> {
    return api.put('/v1/discount-limits', input);
  },
};
