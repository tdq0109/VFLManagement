import type { ImportRow } from './types';
import template from './templateSheet.json';

/* Reading a sales workbook in the browser (read-excel-file, loaded only here), in the steps of the import
   window (16/12/2026, like MISA): read every sheet → pick the sheet and the header row → map each field of the
   software to a column of the file (auto-matched by header text, changeable) → build one ImportRow per data
   row. */

export type Cell = string | number | boolean | Date | null | undefined;
export type Field = Exclude<keyof ImportRow, 'rowNo'>;
export type Mapping = Partial<Record<Field, number>>;

export interface Workbook {
  sheets: { name: string; data: Cell[][] }[];
}

/** Upper case, no accents, single spaces: "SỐ \nHỢP ĐỒNG" → "SO HOP DONG". */
export function norm(v: unknown): string {
  return String(v ?? '')
    .replace(/đ/g, 'd')
    .replace(/Đ/g, 'D')
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .replace(/\s+/g, ' ')
    .trim()
    .toUpperCase();
}

/** Header text → field, for the automatic mapping. A function test for the few that only share a prefix. */
const AUTO: [Field, (h: string) => boolean][] = [
  ['soldOn', (h) => h === 'DD/MM/YYYY' || h === 'NGAY BAN'],
  ['fullName', (h) => h.startsWith('HO TEN')],
  ['phone', (h) => h === 'SDT'],
  ['idNumber', (h) => h === 'CCCD'],
  ['customerCode', (h) => h === 'MA KHACH HANG'],
  ['source', (h) => h === 'NGUON KHACH'],
  ['sourceDetail', (h) => h === 'CHI TIET NGUON'],
  ['receiptNo', (h) => h === 'SO BIEN NHAN'],
  ['contractNo', (h) => h === 'SO HOP DONG'],
  ['cardType', (h) => h === 'LOAI THE'],
  ['productCode', (h) => h === 'MA GOI'],
  ['contractType', (h) => h === 'LOAI HD'],
  ['paymentStatus', (h) => h === 'TRANG THAI THANH TOAN'],
  ['paymentMethod', (h) => h === 'HINH THUC THANH TOAN'],
  ['listPrice', (h) => h === 'GIA NIEM YET'],
  ['revenue', (h) => h.startsWith('DOANH SO (')],
  ['staffNote', (h) => h === 'CS NHAP'],
  ['sale1', (h) => h === 'SALE1'],
  ['sale2', (h) => h === 'SALE2'],
  ['pt1', (h) => h === 'PT1'],
  ['pt2', (h) => h === 'PT2'],
  ['bonusSessions', (h) => h === 'CONG BUOI'],
  ['bonusDays', (h) => h === 'CONG NGAY'],
  ['bonusMonths', (h) => h === 'CONG THANG'],
  ['startOn', (h) => h.startsWith('NGAY BAT DAU')],
  ['endOn', (h) => h.startsWith('NGAY KET THUC')],
  ['note', (h) => h === 'GHI CHU'],
  ['contractStatus', (h) => h === 'TRANG THAI HOP DONG'],
  ['dateOfBirth', (h) => h === 'NGAY SINH'],
  ['address', (h) => h === 'DIA CHI'],
];

/** Fields the import cannot do without: they must be mapped to a column ("bắt buộc ghép cột"). */
export const REQUIRED = new Set<Field>(['soldOn', 'fullName', 'phone', 'contractNo', 'productCode', 'revenue', 'startOn']);
const NUMBERS = new Set<Field>(['listPrice', 'revenue', 'bonusSessions', 'bonusDays', 'bonusMonths']);
const DATES = new Set<Field>(['soldOn', 'startOn', 'endOn', 'dateOfBirth']);

/** Header of each field in the template file, as in the clubs' sales workbook (data in templateSheet.json). */
export const TEMPLATE_HEADERS = template.headers as Record<Field, string>;

function pad(n: number): string {
  return String(n).padStart(2, '0');
}

