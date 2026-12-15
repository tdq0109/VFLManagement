import type { ImportRow } from './types';

/* Reads the "DOANH SỐ" sheet of a sales workbook in the browser (read-excel-file, loaded only here) and turns
   each data row into an ImportRow. Columns are found by their header text, so inserted or moved columns still
   work; the header row is the first of the top rows that has a "HỌ TÊN" cell. */

type Cell = string | number | boolean | Date | null | undefined;

export class SheetFormatError extends Error {}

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

/** Header → field. A function header test for the few that only share a prefix. */
const COLUMNS: [keyof ImportRow, (h: string) => boolean][] = [
  ['soldOn', (h) => h === 'DD/MM/YYYY'],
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

const REQUIRED: (keyof ImportRow)[] = ['fullName', 'phone', 'contractNo', 'productCode', 'revenue', 'startOn'];
const NUMBERS = new Set<keyof ImportRow>(['listPrice', 'revenue', 'bonusSessions', 'bonusDays', 'bonusMonths']);
const DATES = new Set<keyof ImportRow>(['soldOn', 'startOn', 'endOn', 'dateOfBirth']);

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

/** Rows of the sheet. Throws SheetFormatError when the sheet or a required column is missing. */
export async function readSalesSheet(file: File): Promise<ImportRow[]> {
  const { default: readXlsxFile } = await import('read-excel-file/browser');
  const sheets = await readXlsxFile(file);
  const sheet = sheets.find((s) => norm(s.sheet) === 'DOANH SO') ?? (sheets.length === 1 ? sheets[0] : undefined);
  if (!sheet) throw new SheetFormatError('sheet');
  const data = sheet.data as Cell[][];
  const headerAt = data.slice(0, 10).findIndex((r) => r.some((c) => norm(c).startsWith('HO TEN')));
  if (headerAt < 0) throw new SheetFormatError('header');

  const index = new Map<keyof ImportRow, number>();
  (data[headerAt] ?? []).forEach((c, i) => {
    const h = norm(c);
    const hit = COLUMNS.find(([key, test]) => !index.has(key) && test(h));
    if (hit) index.set(hit[0], i);
  });
  const missing = REQUIRED.filter((k) => !index.has(k));
  if (missing.length > 0) throw new SheetFormatError(missing.join(', '));

  const rows: ImportRow[] = [];
  data.slice(headerAt + 1).forEach((r, i) => {
    const name = r[index.get('fullName')!];
    /* Skip empty rows and the column-number row under the header (its "name" cell is a number). */
    if (typeof name !== 'string' || name.trim() === '') return;
    const row = { rowNo: headerAt + 2 + i } as ImportRow;
    for (const [key] of COLUMNS) {
      const at = index.get(key);
      const v = at === undefined ? null : r[at];
      (row as unknown as Record<string, unknown>)[key] = NUMBERS.has(key)
        ? toNumber(v)
        : DATES.has(key)
          ? toIsoDate(v)
          : toText(v);
    }
    rows.push(row);
  });
  return rows;
}
