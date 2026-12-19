'use client';

import { useEffect, useMemo, useRef, useState } from 'react';
import Link from 'next/link';
import { Download, Maximize2, Minimize2, Upload, X } from 'lucide-react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Button,
  CacBuoc,
  ChonMot,
  ConfirmDialog,
  FormField,
  HopThoai,
  NgayInput,
  NhomChon,
  Pagination,
  Pill,
  Table,
  Td,
  Th,
  toast,
} from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, money } from '@/lib/format';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { cn } from '@/lib/utils';
import { bangThanhSheet, taiVeXlsx } from '@/packages/xlsx-writer';
import { hrefHopDong } from '@/features/hop-dong/duongDan';
import { contractImportApi } from './api';
import template from './templateSheet.json';
import { SELLER_FIELDS, SHEET_COLUMNS, type SheetColumn } from './columns';
import {
  REQUIRED,
  TEMPLATE_HEADERS,
  autoMapping,
  buildRows,
  guessHeaderRow,
  guessSheet,
  headersOf,
  readWorkbook,
  sampleOf,
  type Field,
  type Mapping,
  type Workbook,
} from './readSheet';
import type {
  Choices,
  Duplicate,
  DuplicateChoice,
  GroupResult,
  GroupStatus,
  ImportRow,
  Issue,
  PreviewRow,
} from './types';

/* 16/12/2026: the import window, in the four steps of MISA AMIS's "Nhập khẩu từ Excel":
     1. Chọn tệp nguồn — club, the workbook, its sheet and header row, the template file, and the mode:
        Thêm mới (contract numbers already in the system are kept) or Cập nhật (their sellers follow the file);
     2. Ghép dữ liệu — each field of the software against a column of the file, matched by header text and
        changeable; required fields must be mapped (tabs Đã ghép / Chưa ghép);
     3. Kiểm tra dữ liệu — the rows like the sheet itself: green cells fine, red refused, amber to look at, grey
        skipped, with Tình trạng and Chi tiết lỗi per row. A cell can be fixed right here (checked again on the
        server); the check can be downloaded as Excel. "Nhập dữ liệu" imports the valid rows only;
     4. Kết quả nhập — what each group became, downloadable; failed rows can be fixed (back to step 3) and
        imported again — rows already imported come back as duplicates and are kept.
   Reopened from the history, the window starts at step 4 with that import's rows and result. */

type Mode = 'add' | 'update';
type Filter = 'all' | 'error' | 'warning' | 'skipped';
type Cell = { rowNo: number; field: SheetColumn['field'] | null };

const EMPTY_CHOICES: Choices = { sellers: {}, customers: {}, duplicates: {} };

export interface ImportSheetWindowProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  branchId: string;
  /** Reopened from the history: the rows of that import and what it did. */
  past?: { fileName: string; rows: ImportRow[]; branchId: string; groups: GroupResult[] };
}

