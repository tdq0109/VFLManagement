import type { MembershipChangeRequest, MembershipFreeze } from '@/features/hoi-vien/types';

/* Package services on Bán hàng › Đơn phí dịch vụ (15/12/2026): transfer, upgrade, freeze.
   Matches crm/.../dto/membership/PackageServiceViews.java. */

export type PackageServiceKind = 'transfer' | 'upgrade' | 'freeze';

export interface PackageServiceRow {
  kind: PackageServiceKind;
  id: string;
  membershipId: string;
  membershipNo: string;
  productName: string;
  customerName?: string;
  customerPhone?: string;
  status: string;
  createdAt: string;
  /** Transfer / upgrade: the change request with its actions. */
  changeRequest?: MembershipChangeRequest;
  /** Freeze: the freeze with its actions. */
  freeze?: MembershipFreeze;
}

export interface PackageOption {
  id: string;
  membershipNo: string;
  productName: string;
  productType: string;
  status: string;
  validUntil?: string;
  customerName?: string;
  customerPhone?: string;
  branchId: string;
  branchName?: string;
}

export interface PackageServicePage {
  items: PackageServiceRow[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
}

export interface PackageServiceListParams {
  locationId?: string;
  kind?: PackageServiceKind;
  pending?: boolean;
  page: number;
  pageSize: number;
}