/** A date cell (the library gives UTC midnight) or a "d/m/yyyy" text → yyyy-MM-dd; years before 1920 are junk. */
export function toIsoDate(v: Cell): string | null {
  let y: number;
  let m: number;
  let d: number;
  if (v instanceof Date) {
    if (Number.isNaN(v.getTime())) return null;
    y = v.getUTCFullYear();
    m = v.getUTCMonth() + 1;
    d = v.getUTCDate();
  } else if (typeof v === 'string') {
    const hit = /^\s*(\d{1,2})[/.-](\d{1,2})[/.-](\d{4})\s*$/.exec(v);
    if (!hit) return null;
    d = Number(hit[1]);
    m = Number(hit[2]);
    y = Number(hit[3]);
  } else {
    return null;
  }
  if (y < 1920 || m < 1 || m > 12 || d < 1 || d > 31) return null;
  return `${y}-${pad(m)}-${pad(d)}`;
}

function toNumber(v: Cell): number | null {
  if (typeof v === 'number') return Number.isFinite(v) ? v : null;
  if (typeof v === 'string') {
    const n = Number(v.replace(/[.,\s]/g, ''));
    return v.trim() !== '' && Number.isFinite(n) ? n : null;
  }
  return null;
}

function toText(v: Cell): string | null {
  if (v === null || v === undefined) return null;
  if (v instanceof Date) return toIsoDate(v);
  const s = String(v).trim();
  return s === '' ? null : s;
}

/** Every sheet of the workbook. Throws when the file is not a readable .xlsx. */
export async function readWorkbook(file: File): Promise<Workbook> {
  const { default: readXlsxFile } = await import('read-excel-file/browser');
  const sheets = await readXlsxFile(file);
  return { sheets: sheets.map((s) => ({ name: s.sheet, data: s.data as Cell[][] })) };
}

/** The "DOANH SỐ" sheet when there is one, else the first. */
export function guessSheet(wb: Workbook): number {
  const i = wb.sheets.findIndex((s) => norm(s.name) === 'DOANH SO');
  return i >= 0 ? i : 0;
}

/** First of the top rows that has a "HỌ TÊN" cell (0-based), else the first row. */
export function guessHeaderRow(data: Cell[][]): number {
  const i = data.slice(0, 10).findIndex((r) => r.some((c) => norm(c).startsWith('HO TEN')));
  return i >= 0 ? i : 0;
}

/** Header texts of the chosen row (one line each, as typed). */
export function headersOf(data: Cell[][], headerAt: number): string[] {
  return (data[headerAt] ?? []).map((c) => String(c ?? '').replace(/\s+/g, ' ').trim());
}

/** Each field → the first column whose header matches it. */
export function autoMapping(headers: string[]): Mapping {
  const mapping: Mapping = {};
  headers.forEach((h, i) => {
    const n = norm(h);
    const hit = AUTO.find(([field, test]) => mapping[field] === undefined && test(n));
    if (hit) mapping[hit[0]] = i;
  });
  return mapping;
}

/** One row per data row under the header (sheet row numbers, 1-based); rows without a name are skipped. */
export function buildRows(data: Cell[][], headerAt: number, mapping: Mapping): ImportRow[] {
  const fields = Object.keys(TEMPLATE_HEADERS) as Field[];
  const rows: ImportRow[] = [];
  data.slice(headerAt + 1).forEach((r, i) => {
    const nameAt = mapping.fullName;
    const name = nameAt === undefined ? null : r[nameAt];
    /* Skip empty rows and the column-number row under the header (its "name" cell is a number). */
    if (typeof name !== 'string' || name.trim() === '') return;
    const row = { rowNo: headerAt + 2 + i } as ImportRow;
    for (const f of fields) {
      const at = mapping[f];
      const v = at === undefined ? null : r[at];
      (row as unknown as Record<string, unknown>)[f] = NUMBERS.has(f) ? toNumber(v) : DATES.has(f) ? toIsoDate(v) : toText(v);
    }
    rows.push(row);
  });
  return rows;
}

/** First data value of a column, as text, to show next to the mapping. */
export function sampleOf(data: Cell[][], headerAt: number, column: number | undefined): string {
  if (column === undefined) return '';
  for (const r of data.slice(headerAt + 1, headerAt + 20)) {
    const v = r[column];
    if (v === null || v === undefined || String(v).trim() === '') continue;
    if (typeof r[column] === 'number' && String(v).length < 3) continue; // the column-number row
    return v instanceof Date ? (toIsoDate(v) ?? '') : String(v).trim();
  }
  return '';
}
