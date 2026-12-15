/* Shapes of the contract import. Backend: dto/contractimport/ContractImportViews.java. */

/** One sheet row as sent to the server. Dates are ISO yyyy-MM-dd, null when the cell is not a date. */
export interface ImportRow {
  rowNo: number;
  soldOn: string | null;
  fullName: string | null;
  phone: string | null;
  idNumber: string | null;
  customerCode: string | null;
  source: string | null;
  sourceDetail: string | null;
  receiptNo: string | null;
  contractNo: string | null;
  cardType: string | null;
  productCode: string | null;
  contractType: string | null;
  paymentStatus: string | null;
  paymentMethod: string | null;
  listPrice: number | null;
  revenue: number | null;
  sale1: string | null;
  sale2: string | null;
  pt1: string | null;
  pt2: string | null;
  bonusSessions: number | null;
  bonusDays: number | null;
  bonusMonths: number | null;
  startOn: string | null;
  endOn: string | null;
  note: string | null;
  contractStatus: string | null;
  dateOfBirth: string | null;
  address: string | null;
  staffNote: string | null;
}

export type RowStatus = 'ready' | 'duplicate' | 'error' | 'skipped';
/** retail / fee: one paid sale order per row (wave 2), not a contract. */
export type RowKind = 'contract' | 'deposit' | 'completion' | 'retail' | 'fee';

export interface PreviewCustomer {
  id?: string;
  code?: string;
  name: string;
  phone: string;
  isNew: boolean;
}

export interface PreviewProduct {
  versionId: string;
  code: string;
  name: string;
  listPrice: number;
  type: string;
}

export interface PreviewSeller {
  name: string;
  role: 'sale' | 'pt';
  employeeId?: string;
  employeeName?: string;
}

export interface CompareField {
  label: string;
  system: string | null;
  file: string | null;
  same: boolean;
}

export interface Duplicate {
  contractId: string;
  contractNo: string;
  status: string;
  fields: CompareField[];
}

export interface PreviewRow {
  rowNo: number;
  kind: RowKind;
  status: RowStatus;
  groupKey?: string;
  contractNo?: string;
  contractType?: string;
  errors: string[];
  warnings: string[];
  customer?: PreviewCustomer;
  product?: PreviewProduct;
  sellers: PreviewSeller[];
  duplicate?: Duplicate;
  /** Package change the row carries (fee rows CN / NC / BL, UPGRADE contracts). */
  change?: PackageChange;
  /** The customer's running packages, to pick the one the change applies to. */
  packages?: PackageOption[];
  /** What the import does when nothing is chosen on the screen. */
  suggestion?: ChangeSuggestion;
}

export type PackageChange = 'transfer' | 'upgrade' | 'freeze';

export interface PackageOption {
  id: string;
  membershipNo: string;
  productName: string;
  status: string;
  validFrom?: string;
  validUntil?: string;
  contractNo?: string;
}

export interface ChangeSuggestion {
  membershipId?: string;
  freezeFrom?: string;
  freezeTo?: string;
  validUntil?: string;
}

export interface ProductOption {
  versionId: string;
  code: string;
  name: string;
  type: string;
}

/** The change chosen for one row on the screen; unset parts take the suggestion. */
export interface RowAction {
  membershipId?: string;
  recipientCustomerId?: string;
  recipientName?: string;
  recipientPhone?: string;
  targetVersionId?: string;
  validUntil?: string;
  freezeFrom?: string;
  freezeTo?: string;
  /** Record only the money of the row. */
  skip?: boolean;
}

export interface Preview {
  branchId: string;
  total: number;
  ready: number;
  duplicates: number;
  errors: number;
  skipped: number;
  rows: PreviewRow[];
  employees: { id: string; name: string }[];
  /** Membership / PT packages on sale: targets of an upgrade fee row. */
  upgradeProducts: ProductOption[];
}

/** Which version wins for a contract number already in the system. */
export type DuplicateChoice = 'system' | 'file';

export interface CommitRequest {
  branchId: string;
  rows: ImportRow[];
  /** Sheet seller name → employee id, for names the check could not match. */
  sellers: Record<string, string>;
  /** Contract number → version chosen on the compare dialog; missing = keep the system's. */
  duplicates: Record<string, DuplicateChoice>;
  /** Row number → package change chosen on the screen. */
  actions: Record<string, RowAction>;
}

export type GroupStatus = 'created' | 'updated' | 'kept' | 'failed' | 'blocked';

export interface GroupResult {
  groupKey: string;
  kind: RowKind;
  contractNo?: string;
  rowNos: number[];
  status: GroupStatus;
  contractId?: string;
  message?: string;
}

export interface CommitResult {
  created: number;
  updated: number;
  kept: number;
  failed: number;
  groups: GroupResult[];
}
