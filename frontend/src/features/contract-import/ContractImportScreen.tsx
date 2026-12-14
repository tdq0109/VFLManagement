'use client';

import { useMemo, useState } from 'react';
import { FileSpreadsheet } from 'lucide-react';
import { useMutation } from '@tanstack/react-query';
import { Button, Card, HopThoai, NhomChon, Pagination, Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { contractImportApi } from './api';
import { SheetFormatError, readSalesSheet } from './readSheet';
import type { Duplicate, PreviewRow, RowStatus } from './types';

/* Contract import from the "DOANH SỐ" sheet, wave 1 (membership and PT contracts).
     1. pick the club and the workbook; the browser reads the sheet and the server checks every row
     2. review: ready / duplicate (compare with the contract already in the system) / error / skipped
   Writing the contracts is the next step of this screen; this version only checks. */

type Filter = 'all' | RowStatus;

const STATUS_TONE: Record<RowStatus, 'ok' | 'warn' | 'bad' | 'default'> = {
  ready: 'ok',
  duplicate: 'warn',
  error: 'bad',
  skipped: 'default',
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

  const check = useMutation({
    mutationFn: async () => {
      setReadError(null);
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
      return contractImportApi.preview(branchId, rows);
    },
    onSuccess: () => {
      setFilter('all');
      setPage(1);
    },
  });

  const preview = check.data;
  const shown = useMemo(
    () => (preview?.rows ?? []).filter((r) => filter === 'all' || r.status === filter),
    [preview, filter],
  );
  const pageCount = Math.max(1, Math.ceil(shown.length / size));
  const pageRows = shown.slice((page - 1) * size, page * size);
  const serverError = check.error instanceof ApiError ? check.error.message : null;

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

      {preview ? (
        <>
          <div className="flex flex-wrap gap-2" aria-label={t('contractImport.summary')}>
            <Pill tone="ok">{t('contractImport.count.ready', { n: preview.ready })}</Pill>
            <Pill tone="warn">{t('contractImport.count.duplicate', { n: preview.duplicates })}</Pill>
            <Pill tone="bad">{t('contractImport.count.error', { n: preview.errors })}</Pill>
            <Pill>{t('contractImport.count.skipped', { n: preview.skipped })}</Pill>
          </div>
          <p className="rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
            {t('contractImport.checkOnly')}
          </p>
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
                  <ImportRowView key={r.rowNo} row={r} onCompare={setCompare} />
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
        ) : null}
      </HopThoai>
    </div>
  );
}

function ImportRowView({ row: r, onCompare }: { row: PreviewRow; onCompare: (d: Duplicate) => void }) {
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
      </Td>
    </tr>
  );
}
