'use client';

import { useMemo, useState } from 'react';
import Link from 'next/link';
import { FileSpreadsheet, Upload } from 'lucide-react';
import { useMutation } from '@tanstack/react-query';
import {
  Button,
  Card,
  ChonMot,
  ConfirmDialog,
  HopThoai,
  NhomChon,
  Pagination,
  Pill,
  Table,
  Td,
  Th,
  toast,
} from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { hrefHopDong } from '@/features/hop-dong/duongDan';
import { contractImportApi } from './api';
import { PackageChangeDialog, changeSummary } from './PackageChangeDialog';
import { SheetFormatError, readSalesSheet } from './readSheet';
import type {
  CommitResult,
  Duplicate,
  DuplicateChoice,
  GroupStatus,
  ImportRow,
  PreviewRow,
  RowAction,
  RowStatus,
} from './types';

/* Contract import from the "DOANH SỐ" sheet, wave 1 (membership and PT contracts).
     1. pick the club and the workbook; the browser reads the sheet and the server checks every row
     2. review: ready / duplicate (compare with the contract already in the system) / error / skipped;
        pick an employee for seller names that did not match, and the version to keep for each duplicate
     3. import: the server checks again and writes one contract per group, then lists what happened */

type Filter = 'all' | RowStatus;

const STATUS_TONE: Record<RowStatus, 'ok' | 'warn' | 'bad' | 'default'> = {
  ready: 'ok',
  duplicate: 'warn',
  error: 'bad',
  skipped: 'default',
};

const RESULT_TONE: Record<GroupStatus, 'ok' | 'warn' | 'bad' | 'default'> = {
  created: 'ok',
  updated: 'ok',
  kept: 'default',
  failed: 'bad',
  blocked: 'bad',
};

