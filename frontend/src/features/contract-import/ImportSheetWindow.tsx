'use client';

import { useEffect, useMemo, useRef, useState } from 'react';
import Link from 'next/link';
import { Upload } from 'lucide-react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Button,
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
import { hrefHopDong } from '@/features/hop-dong/duongDan';
import { contractImportApi } from './api';
import { SELLER_FIELDS, SHEET_COLUMNS, type SheetColumn } from './columns';
import type {
  Choices,
  CommitResult,
  Duplicate,
  GroupResult,
  GroupStatus,
  ImportRow,
  Issue,
  PreviewRow,
} from './types';

/* 16/12/2026: the import window. The workbook opens like the sheet itself: every cell green when it is fine,
   red when the import refuses it, amber when it needs a look, grey for rows the import skips. Clicking a cell
   shows why and lets the person importing fix it right here; every change is checked again on the server
   (debounced). "Nhập" writes what is green; the result stays in the window (and in the history), and failed
   rows can be fixed and imported again — rows already imported come back as duplicates and are kept. */

type Filter = 'all' | 'error' | 'warning' | 'skipped';
type Cell = { rowNo: number; field: SheetColumn['field'] | null };

const EMPTY_CHOICES: Choices = { sellers: {}, customers: {}, duplicates: {} };

export interface ImportSheetWindowProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  fileName: string;
  rows: ImportRow[];
  branchId: string;
  /** Reopened from the history: what that import did, group by group. */
  pastGroups?: GroupResult[];
}

