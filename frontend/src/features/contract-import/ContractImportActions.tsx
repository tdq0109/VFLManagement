'use client';

import { useRef, useState } from 'react';
import { FileSpreadsheet, History } from 'lucide-react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Button, Drawer, Pagination, QueryState, Table, Td, Th, toast } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenBatKy } from '@/lib/auth/capabilities';
import { fmtDateTime } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { contractImportApi } from './api';
import { ImportSheetWindow } from './ImportSheetWindow';
import { SheetFormatError, readSalesSheet } from './readSheet';
import type { GroupResult, ImportRow } from './types';

/* 16/12/2026: the contract import lives on the Contracts screen as two buttons — "Nhập từ Excel" (pick the
   workbook, then the import window opens on it) and "Lịch sử nhập" (past imports; one reopens in the window
   with its result, to fix and import the failed rows again). Shown to whoever may create contracts. */

interface Opened {
  key: number;
  fileName: string;
  rows: ImportRow[];
  branchId: string;
  pastGroups?: GroupResult[];
}

export function ContractImportActions() {
  const t = useT();
  const user = useSession();
  const { current, options } = useLocationScope();
  const file = useRef<HTMLInputElement>(null);
  const [opened, setOpened] = useState<Opened | null>(null);
  const [history, setHistory] = useState(false);
  const [reading, setReading] = useState(false);

  if (!['CONTRACT_CREATE', 'ORDER_CREATE', 'SALES_WRITE'].some((c) => coQuyenBatKy(user, c))) return null;
  const branchId = current !== ALL_LOCATIONS ? current : (options[0]?.id ?? '');

  async function read(f: File) {
    setReading(true);
    try {
      const rows = await readSalesSheet(f);
      if (rows.length === 0) toast.error(t('contractImport.noRows'));
      else setOpened({ key: Date.now(), fileName: f.name, rows, branchId });
    } catch (e) {
      toast.error(
        e instanceof SheetFormatError ? t('contractImport.sheetError', { detail: e.message }) : t('contractImport.readError'),
      );
    } finally {
      setReading(false);
    }
  }

  return (
    <>
      <div className="flex flex-wrap items-center gap-2">
        <Button size="sm" variant="ghost" disabled={reading || !branchId} onClick={() => file.current?.click()}>
          <FileSpreadsheet className="h-4 w-4" aria-hidden />
          {reading ? t('contractImport.checking') : t('contractImport.button')}
        </Button>
        <Button size="sm" variant="ghost" disabled={!branchId} onClick={() => setHistory(true)}>
          <History className="h-4 w-4" aria-hidden />
          {t('contractImport.history.button')}
        </Button>
        <input
          ref={file}
          type="file"
          accept=".xlsx"
          className="hidden"
          aria-label={t('contractImport.file')}
          onChange={(e) => {
            const f = e.target.files?.[0];
            e.target.value = '';
            if (f) void read(f);
          }}
        />
      </div>

      {opened ? (
        <ImportSheetWindow
          key={opened.key}
          open
          onOpenChange={(o) => !o && setOpened(null)}
          fileName={opened.fileName}
          rows={opened.rows}
          branchId={opened.branchId}
          pastGroups={opened.pastGroups}
        />
      ) : null}

      <HistoryDrawer
        open={history}
        onOpenChange={setHistory}
        branchId={branchId}
        onReopen={(o) => {
          setHistory(false);
          setOpened(o);
        }}
      />
    </>
  );
}

function HistoryDrawer({
  open,
  onOpenChange,
  branchId,
  onReopen,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  branchId: string;
  onReopen: (o: Opened) => void;
}) {
  const t = useT();
  const reportError = useBaoLoiGhi();
  const { options } = useLocationScope();
  const [club, setClub] = useState(branchId);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const list = useQuery({
    queryKey: keys.contractImport.batches(club, page, size),
    queryFn: () => contractImportApi.batches(club, page, size),
    enabled: open && !!club,
  });
  const reopen = useMutation({
    mutationFn: (id: string) => contractImportApi.batch(id),
    onSuccess: (b) =>
      onReopen({
        key: Date.now(),
        fileName: b.summary.fileName || t('contractImport.history.noFile'),
        rows: b.rows,
        branchId: b.summary.locationId,
        pastGroups: b.groups,
      }),
    onError: reportError,
  });

  return (
    <Drawer open={open} onOpenChange={onOpenChange} size="xl" title={t('contractImport.history.title')}>
      <div className="space-y-3">
        <select
          aria-label={t('chung.cauLacBo')}
          className="field w-auto"
          value={club}
          onChange={(e) => {
            setClub(e.target.value);
            setPage(1);
          }}
        >
          {options.map((o) => (
            <option key={o.id} value={o.id}>
              {o.name}
            </option>
          ))}
        </select>
        <QueryState
          kieu="bang"
          isLoading={list.isLoading}
          isError={list.isError}
          error={list.error}
          isEmpty={list.data !== undefined && list.data.items.length === 0}
          onRetry={() => list.refetch()}
          emptyText={t('contractImport.history.empty')}
        >
          {list.data ? (
            <>
              <Table>
                <thead>
                  <tr>
                    <Th tieuDeThe>{t('contractImport.history.at')}</Th>
                    <Th>{t('contractImport.history.file')}</Th>
                    <Th>{t('contractImport.history.by')}</Th>
                    <Th align="right">{t('contractImport.history.rows')}</Th>
                    <Th>{t('contractImport.resultTitle')}</Th>
                    <Th>
                      <span className="sr-only">{t('contractImport.history.open')}</span>
                    </Th>
                  </tr>
                </thead>
                <tbody>
                  {list.data.items.map((b) => (
                    <tr key={b.id}>
                      <Td className="whitespace-nowrap">{fmtDateTime(b.createdAt)}</Td>
                      <Td className="max-w-[14rem] truncate">{b.fileName || t('contractImport.history.noFile')}</Td>
                      <Td>{b.createdBy}</Td>
                      <Td className="text-right tabular-nums">{b.totalRows}</Td>
                      <Td className="text-sm">
                        <span className="text-ok">{t('contractImport.result.created', { n: b.created + b.updated })}</span>
                        {' · '}
                        <span className="text-muted">{t('contractImport.result.kept', { n: b.kept })}</span>
                        {' · '}
                        <span className={b.failed > 0 ? 'text-bad' : 'text-muted'}>
                          {t('contractImport.result.failed', { n: b.failed })}
                        </span>
                      </Td>
                      <Td>
                        <Button size="sm" variant="ghost" disabled={reopen.isPending} onClick={() => reopen.mutate(b.id)}>
                          {t('contractImport.history.open')}
                        </Button>
                      </Td>
                    </tr>
                  ))}
                </tbody>
              </Table>
              <Pagination
                page={page}
                pageCount={Math.max(1, list.data.totalPages)}
                onPageChange={setPage}
                tongSo={list.data.total}
                kichThuoc={size}
                onKichThuoc={(k) => {
                  setSize(k);
                  setPage(1);
                }}
              />
            </>
          ) : null}
        </QueryState>
      </div>
    </Drawer>
  );
}