export function ContractImportScreen() {
  const t = useT();
  const { current, options } = useLocationScope();
  const [branchId, setBranchId] = useState(current !== ALL_LOCATIONS ? current : (options[0]?.id ?? ''));
  const [file, setFile] = useState<File | null>(null);
  const [readError, setReadError] = useState<string | null>(null);
  const [filter, setFilter] = useState<Filter>('all');
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [compare, setCompare] = useState<Duplicate | null>(null);
  const [rows, setRows] = useState<ImportRow[]>([]);
  const [sellers, setSellers] = useState<Record<string, string>>({});
  const [choices, setChoices] = useState<Record<string, DuplicateChoice>>({});
  const [actions, setActions] = useState<Record<string, RowAction>>({});
  const [editing, setEditing] = useState<PreviewRow | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [result, setResult] = useState<CommitResult | null>(null);

  const check = useMutation({
    mutationFn: async () => {
      setReadError(null);
      setResult(null);
      let rows;
      try {
        rows = await readSalesSheet(file!);
      } catch (e) {
        const msg = e instanceof SheetFormatError
          ? t('contractImport.sheetError', { detail: e.message })
          : t('contractImport.readError');
        setReadError(msg);
        throw e;
      }
      if (rows.length === 0) {
        setReadError(t('contractImport.noRows'));
        throw new Error('empty');
      }
      setRows(rows);
      return contractImportApi.preview(branchId, rows);
    },
    onSuccess: () => {
      setFilter('all');
      setPage(1);
      setSellers({});
      setChoices({});
      setActions({});
    },
  });

  const commit = useMutation({
    mutationFn: () =>
      contractImportApi.commit({ branchId: check.data!.branchId, rows, sellers, duplicates: choices, actions }),
    onSuccess: (r) => {
      setConfirming(false);
      setResult(r);
      toast.ok(t('contractImport.done', { created: r.created, failed: r.failed }));
    },
    onError: () => setConfirming(false),
  });

  const preview = check.data;
  const shown = useMemo(
    () => (preview?.rows ?? []).filter((r) => filter === 'all' || r.status === filter),
    [preview, filter],
  );
  const pageCount = Math.max(1, Math.ceil(shown.length / size));
  const pageRows = shown.slice((page - 1) * size, page * size);
  const serverError =
    check.error instanceof ApiError
      ? check.error.message
      : commit.error instanceof ApiError
        ? commit.error.message
        : null;

  /* Seller names the check could not match, once each, on the rows that will be written. */
  const unmatched = useMemo(() => {
    const names = new Set<string>();
    (preview?.rows ?? [])
      .filter((r) => r.status === 'ready' || r.status === 'duplicate')
      .forEach((r) => r.sellers.forEach((x) => !x.employeeId && names.add(x.name)));
    return [...names].sort((a, b) => a.localeCompare(b, 'vi'));
  }, [preview]);
  const employeeItems = useMemo(
    () => (preview?.employees ?? []).map((e) => ({ giaTri: e.id, nhan: e.name })),
    [preview],
  );

  /* Contracts that the import will write: every ready group, and each duplicate whose file version was ticked. */
  const toWrite = useMemo(() => {
    const keys = new Set<string>();
    (preview?.rows ?? []).forEach((r) => {
      if (r.status === 'ready' && r.groupKey) keys.add(r.groupKey);
      if (r.status === 'duplicate' && r.contractNo && choices[r.contractNo] === 'file') keys.add(r.groupKey ?? r.contractNo);
    });
    return keys.size;
  }, [preview, choices]);

  return (
    <div className="space-y-4">
      <Card className="space-y-3 p-4">
        <div className="grid gap-3 sm:grid-cols-[minmax(0,14rem)_minmax(0,1fr)_auto] sm:items-end">
          <label className="space-y-1 text-sm" htmlFor="import-club">
            <span className="font-medium text-ink">{t('chung.cauLacBo')}</span>
            <select
              id="import-club"
              className="field"
              value={branchId}
              onChange={(e) => setBranchId(e.target.value)}
            >
              {options.map((o) => (
                <option key={o.id} value={o.id}>
                  {o.name}
                </option>
              ))}
            </select>
          </label>
          <label className="space-y-1 text-sm" htmlFor="import-file">
            <span className="font-medium text-ink">{t('contractImport.file')}</span>
            <input
              id="import-file"
              type="file"
              accept=".xlsx"
              className="field py-2"
              onChange={(e) => setFile(e.target.files?.[0] ?? null)}
            />
          </label>
          <Button disabled={!file || !branchId || check.isPending} onClick={() => check.mutate()}>
            <FileSpreadsheet className="h-4 w-4" aria-hidden />
            {check.isPending ? t('contractImport.checking') : t('contractImport.check')}
          </Button>
        </div>
        <p className="text-xs text-muted">{t('contractImport.hint')}</p>
        {readError || serverError ? (
          <p role="alert" className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
            {readError ?? serverError}
          </p>
        ) : null}
      </Card>

      {result ? <ResultView result={result} /> : null}

      {preview && !result ? (
        <>
          <div className="flex flex-wrap gap-2" aria-label={t('contractImport.summary')}>
            <Pill tone="ok">{t('contractImport.count.ready', { n: preview.ready })}</Pill>
            <Pill tone="warn">{t('contractImport.count.duplicate', { n: preview.duplicates })}</Pill>
            <Pill tone="bad">{t('contractImport.count.error', { n: preview.errors })}</Pill>
            <Pill>{t('contractImport.count.skipped', { n: preview.skipped })}</Pill>
          </div>
          {unmatched.length > 0 ? (
            <Card className="space-y-3 p-4">
              <div>
                <h2 className="text-sm font-semibold text-ink">{t('contractImport.sellersTitle')}</h2>
                <p className="text-xs text-muted">{t('contractImport.sellersHint')}</p>
              </div>
              <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
                {unmatched.map((name) => (
                  <label key={name} className="space-y-1 text-sm">
                    <span className="font-medium text-ink">{name}</span>
                    <ChonMot
                      aria-label={t('contractImport.sellerFor', { name })}
                      muc={employeeItems}
                      giaTri={sellers[name] ?? ''}
                      coTheXoa
                      placeholder={t('contractImport.sellerPick')}
                      onChange={(v) =>
                        setSellers((cur) => {
                          const next = { ...cur };
                          if (v) next[name] = v;
                          else delete next[name];
                          return next;
                        })
                      }
                    />
                  </label>
                ))}
              </div>
            </Card>
          ) : null}
          <div className="flex flex-wrap items-center gap-3">
            <Button disabled={toWrite === 0 || commit.isPending} onClick={() => setConfirming(true)}>
              <Upload className="h-4 w-4" aria-hidden />
              {t('contractImport.import', { n: toWrite })}
            </Button>
            <span className="text-xs text-muted">{t('contractImport.importHint')}</span>
          </div>
          <NhomChon
            aria-label={t('contractImport.filter')}
            value={filter}
            onChange={(v) => {
              setFilter(v);
              setPage(1);
            }}
            options={[
              { value: 'all', label: t('contractImport.filterAll') },
              { value: 'ready', label: t('contractImport.status.ready') },
              { value: 'duplicate', label: t('contractImport.status.duplicate') },
              { value: 'error', label: t('contractImport.status.error') },
              { value: 'skipped', label: t('contractImport.status.skipped') },
            ]}
          />
          <Card className="p-0">
            <Table>
              <thead>
                <tr>
                  <Th>{t('contractImport.col.row')}</Th>
                  <Th tieuDeThe>{t('contractImport.col.customer')}</Th>
                  <Th>{t('contractImport.col.contract')}</Th>
                  <Th>{t('contractImport.col.product')}</Th>
                  <Th>{t('contractImport.col.sellers')}</Th>
                  <Th>{t('contractImport.col.status')}</Th>
                  <Th>{t('contractImport.col.notes')}</Th>
                </tr>
              </thead>
              <tbody>
                {pageRows.map((r) => (
                  <ImportRowView
                    key={r.rowNo}
                    row={r}
                    choice={r.contractNo ? choices[r.contractNo] : undefined}
                    action={actions[String(r.rowNo)]}
                    onCompare={setCompare}
                    onChange={setEditing}
                  />
                ))}
              </tbody>
            </Table>
          </Card>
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
          />
        </>
      ) : null}

      <HopThoai
        open={!!compare}
        onOpenChange={(open) => !open && setCompare(null)}
        title={t('contractImport.compareTitle', { no: compare?.contractNo ?? '' })}
        description={t('contractImport.compareHint')}
      >
        {compare ? (
          <div className="space-y-3">
            <Table>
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
              value={choices[compare.contractNo] ?? 'system'}
              onChange={(v) => setChoices((cur) => ({ ...cur, [compare.contractNo]: v }))}
              options={[
                { value: 'system', label: t('contractImport.choiceSystem') },
                { value: 'file', label: t('contractImport.choiceFile') },
              ]}
            />
            <p className="text-xs text-muted">{t('contractImport.choiceHint')}</p>
          </div>
        ) : null}
      </HopThoai>

      {editing ? (
        <PackageChangeDialog
          row={editing}
          action={actions[String(editing.rowNo)]}
          products={preview?.upgradeProducts ?? []}
          onSave={(a) => setActions((cur) => ({ ...cur, [String(editing.rowNo)]: a }))}
          onClose={() => setEditing(null)}
        />
      ) : null}

      <ConfirmDialog
        open={confirming}
        onOpenChange={setConfirming}
        title={t('contractImport.confirmTitle', { n: toWrite })}
        description={t('contractImport.confirmHint')}
        confirmLabel={t('contractImport.import', { n: toWrite })}
        pending={commit.isPending}
        onConfirm={() => commit.mutate()}
      />
    </div>
  );
}