export function ImportSheetWindow({ open, onOpenChange, fileName, rows: initial, branchId: initialBranch, pastGroups }: ImportSheetWindowProps) {
  const t = useT();
  const qc = useQueryClient();
  const { options } = useLocationScope();
  const [rows, setRows] = useState(initial);
  const [branchId, setBranchId] = useState(initialBranch);
  const [choices, setChoices] = useState<Choices>(EMPTY_CHOICES);
  const [version, setVersion] = useState(0);
  const [edited, setEdited] = useState(false);
  const [selected, setSelected] = useState<Cell | null>(null);
  const [filter, setFilter] = useState<Filter>('all');
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(100);
  const [compare, setCompare] = useState<Duplicate | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [result, setResult] = useState<CommitResult | null>(null);
  const grid = useRef<HTMLDivElement>(null);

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
    enabled: open && !!branchId,
    placeholderData: keepPreviousData,
    staleTime: Infinity,
    retry: false,
  });
  const preview = check.data;
  const checking = check.isFetching || version !== checkVersion;

  const byRow = useMemo(() => new Map((preview?.rows ?? []).map((r) => [r.rowNo, r])), [preview]);
  const groups = result?.groups ?? pastGroups;
  const resultByRow = useMemo(() => {
    const m = new Map<number, GroupResult>();
    (groups ?? []).forEach((g) => g.rowNos.forEach((n) => m.set(n, g)));
    return m;
  }, [groups]);

  const shown = useMemo(
    () =>
      rows.filter((r) => {
        const p = byRow.get(r.rowNo);
        if (filter === 'all' || !p) return filter === 'all';
        if (filter === 'error') return p.status === 'error' || resultFailed(resultByRow.get(r.rowNo));
        if (filter === 'skipped') return p.status === 'skipped';
        return p.status !== 'skipped' && p.issues.some((i) => i.level === 'warning');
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

  /* Contracts / orders the import will write: every ready group, and each duplicate whose file version was ticked. */
  const toWrite = useMemo(() => {
    const keys = new Set<string>();
    (preview?.rows ?? []).forEach((r) => {
      if (r.status === 'ready' && r.groupKey) keys.add(r.groupKey);
      if (r.status === 'duplicate' && r.contractNo && choices.duplicates[r.contractNo] === 'file') {
        keys.add(r.groupKey ?? r.contractNo);
      }
    });
    return keys.size;
  }, [preview, choices]);

  const commit = useMutation({
    mutationFn: () => contractImportApi.commit({ branchId, rows, fileName, ...choices }),
    onSuccess: (r) => {
      setConfirming(false);
      setResult(r);
      setEdited(false);
      setVersion((v) => v + 1);
      qc.invalidateQueries({ queryKey: ['hop-dong'] });
      qc.invalidateQueries({ queryKey: ['contract-import', 'batches'] });
      toast.ok(t('contractImport.done', { created: r.created, failed: r.failed }));
    },
    onError: () => setConfirming(false),
  });

  function edit(rowNo: number, field: SheetColumn['field'], value: string | number | null) {
    setRows((cur) => cur.map((r) => (r.rowNo === rowNo ? { ...r, [field]: value } : r)));
    setEdited(true);
    setVersion((v) => v + 1);
  }

  function choose(next: Partial<Choices>, recheck = true) {
    setChoices((cur) => ({ ...cur, ...next }));
    if (recheck) setVersion((v) => v + 1);
  }

  const checkError = check.error instanceof ApiError ? check.error.message : check.error ? t('contractImport.readError') : null;
  const commitError = commit.error instanceof ApiError ? commit.error.message : null;
  const selectedRow = selected ? rows.find((r) => r.rowNo === selected.rowNo) : undefined;

  return (
    <HopThoai
      open={open}
      onOpenChange={onOpenChange}
      size="full"
      chuaLuu={edited}
      title={t('contractImport.window.title', { file: fileName })}
      description={t('contractImport.window.hint')}
    >
      <div className="flex h-full min-h-0 flex-col gap-3">
        <div className="flex flex-wrap items-center gap-2">
          <select
            aria-label={t('chung.cauLacBo')}
            className="field w-auto"
            value={branchId}
            disabled={!!result}
            onChange={(e) => {
              setBranchId(e.target.value);
              setVersion((v) => v + 1);
            }}
          >
            {options.map((o) => (
              <option key={o.id} value={o.id}>
                {o.name}
              </option>
            ))}
          </select>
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
          <Button disabled={toWrite === 0 || checking || commit.isPending} onClick={() => setConfirming(true)}>
            <Upload className="h-4 w-4" aria-hidden />
            {t('contractImport.import', { n: toWrite })}
          </Button>
        </div>

        {result || pastGroups ? <ResultSummary groups={groups ?? []} past={!result} /> : null}
        {checkError || commitError ? (
          <p role="alert" className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
            {checkError ?? commitError}
          </p>
        ) : null}

        <div ref={grid} className="min-h-0 flex-1 rounded-control border border-line">
          <Table dinhTieuDe theTrenDienThoai={false} khungClassName="h-full max-h-none" className="w-max text-xs">
            <thead>
              <tr>
                <Th className="left-0 !z-[3] w-12 min-w-12 max-w-12">{t('contractImport.col.row')}</Th>
                <Th className="left-12 !z-[3]">{t('contractImport.window.colStatus')}</Th>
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

        <CellPanel
          cell={selected}
          row={selectedRow}
          preview={selected ? byRow.get(selected.rowNo) : undefined}
          result={selected ? resultByRow.get(selected.rowNo) : undefined}
          employees={preview?.employees ?? []}
          choices={choices}
          onEdit={edit}
          onChoose={choose}
          onCompare={setCompare}
        />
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
              value={choices.duplicates[compare.contractNo] ?? 'system'}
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
        confirmLabel={t('contractImport.import', { n: toWrite })}
        pending={commit.isPending}
        onConfirm={() => commit.mutate()}
      />
    </HopThoai>
  );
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
  onEdit,
  onChoose,
  onCompare,
}: {
  cell: Cell | null;
  row?: ImportRow;
  preview?: PreviewRow;
  result?: GroupResult;
  employees: { id: string; name: string }[];
  choices: Choices;
  onEdit: (rowNo: number, field: SheetColumn['field'], value: string | number | null) => void;
  onChoose: (next: Partial<Choices>) => void;
  onCompare: (d: Duplicate) => void;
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
    <div className="grid gap-3 rounded-control border border-line p-3 md:grid-cols-[minmax(0,18rem)_minmax(0,1fr)]">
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

        {p?.duplicate && (cell.field === 'contractNo' || cell.field === null) ? (
          <div className="flex flex-wrap items-center gap-2">
            <span>{t('contractImport.window.duplicate', { no: p.duplicate.contractNo })}</span>
            <Button size="sm" variant="ghost" onClick={() => onCompare(p.duplicate!)}>
              {t('contractImport.compare')}
            </Button>
            <span className="text-xs text-muted">
              {choices.duplicates[p.duplicate.contractNo] === 'file'
                ? t('contractImport.choiceFile')
                : t('contractImport.choiceSystem')}
            </span>
          </div>
        ) : null}
      </div>
    </div>
  );
}
