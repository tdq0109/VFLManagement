import type { ImportRow } from './types';

/* Columns of the import window, in the order of the "DOANH SỐ" sheet. `label` is the i18n key of the
   header; `kind` picks the editor and the display; `width` is the cell width in rem. */

export type ColumnKind = 'text' | 'number' | 'money' | 'date';

export interface SheetColumn {
  field: Exclude<keyof ImportRow, 'rowNo'>;
  label: string;
  kind: ColumnKind;
  width: number;
}

export const SHEET_COLUMNS: SheetColumn[] = [
  { field: 'soldOn', label: 'contractImport.sheetCol.soldOn', kind: 'date', width: 7 },
  { field: 'fullName', label: 'contractImport.sheetCol.fullName', kind: 'text', width: 12 },
  { field: 'phone', label: 'contractImport.sheetCol.phone', kind: 'text', width: 7.5 },
  { field: 'idNumber', label: 'contractImport.sheetCol.idNumber', kind: 'text', width: 8 },
  { field: 'customerCode', label: 'contractImport.sheetCol.customerCode', kind: 'text', width: 6.5 },
  { field: 'source', label: 'contractImport.sheetCol.source', kind: 'text', width: 7 },
  { field: 'sourceDetail', label: 'contractImport.sheetCol.sourceDetail', kind: 'text', width: 7 },
  { field: 'receiptNo', label: 'contractImport.sheetCol.receiptNo', kind: 'text', width: 5 },
  { field: 'contractNo', label: 'contractImport.sheetCol.contractNo', kind: 'text', width: 6.5 },
  { field: 'cardType', label: 'contractImport.sheetCol.cardType', kind: 'text', width: 5 },
  { field: 'productCode', label: 'contractImport.sheetCol.productCode', kind: 'text', width: 7.5 },
  { field: 'contractType', label: 'contractImport.sheetCol.contractType', kind: 'text', width: 6 },
  { field: 'paymentStatus', label: 'contractImport.sheetCol.paymentStatus', kind: 'text', width: 8 },
  { field: 'paymentMethod', label: 'contractImport.sheetCol.paymentMethod', kind: 'text', width: 7.5 },
  { field: 'listPrice', label: 'contractImport.sheetCol.listPrice', kind: 'money', width: 7 },
  { field: 'revenue', label: 'contractImport.sheetCol.revenue', kind: 'money', width: 7 },
  { field: 'sale1', label: 'contractImport.sheetCol.sale1', kind: 'text', width: 7 },
  { field: 'sale2', label: 'contractImport.sheetCol.sale2', kind: 'text', width: 7 },
  { field: 'pt1', label: 'contractImport.sheetCol.pt1', kind: 'text', width: 7 },
  { field: 'pt2', label: 'contractImport.sheetCol.pt2', kind: 'text', width: 7 },
  { field: 'bonusSessions', label: 'contractImport.sheetCol.bonusSessions', kind: 'number', width: 4.5 },
  { field: 'bonusDays', label: 'contractImport.sheetCol.bonusDays', kind: 'number', width: 4.5 },
  { field: 'bonusMonths', label: 'contractImport.sheetCol.bonusMonths', kind: 'number', width: 4.5 },
  { field: 'startOn', label: 'contractImport.sheetCol.startOn', kind: 'date', width: 7 },
  { field: 'endOn', label: 'contractImport.sheetCol.endOn', kind: 'date', width: 7 },
  { field: 'note', label: 'contractImport.sheetCol.note', kind: 'text', width: 9 },
  { field: 'contractStatus', label: 'contractImport.sheetCol.contractStatus', kind: 'text', width: 6.5 },
  { field: 'dateOfBirth', label: 'contractImport.sheetCol.dateOfBirth', kind: 'date', width: 7 },
  { field: 'address', label: 'contractImport.sheetCol.address', kind: 'text', width: 9 },
  { field: 'staffNote', label: 'contractImport.sheetCol.staffNote', kind: 'text', width: 6 },
];

/** Seller columns: an unmatched name there is mapped to an employee for every row that has it. */
export const SELLER_FIELDS = new Set<keyof ImportRow>(['sale1', 'sale2', 'pt1', 'pt2']);