export function ImportSheetWindow({ open, onOpenChange, branchId: initialBranch, past }: ImportSheetWindowProps) {
  const t = useT();
  const qc = useQueryClient();
  const { options } = useLocationScope();
  const [step, setStep] = useState(past ? 3 : 0);

  /* Step 1 — source. */
  const [branchId, setBranchId] = useState(past?.branchId ?? initialBranch);
  const [fileName, setFileName] = useState(past?.fileName ?? '');
  const [book, setBook] = useState<Workbook | null>(null);
  const [sheetAt, setSheetAt] = useState(0);
  const [headerAt, setHeaderAt] = useState(0);
  const [mode, setMode] = useState<Mode>('add');
  const [reading, setReading] = useState(false);
  const [readError, setReadError] = useState<string | null>(null);

  /* Step 2 — mapping. */
  const [mapping, setMapping] = useState<Mapping>({});
  const data = useMemo(() => book?.sheets[sheetAt]?.data ?? [], [book, sheetAt]);
  const headers = useMemo(() => headersOf(data, headerAt), [data, headerAt]);

  /* Step 3 — check. */
  const [rows, setRows] = useState<ImportRow[]>(past?.rows ?? []);
  const [choices, setChoices] = useState<Choices>(EMPTY_CHOICES);
  const [version, setVersion] = useState(0);
  const [edited, setEdited] = useState(false);
  const [selected, setSelected] = useState<Cell | null>(null);
  const [wide, setWide] = useState(false);
  const [filter, setFilter] = useState<Filter>('all');
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(100);
  const [compare, setCompare] = useState<Duplicate | null>(null);
  const [confirming, setConfirming] = useState(false);
  const grid = useRef<HTMLDivElement>(null);

  /* Step 4 — result (also shown on step 3 once there is one). */
  const [groups, setGroups] = useState<GroupResult[] | undefined>(past?.groups);

  /* Every edit or choice bumps the version; the check runs again once typing pauses. */
  const checkVersion = useDebouncedValue(version, 600);
  const latest = useRef({ rows, choices });
  useEffect(() => {
    latest.current = { rows, choices };
  }, [rows, choices]);
  const check = useQuery({
    queryKey: ['contract-import', 'preview', branchId, checkVersion],
    queryFn: () =>
      contractImportApi.preview(branchId, latest.current.rows, {
        sellers: latest.current.choices.sellers,
        customers: latest.current.choices.customers,
      }),
    enabled: open && step >= 2 && !!branchId && rows.length > 0,
    placeholderData: keepPreviousData,
    staleTime: Infinity,
    retry: false,
  });
  const preview = check.data;
  const checking = check.isFetching || version !== checkVersion;

  const byRow = useMemo(() => new Map((preview?.rows ?? []).map((r) => [r.rowNo, r])), [preview]);
  const resultByRow = useMemo(() => {
    const m = new Map<number, GroupResult>();
    (groups ?? []).forEach((g) => g.rowNos.forEach((n) => m.set(n, g)));
    return m;
  }, [groups]);

  /** A duplicate contract number: the choice made on it, else what the mode says. */
  const duplicateChoice = (no: string): DuplicateChoice => choices.duplicates[no] ?? (mode === 'update' ? 'file' : 'system');

  const shown = useMemo(
    () =>
      rows.filter((r) => {
        const p = byRow.get(r.rowNo);
        if (filter === 'all') return true;
        if (!p) return false;
        if (filter === 'error') return p.status === 'error' || resultFailed(resultByRow.get(r.rowNo));
        if (filter === 'skipped') return p.status === 'skipped';
        return p.status !== 'skipped' && (p.status === 'duplicate' || p.issues.some((i) => i.level === 'warning'));
      }),
    [rows, byRow, filter, resultByRow],
  );
  const pageCount = Math.max(1, Math.ceil(shown.length / size));
  const pageRows = shown.slice((page - 1) * size, page * size);

  const counts = useMemo(() => {
    const c = { ready: 0, error: 0, warning: 0, skipped: 0 };
    (preview?.rows ?? []).forEach((p) => {
      if (p.status === 'skipped') c.skipped++;
      else if (p.status === 'error') c.error++;
      else {
        c.ready++;
        if (p.issues.some((i) => i.level === 'warning') || p.status === 'duplicate') c.warning++;
      }
    });
    return c;
  }, [preview]);

  /* Contracts / orders the import will write: every valid group, and each duplicate taking the file's version. */
  const toWrite = useMemo(() => {
    const keys = new Set<string>();
    (preview?.rows ?? []).forEach((r) => {
      if (r.status === 'ready' && r.groupKey) keys.add(r.groupKey);
      if (r.status === 'duplicate' && r.contractNo && duplicateChoice(r.contractNo) === 'file') {
        keys.add(r.groupKey ?? r.contractNo);
      }
    });
    return keys.size;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [preview, choices, mode]);

  const commit = useMutation({
    mutationFn: () => {
      const duplicates: Record<string, DuplicateChoice> = {};
      (preview?.rows ?? []).forEach((r) => {
        if (r.status === 'duplicate' && r.contractNo) duplicates[r.contractNo] = duplicateChoice(r.contractNo);
      });
      return contractImportApi.commit({ branchId, rows, fileName, ...choices, duplicates });
    },
    onSuccess: (r) => {
      setConfirming(false);
      setGroups(r.groups);
      setEdited(false);
      setVersion((v) => v + 1);
      setStep(3);
      qc.invalidateQueries({ queryKey: ['hop-dong'] });
      qc.invalidateQueries({ queryKey: ['contract-import', 'batches'] });
      toast.ok(t('contractImport.done', { created: r.created, failed: r.failed }));
    },
    onError: () => setConfirming(false),
  });

  async function pickFile(f: File) {
    setReading(true);
    setReadError(null);
    try {
      const wb = await readWorkbook(f);
      if (wb.sheets.length === 0) throw new Error('empty');
      const s = guessSheet(wb);
      const sheet = wb.sheets[s]?.data ?? [];
      const h = guessHeaderRow(sheet);
      setBook(wb);
      setFileName(f.name);
      setSheetAt(s);
      setHeaderAt(h);
      setMapping(autoMapping(headersOf(sheet, h)));
    } catch {
      setBook(null);
      setReadError(t('contractImport.readError'));
    } finally {
      setReading(false);
    }
  }

  function changeSource(nextSheet: number, nextHeader: number) {
    if (!book) return;
    setSheetAt(nextSheet);
    setHeaderAt(nextHeader);
    setMapping(autoMapping(headersOf(book.sheets[nextSheet]?.data ?? [], nextHeader)));
  }

  const missing = [...REQUIRED].filter((f) => mapping[f] === undefined);

  function toCheck() {
    const built = buildRows(data, headerAt, mapping);
    if (built.length === 0) {
      toast.error(t('contractImport.noRows'));
      return;
    }
    setRows(built);
    setChoices(EMPTY_CHOICES);
    setGroups(undefined);
    setSelected(null);
    setFilter('all');
    setPage(1);
    setEdited(false);
    setVersion((v) => v + 1);
    setStep(2);
  }

  function edit(rowNo: number, field: SheetColumn['field'], value: string | number | null) {
    setRows((cur) => cur.map((r) => (r.rowNo === rowNo ? { ...r, [field]: value } : r)));
    setEdited(true);
    setVersion((v) => v + 1);
  }

  function choose(next: Partial<Choices>, recheck = true) {
    setChoices((cur) => ({ ...cur, ...next }));
    if (recheck) setVersion((v) => v + 1);
  }

  function download(withResult: boolean) {
    const head = [
      t('contractImport.col.row'),
      t('contractImport.window.colStatus'),
      t('contractImport.window.colErrors'),
      ...(withResult ? [t('contractImport.resultTitle'), t('contractImport.window.colResultNote')] : []),
      ...SHEET_COLUMNS.map((c) => t(c.label)),
    ];
    const body = rows.map((r) => {
      const p = byRow.get(r.rowNo);
      const g = resultByRow.get(r.rowNo);
      return [
        r.rowNo,
        p ? t(`contractImport.status.${p.status}`) : '',
        resultFailed(g) && withResult ? (g?.message ?? '') : p ? errorText(t, p.issues) : '',
        ...(withResult ? [g ? t(`contractImport.resultStatus.${g.status}`) : '', g?.message ?? ''] : []),
        ...SHEET_COLUMNS.map((c) => r[c.field] ?? ''),
      ];
    });
    const base = (fileName || 'nhap-hop-dong').replace(/\.xlsx$/i, '');
    taiVeXlsx([bangThanhSheet(t('contractImport.window.resultSheet'), [head, ...body])], `${base} - ${withResult ? 'ket-qua-nhap' : 'kiem-tra'}.xlsx`);
  }

  const checkError = check.error instanceof ApiError ? check.error.message : check.error ? t('contractImport.readError') : null;
  const commitError = commit.error instanceof ApiError ? commit.error.message : null;
  const selectedRow = selected ? rows.find((r) => r.rowNo === selected.rowNo) : undefined;
  const steps = [
    t('contractImport.step.source'),
    t('contractImport.step.mapping'),
    t('contractImport.step.check'),
    t('contractImport.step.result'),
  ];

  return (
    <HopThoai
      open={open}
      onOpenChange={onOpenChange}
      size="full"
      chuaLuu={(step === 1 || step === 2) && (edited || !groups)}
      title={fileName ? t('contractImport.window.title', { file: fileName }) : t('contractImport.button')}
      description={t(`contractImport.stepHint.${['source', 'mapping', 'check', 'result'][step]}`)}
    >
      <div className="flex h-full min-h-0 flex-col gap-3">
        {step === 2 && wide ? null : <CacBuoc buoc={steps} hienTai={step} />}

        {step === 0 ? (
          <SourceStep
            branchId={branchId}
            onBranch={setBranchId}
            options={options}
            book={book}
            fileName={fileName}
            reading={reading}
            readError={readError}
            sheetAt={sheetAt}
            headerAt={headerAt}
            mode={mode}
            onFile={pickFile}
            onSource={changeSource}
            onMode={setMode}
          />
        ) : null}

        {step === 1 ? <MappingStep data={data} headers={headers} headerAt={headerAt} mapping={mapping} onMapping={setMapping} /> : null}

        {step === 2 ? (
          /* 18/12/2026: on a short screen the whole step scrolls instead of squeezing the grid; "Mở rộng bảng"
             hides the steps, the result bar and the empty cell panel to give the grid the height. */
          <div className="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto">
            <div className="flex flex-wrap items-center gap-2">
              <Pill tone="ok">{t('contractImport.window.countReady', { n: counts.ready })}</Pill>
              <Pill tone="bad">{t('contractImport.window.countError', { n: counts.error })}</Pill>
              <Pill tone="warn">{t('contractImport.window.countWarning', { n: counts.warning })}</Pill>
              <Pill>{t('contractImport.window.countSkipped', { n: counts.skipped })}</Pill>
              {checking ? <span className="text-xs text-muted">{t('contractImport.checking')}</span> : null}
              <NhomChon
                className="ml-auto"
                aria-label={t('contractImport.filter')}
                value={filter}
                onChange={(v) => {
                  setFilter(v);
                  setPage(1);
                }}
                options={[
                  { value: 'all', label: t('contractImport.filterAll') },
                  { value: 'error', label: t('contractImport.window.filterError') },
                  { value: 'warning', label: t('contractImport.window.filterWarning') },
                  { value: 'skipped', label: t('contractImport.status.skipped') },
                ]}
              />
              <Button size="sm" variant="ghost" aria-pressed={wide} onClick={() => setWide((w) => !w)}>
                {wide ? <Minimize2 className="h-4 w-4" aria-hidden /> : <Maximize2 className="h-4 w-4" aria-hidden />}
                {wide ? t('contractImport.window.collapse') : t('contractImport.window.expand')}
              </Button>
            </div>
            {groups && !wide ? <ResultSummary groups={groups} past={false} /> : null}
            {checkError || commitError ? (
              <p role="alert" className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
                {checkError ?? commitError}
              </p>
            ) : null}

            <div ref={grid} className={cn('flex-1 rounded-control border border-line', wide ? 'min-h-[24rem]' : 'min-h-[18rem]')}>
              <Table dinhTieuDe theTrenDienThoai={false} khungClassName="h-full max-h-none" className="w-max text-xs">
                <thead>
                  <tr>
                    <Th className="left-0 !z-[3] w-12 min-w-12 max-w-12">{t('contractImport.col.row')}</Th>
                    <Th className="left-12 !z-[3]">{t('contractImport.window.colStatus')}</Th>
                    <Th className="min-w-[18rem]">{t('contractImport.window.colErrors')}</Th>
                    {SHEET_COLUMNS.map((c) => (
                      <Th key={c.field} style={{ minWidth: `${c.width}rem` }}>
                        {t(c.label)}
                      </Th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {pageRows.map((r) => (
                    <SheetRow
                      key={r.rowNo}
                      row={r}
                      preview={byRow.get(r.rowNo)}
                      result={resultByRow.get(r.rowNo)}
                      selected={selected?.rowNo === r.rowNo ? selected.field : undefined}
                      onSelect={setSelected}
                    />
                  ))}
                </tbody>
              </Table>
            </div>
            <Pagination
              page={page}
              pageCount={pageCount}
              onPageChange={setPage}
              tongSo={shown.length}
              kichThuoc={size}
              onKichThuoc={(k) => {
                setSize(k);
                setPage(1);
              }}
              cuonToi={grid}
            />
            {wide && !selected ? null : <CellPanel
              onClose={() => setSelected(null)}
              cell={selected}
              row={selectedRow}
              preview={selected ? byRow.get(selected.rowNo) : undefined}
              result={selected ? resultByRow.get(selected.rowNo) : undefined}
              employees={preview?.employees ?? []}
              choices={choices}
              duplicateChoice={duplicateChoice}
              onEdit={edit}
              onChoose={choose}
              onCompare={setCompare}
            />}
          </div>
        ) : null}

        {step === 3 ? <ResultStep groups={groups ?? []} /> : null}

        <div className="flex flex-wrap items-center justify-end gap-2 border-t border-line pt-3">
          {step === 1 && missing.length > 0 ? (
            <span className="mr-auto text-sm text-bad">
              {t('contractImport.mapping.missing', {
                fields: missing.map((f) => t(SHEET_COLUMNS.find((c) => c.field === f)!.label)).join(', '),
              })}
            </span>
          ) : null}
          {step === 2 || step === 3 ? (
            <Button variant="ghost" className="mr-auto" disabled={!preview && step === 2} onClick={() => download(step === 3)}>
              <Download className="h-4 w-4" aria-hidden />
              {step === 3 ? t('contractImport.window.downloadResult') : t('contractImport.window.downloadCheck')}
            </Button>
          ) : null}
          {step === 1 || (step === 2 && book) ? (
            <Button variant="ghost" onClick={() => setStep(step - 1)}>
              {t('contractImport.back')}
            </Button>
          ) : null}
          {step === 0 ? (
            <Button disabled={!book || !branchId} onClick={() => setStep(1)}>
              {t('contractImport.next')}
            </Button>
          ) : null}
          {step === 1 ? (
            <Button disabled={missing.length > 0} onClick={toCheck}>
              {t('contractImport.next')}
            </Button>
          ) : null}
          {step === 2 ? (
            <Button disabled={toWrite === 0 || checking || commit.isPending} onClick={() => setConfirming(true)}>
              <Upload className="h-4 w-4" aria-hidden />
              {t('contractImport.window.importValid', { n: toWrite })}
            </Button>
          ) : null}
          {step === 3 ? (
            <>
              {rows.length > 0 ? (
                <Button variant="ghost" onClick={() => setStep(2)}>
                  {t('contractImport.window.fixFailed')}
                </Button>
              ) : null}
              <Button onClick={() => onOpenChange(false)}>{t('action.dong')}</Button>
            </>
          ) : null}
        </div>
      </div>

      <HopThoai
        open={!!compare}
        onOpenChange={(o) => !o && setCompare(null)}
        title={t('contractImport.compareTitle', { no: compare?.contractNo ?? '' })}
        description={t('contractImport.compareHint')}
      >
        {compare ? (
          <div className="space-y-3">
            <Table theTrenDienThoai={false}>
              <thead>
                <tr>
                  <Th>{t('contractImport.col.field')}</Th>
                  <Th>{t('contractImport.col.system')}</Th>
                  <Th>{t('contractImport.col.file')}</Th>
                </tr>
              </thead>
              <tbody>
                {compare.fields.map((f) => (
                  <tr key={f.label} className={f.same ? '' : 'bg-pill-warn-bg'}>
                    <Td className="font-medium text-ink">{f.label}</Td>
                    <Td>{f.system ?? '—'}</Td>
                    <Td>{f.file ?? '—'}</Td>
                  </tr>
                ))}
              </tbody>
            </Table>
            <NhomChon
              aria-label={t('contractImport.choice')}
              value={duplicateChoice(compare.contractNo)}
              onChange={(v) => choose({ duplicates: { ...choices.duplicates, [compare.contractNo]: v } }, false)}
              options={[
                { value: 'system', label: t('contractImport.choiceSystem') },
                { value: 'file', label: t('contractImport.choiceFile') },
              ]}
            />
            <p className="text-xs text-muted">{t('contractImport.choiceHint')}</p>
          </div>
        ) : null}
      </HopThoai>

      <ConfirmDialog
        open={confirming}
        onOpenChange={setConfirming}
        title={t('contractImport.confirmTitle', { n: toWrite })}
        description={t('contractImport.confirmHint')}
        confirmLabel={t('contractImport.window.importValid', { n: toWrite })}
        pending={commit.isPending}
        onConfirm={() => commit.mutate()}
      />
    </HopThoai>
  );
}

/** Excel column letters: 0 → A, 26 → AA. */
function columnName(i: number): string {
  let s = '';
  for (let n = i + 1; n > 0; n = Math.floor((n - 1) / 26)) s = String.fromCharCode(65 + ((n - 1) % 26)) + s;
  return s;
}

function SourceStep({
  branchId,
  onBranch,
  options,
  book,
  fileName,
  reading,
  readError,
  sheetAt,
  headerAt,
  mode,
  onFile,
  onSource,
  onMode,
}: {
  branchId: string;
  onBranch: (id: string) => void;
  options: { id: string; name: string }[];
  book: Workbook | null;
  fileName: string;
  reading: boolean;
  readError: string | null;
  sheetAt: number;
  headerAt: number;
  mode: Mode;
  onFile: (f: File) => void;
  onSource: (sheet: number, header: number) => void;
  onMode: (m: Mode) => void;
}) {
  const t = useT();

  function downloadTemplate() {
    const fields = Object.keys(TEMPLATE_HEADERS) as Field[];
    const example = template.example as Partial<Record<Field, string | number>>;
    taiVeXlsx(
      [bangThanhSheet(template.sheetName, [fields.map((f) => TEMPLATE_HEADERS[f]), fields.map((f) => example[f] ?? '')])],
      template.fileName,
    );
  }

  return (
    <div className="min-h-0 flex-1 overflow-y-auto">
      <div className="grid max-w-3xl gap-4 md:grid-cols-2">
        <FormField label={t('chung.cauLacBo')} htmlFor="import-club" required>
          <select id="import-club" className="field" value={branchId} onChange={(e) => onBranch(e.target.value)}>
            {options.map((o) => (
              <option key={o.id} value={o.id}>
                {o.name}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('contractImport.file')} htmlFor="import-file" required error={readError ?? undefined}>
          <input
            id="import-file"
            type="file"
            accept=".xlsx"
            className="field py-2"
            disabled={reading}
            onChange={(e) => {
              const f = e.target.files?.[0];
              if (f) onFile(f);
            }}
          />
        </FormField>
        {book ? (
          <>
            <FormField label={t('contractImport.source.sheet')} htmlFor="import-sheet">
              <select
                id="import-sheet"
                className="field"
                value={sheetAt}
                onChange={(e) => {
                  const s = Number(e.target.value);
                  onSource(s, 0);
                }}
              >
                {book.sheets.map((s, i) => (
                  <option key={`${s.name}-${i}`} value={i}>
                    {s.name}
                  </option>
                ))}
              </select>
            </FormField>
            <FormField label={t('contractImport.source.headerRow')} htmlFor="import-header" hint={t('contractImport.source.headerHint')}>
              <input
                id="import-header"
                className="field"
                inputMode="numeric"
                value={String(headerAt + 1)}
                onChange={(e) => {
                  const n = Number(e.target.value.replace(/\D/g, ''));
                  if (n >= 1) onSource(sheetAt, n - 1);
                }}
              />
            </FormField>
          </>
        ) : null}
        <div className="space-y-1 md:col-span-2">
          <p className="text-sm font-medium text-ink">{t('contractImport.source.mode')}</p>
          <NhomChon
            aria-label={t('contractImport.source.mode')}
            value={mode}
            onChange={onMode}
            options={[
              { value: 'add', label: t('contractImport.source.modeAdd') },
              { value: 'update', label: t('contractImport.source.modeUpdate') },
            ]}
          />
          <p className="text-xs text-muted">
            {mode === 'add' ? t('contractImport.source.modeAddHint') : t('contractImport.source.modeUpdateHint')}
          </p>
        </div>
        <div className="space-y-1 md:col-span-2">
          <Button variant="link" onClick={downloadTemplate}>
            <Download className="h-4 w-4" aria-hidden />
            {t('contractImport.source.template')}
          </Button>
          <p className="text-xs text-muted">{t('contractImport.source.templateHint')}</p>
        </div>
        {fileName && book ? (
          <p className="text-sm text-muted md:col-span-2">
            {t('contractImport.source.read', { file: fileName, sheets: book.sheets.length })}
          </p>
        ) : null}
      </div>
    </div>
  );
}

function MappingStep({
  data,
  headers,
  headerAt,
  mapping,
  onMapping,
}: {
  data: Parameters<typeof sampleOf>[0];
  headers: string[];
  headerAt: number;
  mapping: Mapping;
  onMapping: (m: Mapping) => void;
}) {
  const t = useT();
  const [tab, setTab] = useState<'mapped' | 'unmapped' | 'all'>('all');
  const mapped = SHEET_COLUMNS.filter((c) => mapping[c.field] !== undefined);
  const list = SHEET_COLUMNS.filter((c) =>
    tab === 'all' ? true : tab === 'mapped' ? mapping[c.field] !== undefined : mapping[c.field] === undefined,
  );
  const columns = headers
    .map((h, i) => ({ giaTri: String(i), nhan: `${columnName(i)} · ${h || t('contractImport.mapping.noHeader')}` }));

  return (
    <div className="flex min-h-0 flex-1 flex-col gap-3">
      <NhomChon
        className="self-start"
        aria-label={t('contractImport.step.mapping')}
        value={tab}
        onChange={setTab}
        options={[
          { value: 'all', label: t('contractImport.mapping.all', { n: SHEET_COLUMNS.length }) },
          { value: 'mapped', label: t('contractImport.mapping.mapped', { n: mapped.length }) },
          { value: 'unmapped', label: t('contractImport.mapping.unmapped', { n: SHEET_COLUMNS.length - mapped.length }) },
        ]}
      />
      <div className="min-h-0 flex-1 rounded-control border border-line">
        <Table dinhTieuDe khungClassName="h-full max-h-none">
          <thead>
            <tr>
              <Th tieuDeThe>{t('contractImport.mapping.field')}</Th>
              <Th>{t('contractImport.mapping.column')}</Th>
              <Th>{t('contractImport.mapping.sample')}</Th>
            </tr>
          </thead>
          <tbody>
            {list.map((c) => {
              const at = mapping[c.field];
              const required = REQUIRED.has(c.field as Field);
              return (
                <tr key={c.field} className={required && at === undefined ? 'bg-pill-bad-bg' : ''}>
                  <Td className="font-medium text-ink">
                    {t(c.label)}
                    {required ? <span className="text-bad"> *</span> : null}
                  </Td>
                  <Td className="min-w-[18rem]">
                    <ChonMot
                      aria-label={t('contractImport.mapping.columnFor', { field: t(c.label) })}
                      muc={columns}
                      giaTri={at === undefined ? '' : String(at)}
                      coTheXoa
                      placeholder={t('contractImport.mapping.pick')}
                      onChange={(v) => {
                        const next = { ...mapping };
                        if (v === null || v === '') delete next[c.field as Field];
                        else next[c.field as Field] = Number(v);
                        onMapping(next);
                      }}
                    />
                  </Td>
                  <Td className="max-w-[16rem] truncate text-muted">{sampleOf(data, headerAt, at)}</Td>
                </tr>
              );
            })}
          </tbody>
        </Table>
      </div>
    </div>
  );
}

function ResultStep({ groups }: { groups: GroupResult[] }) {
  const t = useT();
  return (
    <div className="flex min-h-0 flex-1 flex-col gap-3">
      <ResultSummary groups={groups} past={false} />
      <div className="min-h-0 flex-1 rounded-control border border-line">
        <Table dinhTieuDe khungClassName="h-full max-h-none">
          <thead>
            <tr>
              <Th tieuDeThe>{t('contractImport.sheetCol.contractNo')}</Th>
              <Th>{t('contractImport.col.row')}</Th>
              <Th>{t('contractImport.resultTitle')}</Th>
              <Th>{t('contractImport.window.colResultNote')}</Th>
            </tr>
          </thead>
          <tbody>
            {groups.map((g) => (
              <tr key={g.groupKey} className="align-top">
                <Td>
                  {g.contractId ? (
                    <Link className="font-medium text-brand-ink underline underline-offset-2" href={hrefHopDong(g.contractId)}>
                      {g.contractNo ?? t(`contractImport.kind.${g.kind}`)}
                    </Link>
                  ) : (
                    <span className="text-ink">{g.contractNo ?? t(`contractImport.kind.${g.kind}`)}</span>
                  )}
                </Td>
                <Td className="tabular-nums text-muted">{g.rowNos.join(', ')}</Td>
                <Td>
                  <Pill tone={RESULT_TONE[g.status]}>{t(`contractImport.resultStatus.${g.status}`)}</Pill>
                </Td>
                <Td className={resultFailed(g) ? 'text-sm text-bad' : 'text-sm'}>{g.message ?? ''}</Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </div>
    </div>
  );
}

const RESULT_TONE: Record<GroupStatus, 'ok' | 'warn' | 'bad' | 'default'> = {
  created: 'ok',
  updated: 'ok',
  kept: 'default',
  failed: 'bad',
  blocked: 'bad',
};

/** "Cột: lỗi" lines of a row, for the Chi tiết lỗi column and the downloaded file. */
function errorText(t: ReturnType<typeof useT>, issues: Issue[]): string {
  return issues
    .map((i) => {
      const c = i.field ? SHEET_COLUMNS.find((x) => x.field === i.field) : undefined;
      return (c ? `${t(c.label)}: ` : '') + i.message;
    })
    .join('\n');
}

function resultFailed(g: GroupResult | undefined): boolean {
  return !!g && (g.status === 'failed' || g.status === 'blocked');
}

/** Issues of one cell; the row-level ones (field null) belong to the status column. */
function issuesOf(p: PreviewRow | undefined, field: SheetColumn['field'] | null): Issue[] {
  if (!p) return [];
  const own = p.issues.filter((i) => i.field === field);
  if (field === 'contractNo' && p.status === 'duplicate' && p.duplicate) {
    return [...own, { field, level: 'warning', message: '' }];
  }
  return own;
}

function tone(p: PreviewRow | undefined, issues: Issue[]): string {
  if (!p) return '';
  if (p.status === 'skipped') return 'bg-pill-muted-bg text-muted';
  if (issues.some((i) => i.level === 'error')) return 'bg-pill-bad-bg text-pill-bad-fg';
  if (issues.length > 0) return 'bg-pill-warn-bg text-pill-warn-fg';
  return 'bg-pill-ok-bg';
}

function display(c: SheetColumn, v: ImportRow[keyof ImportRow]): string {
  if (v === null || v === undefined || v === '') return '';
  if (c.kind === 'date') return fmtDate(String(v));
  if (c.kind === 'money') return money(Number(v));
  return String(v);
}

function SheetRow({
  row,
  preview: p,
  result,
  selected,
  onSelect,
}: {
  row: ImportRow;
  preview?: PreviewRow;
  result?: GroupResult;
  selected: SheetColumn['field'] | null | undefined;
  onSelect: (c: Cell) => void;
}) {
  const t = useT();
  const rowIssues = issuesOf(p, null);
  const statusTone = resultFailed(result)
    ? 'bg-pill-bad-bg text-pill-bad-fg'
    : result
      ? 'bg-pill-ok-bg'
      : tone(p, p?.status === 'error' ? [...rowIssues, { field: null, level: 'error', message: '' }] : rowIssues);
  const statusText = result
    ? t(`contractImport.resultStatus.${result.status}`)
    : p
      ? t(`contractImport.status.${p.status}`)
      : '';
  const pick = (field: SheetColumn['field'] | null) => ({
    tabIndex: 0,
    'aria-selected': selected === field,
    onClick: () => onSelect({ rowNo: row.rowNo, field }),
    onKeyDown: (e: React.KeyboardEvent) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        onSelect({ rowNo: row.rowNo, field });
      }
    },
  });
  const ring = 'outline outline-2 -outline-offset-2 outline-brand';
  return (
    <tr>
      <Td className={cn('sticky left-0 z-[1] w-12 min-w-12 max-w-12 cursor-pointer bg-surface tabular-nums text-muted', selected === null && ring)} {...pick(null)}>
        {row.rowNo}
      </Td>
      <Td className={cn('sticky left-12 z-[1] min-w-[7rem] cursor-pointer whitespace-nowrap bg-surface font-medium', statusTone, selected === null && ring)} {...pick(null)}>
        {statusText}
      </Td>
      <Td
        className={cn(
          'max-w-[18rem] cursor-pointer truncate whitespace-nowrap',
          resultFailed(result) || p?.issues.some((i) => i.level === 'error') ? 'text-bad' : 'text-muted',
        )}
        {...pick(null)}
      >
        {resultFailed(result) ? result?.message : p ? errorText(t, p.issues).replace(/\n/g, ' · ') : ''}
      </Td>
      {SHEET_COLUMNS.map((c) => {
        const v = row[c.field];
        return (
          <Td
            key={c.field}
            className={cn(
              'max-w-[14rem] cursor-pointer truncate whitespace-nowrap',
              c.kind !== 'text' && c.kind !== 'date' ? 'text-right tabular-nums' : '',
              tone(p, issuesOf(p, c.field)),
              selected === c.field && ring,
            )}
            {...pick(c.field)}
          >
            {display(c, v)}
          </Td>
        );
      })}
    </tr>
  );
}

function ResultSummary({ groups, past }: { groups: GroupResult[]; past: boolean }) {
  const t = useT();
  const n = (s: GroupStatus[]) => groups.filter((g) => s.includes(g.status)).length;
  return (
    <div className="flex flex-wrap items-center gap-2 rounded-control bg-brand-tint px-3 py-2 text-sm">
      <span className="font-medium text-ink">
        {past ? t('contractImport.window.pastResult') : t('contractImport.resultTitle')}
      </span>
      <Pill tone="ok">{t('contractImport.result.created', { n: n(['created', 'updated']) })}</Pill>
      <Pill>{t('contractImport.result.kept', { n: n(['kept']) })}</Pill>
      <Pill tone="bad">{t('contractImport.result.failed', { n: n(['failed', 'blocked']) })}</Pill>
      <span className="text-xs text-muted">{t('contractImport.window.resultHint')}</span>
    </div>
  );
}

function CellPanel({
  cell,
  row,
  preview: p,
  result,
  employees,
  choices,
  duplicateChoice,
  onEdit,
  onChoose,
  onCompare,
  onClose,
}: {
  cell: Cell | null;
  row?: ImportRow;
  preview?: PreviewRow;
  result?: GroupResult;
  employees: { id: string; name: string }[];
  choices: Choices;
  duplicateChoice: (no: string) => DuplicateChoice;
  onEdit: (rowNo: number, field: SheetColumn['field'], value: string | number | null) => void;
  onChoose: (next: Partial<Choices>) => void;
  onCompare: (d: Duplicate) => void;
  onClose: () => void;
}) {
  const t = useT();
  useEffect(() => {
    document.getElementById('import-cell')?.focus();
  }, [cell?.rowNo, cell?.field]);

  if (!cell || !row) {
    return <div className="rounded-control border border-line px-3 py-3 text-sm text-muted">{t('contractImport.window.pickCell')}</div>;
  }
  const column = cell.field ? SHEET_COLUMNS.find((c) => c.field === cell.field) : undefined;
  /* The status cell sums up the row: every problem, each with its column. */
  const issues = p ? (cell.field ? p.issues.filter((i) => i.field === cell.field) : p.issues) : [];
  const columnOf = (f: Issue['field']) => {
    const c = f ? SHEET_COLUMNS.find((x) => x.field === f) : undefined;
    return c ? `${t(c.label)}: ` : '';
  };
  const value = cell.field ? row[cell.field] : null;
  const sellerName = cell.field && SELLER_FIELDS.has(cell.field) && typeof value === 'string' ? value.trim() : '';
  const unmatchedSeller = sellerName && p?.sellers.some((s) => s.name === sellerName && !s.employeeId) ? sellerName : '';

  return (
    <div className="relative grid shrink-0 gap-3 rounded-control border border-line p-3 md:grid-cols-[minmax(0,18rem)_minmax(0,1fr)]">
      <Button size="sm" variant="ghost" className="absolute right-1 top-1" aria-label={t('contractImport.window.closeCell')} onClick={onClose}>
        <X className="h-4 w-4" aria-hidden />
      </Button>
      <div className="space-y-2">
        <p className="text-xs font-semibold text-muted">
          {t('contractImport.window.cellTitle', {
            row: row.rowNo,
            col: column ? t(column.label) : t('contractImport.window.colStatus'),
          })}
        </p>
        {column ? (
          <FormField label={t('contractImport.window.value')} htmlFor="import-cell">
            {column.kind === 'date' ? (
              <NgayInput
                id="import-cell"
                value={typeof value === 'string' ? value : ''}
                onChange={(e) => onEdit(row.rowNo, column.field, e.target.value || null)}
              />
            ) : (
              <input
                id="import-cell"
                className="field"
                inputMode={column.kind === 'text' ? undefined : 'numeric'}
                value={value === null || value === undefined ? '' : String(value)}
                onChange={(e) => {
                  const raw = e.target.value;
                  if (column.kind === 'text') onEdit(row.rowNo, column.field, raw === '' ? null : raw);
                  else {
                    const digits = raw.replace(/[^\d]/g, '');
                    onEdit(row.rowNo, column.field, digits === '' ? null : Number(digits));
                  }
                }}
              />
            )}
          </FormField>
        ) : null}
      </div>

      <div className="min-w-0 space-y-2 text-sm">
        {result ? (
          <p className={resultFailed(result) ? 'text-bad' : 'text-ink'}>
            {t(`contractImport.resultStatus.${result.status}`)}
            {result.message ? ` — ${result.message}` : ''}
            {result.contractId ? (
              <>
                {' · '}
                <Link className="font-medium text-brand-ink underline underline-offset-2" href={hrefHopDong(result.contractId)}>
                  {result.contractNo ?? t('contractImport.window.openContract')}
                </Link>
              </>
            ) : null}
          </p>
        ) : null}
        {issues.length === 0 && !result ? (
          <p className="text-ok">{p?.status === 'skipped' ? '' : t('contractImport.window.cellOk')}</p>
        ) : null}
        {issues.map((i) => (
          <p key={`${i.field}-${i.message}`} className={i.level === 'error' ? 'text-bad' : 'text-warn'}>
            {cell.field ? '' : columnOf(i.field)}
            {i.message}
          </p>
        ))}

        {unmatchedSeller ? (
          <FormField label={t('contractImport.sellerFor', { name: unmatchedSeller })} htmlFor="import-seller">
            <ChonMot
              id="import-seller"
              muc={employees.map((e) => ({ giaTri: e.id, nhan: e.name }))}
              giaTri={choices.sellers[unmatchedSeller] ?? ''}
              coTheXoa
              placeholder={t('contractImport.sellerPick')}
              onChange={(v) => {
                const next = { ...choices.sellers };
                if (v) next[unmatchedSeller] = v;
                else delete next[unmatchedSeller];
                onChoose({ sellers: next });
              }}
            />
          </FormField>
        ) : null}

        {cell.field === 'phone' && p?.customerOptions && p.customerOptions.length > 0 ? (
          <FormField label={t('contractImport.window.customerPick')} htmlFor="import-customer">
            <select
              id="import-customer"
              className="field"
              value={choices.customers[String(row.rowNo)] ?? 'new'}
              onChange={(e) => onChoose({ customers: { ...choices.customers, [String(row.rowNo)]: e.target.value } })}
            >
              <option value="new">{t('contractImport.window.customerNew', { name: row.fullName ?? '' })}</option>
              {p.customerOptions.map((k) => (
                <option key={k.id} value={k.id}>
                  {t('contractImport.window.customerUse', { name: k.name, code: k.code ?? '' })}
                </option>
              ))}
            </select>
          </FormField>
        ) : null}

        {cell.field === 'idNumber' && p?.idMatch ? (
          <div className="space-y-1">
            <p className="font-medium text-ink">
              {t('contractImport.window.idMatch', {
                code: p.idMatch.customer.code ?? '',
                name: p.idMatch.customer.name,
                phone: p.idMatch.customer.phone ?? '',
              })}
            </p>
            {p.idMatch.packages.length === 0 ? (
              <p className="text-muted">{t('contractImport.window.idMatchNone')}</p>
            ) : (
              <ul className="space-y-0.5 text-xs">
                {p.idMatch.packages.map((g) => (
                  <li key={g.membershipNo} className="tabular-nums">
                    {g.name} · {t(`membership.status.${g.status}`)}
                    {g.validFrom ? ` · ${fmtDate(g.validFrom)} – ${g.validUntil ? fmtDate(g.validUntil) : '…'}` : ''}
                    {g.contractNo ? ` · ${g.contractNo}` : ''}
                  </li>
                ))}
              </ul>
            )}
          </div>
        ) : null}

        {p?.duplicate && (cell.field === 'contractNo' || cell.field === null) ? (
          <div className="flex flex-wrap items-center gap-2">
            <span>{t('contractImport.window.duplicate', { no: p.duplicate.contractNo })}</span>
            <Button size="sm" variant="ghost" onClick={() => onCompare(p.duplicate!)}>
              {t('contractImport.compare')}
            </Button>
            <span className="text-xs text-muted">
              {duplicateChoice(p.duplicate.contractNo) === 'file'
                ? t('contractImport.choiceFile')
                : t('contractImport.choiceSystem')}
            </span>
          </div>
        ) : null}
      </div>
    </div>
  );
}