function ResultView({ result }: { result: CommitResult }) {
  const t = useT();
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap gap-2" aria-label={t('contractImport.resultTitle')}>
        <Pill tone="ok">{t('contractImport.result.created', { n: result.created })}</Pill>
        <Pill tone="ok">{t('contractImport.result.updated', { n: result.updated })}</Pill>
        <Pill>{t('contractImport.result.kept', { n: result.kept })}</Pill>
        <Pill tone="bad">{t('contractImport.result.failed', { n: result.failed })}</Pill>
      </div>
      <Card className="p-0">
        <Table>
          <thead>
            <tr>
              <Th tieuDeThe>{t('contractImport.col.contract')}</Th>
              <Th>{t('contractImport.col.rows')}</Th>
              <Th>{t('contractImport.col.status')}</Th>
              <Th>{t('contractImport.col.notes')}</Th>
            </tr>
          </thead>
          <tbody>
            {result.groups.map((g) => (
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
                <Td className={g.status === 'failed' || g.status === 'blocked' ? 'text-sm text-bad' : 'text-sm'}>
                  {g.message ?? ''}
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </Card>
    </div>
  );
}

function ImportRowView({
  row: r,
  choice,
  action,
  onCompare,
  onChange,
}: {
  row: PreviewRow;
  choice?: DuplicateChoice;
  action?: RowAction;
  onCompare: (d: Duplicate) => void;
  onChange: (r: PreviewRow) => void;
}) {
  const t = useT();
  return (
    <tr className="align-top">
      <Td className="tabular-nums text-muted">{r.rowNo}</Td>
      <Td>
        <div className="font-medium text-ink">{r.customer?.name ?? '—'}</div>
        <div className="text-xs text-muted">
          {r.customer?.phone}
          {r.customer?.isNew ? ` · ${t('contractImport.newCustomer')}` : r.customer?.code ? ` · ${r.customer.code}` : ''}
        </div>
      </Td>
      <Td>
        <div className="text-ink">{r.contractNo ?? '—'}</div>
        <div className="text-xs text-muted">{t(`contractImport.kind.${r.kind}`)}</div>
      </Td>
      <Td>
        <div className="text-ink">{r.product?.name ?? '—'}</div>
        {r.product ? <div className="text-xs text-muted">{money(r.product.listPrice)}</div> : null}
      </Td>
      <Td className="text-sm">
        {r.sellers.length === 0
          ? '—'
          : r.sellers.map((s) => (
              <div key={`${s.role}-${s.name}`} className={s.employeeId ? 'text-ink' : 'text-bad'}>
                {s.employeeName ?? s.name}
              </div>
            ))}
      </Td>
      <Td>
        <Pill tone={STATUS_TONE[r.status]}>{t(`contractImport.status.${r.status}`)}</Pill>
        {r.duplicate ? (
          <div className="mt-1">
            <Button size="sm" variant="ghost" onClick={() => onCompare(r.duplicate!)}>
              {t('contractImport.compare')}
            </Button>
            <div className="text-xs text-muted">
              {choice === 'file' ? t('contractImport.choiceFile') : t('contractImport.choiceSystem')}
            </div>
          </div>
        ) : null}
      </Td>
      <Td className="text-sm">
        {r.errors.map((e) => (
          <div key={e} className="text-bad">
            {e}
          </div>
        ))}
        {r.warnings.map((w) => (
          <div key={w} className="text-muted">
            {w}
          </div>
        ))}
        {r.change && r.status === 'ready' ? (
          <div className="mt-1 flex flex-wrap items-center gap-2">
            <span className="font-medium text-ink">{changeSummary(t, r, action)}</span>
            <Button size="sm" variant="ghost" onClick={() => onChange(r)}>
              {r.change === 'freeze' && r.kind !== 'fee' ? t('contractImport.change.editDates') : t('contractImport.change.edit')}
            </Button>
          </div>
        ) : null}
      </Td>
    </tr>
  );
}
