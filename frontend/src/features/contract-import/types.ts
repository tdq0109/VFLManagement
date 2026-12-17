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
  /** Before VAT; the sheet's DOANH SỐ includes VAT. */
  listPrice: number;
  type: string;
  taxRate: number;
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

/** A problem of one sheet cell; field null = the row as a whole. */
export interface Issue {
  field: keyof ImportRow | null;
  level: 'error' | 'warning';
  message: string;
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
  /** 16/12/2026: errors / warnings by sheet column, to colour the cells. */
  issues: Issue[];
  customer?: PreviewCustomer;
  product?: PreviewProduct;
  sellers: PreviewSeller[];
  duplicate?: Duplicate;
  /** The phone belongs to customers with another name: pick one of them or a new customer. */
  customerOptions?: PreviewCustomer[];
  /** The ID number is already on file under another name or phone: the package goes to that customer. */
  idMatch?: IdMatch;
}

export interface IdMatch {
  customer: PreviewCustomer;
  packages: OwnedPackage[];
}

export interface OwnedPackage {
  membershipNo: string;
  name: string;
  status: string;
  validFrom?: string;
  validUntil?: string;
  contractNo?: string;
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
}

/** Choices made in the import window, sent with every check and with the import. */
export interface Choices {
  /** Sheet seller name → employee id, for names the check could not match. */
  sellers: Record<string, string>;
  /** Row number → existing customer id, or "new", when the phone belongs to someone with another name. */
  customers: Record<string, string>;
  /** Contract number → version chosen on the compare dialog; missing = keep the system's. */
  duplicates: Record<string, DuplicateChoice>;
}

/** Which version wins for a contract number already in the system. */
export type DuplicateChoice = 'system' | 'file';

export interface CommitRequest extends Choices {
  branchId: string;
  rows: ImportRow[];
  fileName: string;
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
  /** The saved import (history). */
  batchId?: string;
}

/** One past import, as listed in the history. */
export interface BatchSummary {
  id: string;
  locationId: string;
  locationName: string;
  fileName: string;
  createdBy: string;
  createdAt: string;
  totalRows: number;
  created: number;
  updated: number;
  kept: number;
  failed: number;
}

export interface BatchDetail {
  summary: BatchSummary;
  rows: ImportRow[];
  groups: GroupResult[];
}
