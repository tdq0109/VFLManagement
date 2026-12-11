'use client';

import { useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { CalendarPlus } from 'lucide-react';
import {
  Button,
  ConfirmDialog,
  Drawer,
  FormField,
  MultiSelect,
  NhomChon,
  Pagination,
  Pill,
  QueryState,
  Table,
  Td,
  Th,
} from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { clbApi } from '@/features/clb/clb';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { keys } from '@/lib/query/keys';
import { useBulkExtensionPreview, useBulkExtensions, usePackageSettings } from '../hooks/useMembershipQueries';
import { useRevertBulkExtension, useRunBulkExtension } from '../hooks/useMembershipMutations';
import type { BulkExtension, BulkExtensionKind } from '../types';

const KINDS: readonly BulkExtensionKind[] = ['all', 'membership', 'pt_package'];
const MAX_DAYS = 366;

/** Bulk extension (bug log #40): holidays, club closed for repairs... — the button shows for admins only. */
export function BulkExtensionButton({ scope }: { scope: object }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const settings = usePackageSettings(scope);
  if (!settings.data?.duocSua) return null;
  return (
    <>
      <Button size="sm" variant="ghost" onClick={() => setOpen(true)}>
        <CalendarPlus className="h-4 w-4" aria-hidden />
        {t('membership.giaHanLoat.nut')}
      </Button>
      {open ? <BulkExtensionDrawer onClose={() => setOpen(false)} /> : null}
    </>
  );
}

function BulkExtensionDrawer({ onClose }: { onClose: () => void }) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  const [kind, setKind] = useState<BulkExtensionKind>('all');
  const [branchIds, setBranchIds] = useState<string[]>([]);
  const [daysText, setDaysText] = useState('');
  const [reason, setReason] = useState('');
  const [confirming, setConfirming] = useState(false);
  const run = useRunBulkExtension();
  useEnterChuyenO(formRef);
  useFocusLoiDau(formRef, run.error);

  const clubs = useQuery({ queryKey: keys.clb.ds(), queryFn: clbApi.danhSach });
  const days = daysText.trim() === '' ? NaN : Number(daysText);
  const daysValid = Number.isInteger(days) && days >= 1 && days <= MAX_DAYS;
  const input = { packageKind: kind, branchIds, days, reason: reason.trim() };
  const previewInput = useDebouncedValue({ packageKind: kind, branchIds, days: daysValid ? days : 1, reason: '' });
  const preview = useBulkExtensionPreview(previewInput, true);
  const total = preview.data?.total ?? 0;
  const error = run.error instanceof ApiError ? run.error : null;
  const dirty = branchIds.length > 0 || daysText !== '' || reason !== '';

  return (
    <Drawer open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('membership.giaHanLoat.tieuDe')}
      description={t('membership.giaHanLoat.moTa')} size="xl" chuaLuu={dirty} focusODau>
      <form
        ref={formRef}
        className="space-y-4"
        onSubmit={(e) => {
          e.preventDefault();
          if (daysValid && reason.trim() && total > 0) setConfirming(true);
        }}
      >
        <div className="grid gap-3 md:grid-cols-2">
          <FormField label={t('membership.giaHanLoat.loaiGoi')} required error={error?.fieldError('packageKind')}>
            <NhomChon<BulkExtensionKind> aria-label={t('membership.giaHanLoat.loaiGoi')} value={kind} onChange={setKind}
              options={KINDS.map((k) => ({ value: k, label: t(`membership.giaHanLoat.loai.${k}`) }))} />
          </FormField>
          <FormField label={t('membership.giaHanLoat.clb')} hint={t('membership.giaHanLoat.clbGoiY')} error={error?.fieldError('branchIds')}>
            <MultiSelect nhan={t('membership.giaHanLoat.clb')} nhanTatCa={t('membership.giaHanLoat.tatCaClb')}
              muc={(clubs.data ?? []).map((c) => ({ giaTri: c.id, nhan: c.ten }))} giaTri={branchIds} onChange={setBranchIds} />
          </FormField>
          <FormField label={t('membership.giaHanLoat.soNgay')} htmlFor="bulk-days" required
            error={error?.fieldError('days') ?? (daysText !== '' && !daysValid ? t('membership.giaHanLoat.soNgayLoi') : undefined)}>
            <input id="bulk-days" type="number" inputMode="numeric" min={1} max={MAX_DAYS} step={1} className="field"
              value={daysText} onChange={(e) => setDaysText(e.target.value)} />
          </FormField>
          <FormField label={t('membership.giaHanLoat.lyDo')} htmlFor="bulk-reason" required error={error?.fieldError('reason')}>
            <textarea id="bulk-reason" rows={2} maxLength={500} className="field" placeholder={t('membership.giaHanLoat.lyDoVd')}
              value={reason} onChange={(e) => setReason(e.target.value)} />
          </FormField>
        </div>
        <p className="text-sm text-ink" aria-live="polite">
          {preview.isFetching && !preview.data
            ? t('membership.giaHanLoat.dangDem')
            : t('membership.giaHanLoat.xemTruoc', {
                total,
                mbs: preview.data?.membershipCount ?? 0,
                pt: preview.data?.ptPackageCount ?? 0,
              })}
        </p>
        <div className="flex justify-end">
          <Button type="submit" data-nut-luu disabled={!daysValid || !reason.trim() || total === 0 || run.isPending}>
            {t('membership.giaHanLoat.chay')}
          </Button>
        </div>
      </form>

      <ConfirmDialog
        open={confirming}
        onOpenChange={setConfirming}
        title={t('membership.giaHanLoat.xacNhan', { days: daysValid ? days : 0, total })}
        description={t('membership.giaHanLoat.xacNhanMoTa')}
        confirmLabel={t('membership.giaHanLoat.chay')}
        pending={run.isPending}
        onConfirm={() =>
          run.mutate(input, {
            onSuccess: () => {
              setConfirming(false);
              setDaysText('');
              setReason('');
            },
            onError: () => setConfirming(false),
          })
        }
      />

      <History />
    </Drawer>
  );
}

function History() {
  const t = useT();
  const boxRef = useRef<HTMLDivElement>(null);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const list = useBulkExtensions(page, pageSize);
  const [reverting, setReverting] = useState<BulkExtension | null>(null);
  const [reason, setReason] = useState('');
  const revert = useRevertBulkExtension();
  const revertError = revert.error instanceof ApiError ? revert.error.fieldError('reason') : undefined;

  return (
    <section className="mt-6 space-y-2" ref={boxRef}>
      <h3 className="text-sm font-semibold text-ink">{t('membership.giaHanLoat.lichSu')}</h3>
      <QueryState isLoading={list.isLoading} isError={list.isError} error={list.error} onRetry={() => list.refetch()}
        isEmpty={list.data?.items.length === 0} emptyText={t('membership.giaHanLoat.chuaCo')} kieu="bang">
        <Table>
          <thead>
            <tr>
              <Th>{t('membership.giaHanLoat.cot.luc')}</Th>
              <Th>{t('membership.giaHanLoat.loaiGoi')}</Th>
              <Th>{t('membership.giaHanLoat.clb')}</Th>
              <Th align="right">{t('membership.giaHanLoat.soNgay')}</Th>
              <Th align="right">{t('membership.giaHanLoat.cot.soGoi')}</Th>
              <Th>{t('membership.giaHanLoat.lyDo')}</Th>
              <Th>{t('membership.giaHanLoat.cot.trangThai')}</Th>
              <Th />
            </tr>
          </thead>
          <tbody>
            {list.data?.items.map((b) => (
              <tr key={b.id}>
                <Td>
                  {fmtDateTime(b.appliedAt)}
                  {b.appliedBy ? <div className="text-xs text-muted">{b.appliedBy}</div> : null}
                </Td>
                <Td>{t(`membership.giaHanLoat.loai.${b.packageKind}`)}</Td>
                <Td>{b.branchNames.length ? b.branchNames.join(', ') : t('membership.giaHanLoat.tatCaClb')}</Td>
                <Td align="right">{b.days}</Td>
                <Td align="right">{b.affectedCount}</Td>
                <Td>{b.reason}</Td>
                <Td>
                  {b.status === 'applied' ? (
                    <Pill tone="ok">{t('membership.giaHanLoat.trangThai.applied')}</Pill>
                  ) : (
                    <>
                      <Pill>{t('membership.giaHanLoat.trangThai.reverted')}</Pill>
                      <div className="text-xs text-muted">
                        {t('membership.giaHanLoat.daHuyLuc', { at: fmtDateTime(b.revertedAt), n: b.revertedCount ?? 0 })}
                        {b.revertReason ? ` · ${b.revertReason}` : ''}
                      </div>
                    </>
                  )}
                </Td>
                <Td align="right">
                  {b.status === 'applied' ? (
                    <Button size="sm" variant="danger" onClick={() => { revert.reset(); setReason(''); setReverting(b); }}>
                      {t('membership.giaHanLoat.huyLenh')}
                    </Button>
                  ) : null}
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
        {list.data ? (
          <Pagination page={page} pageCount={list.data.totalPages} onPageChange={setPage} tongSo={list.data.total}
            kichThuoc={pageSize} onKichThuoc={(n) => { setPageSize(n); setPage(1); }} cuonToi={boxRef} />
        ) : null}
      </QueryState>

      <ConfirmDialog
        open={reverting != null}
        onOpenChange={(o) => (!o ? setReverting(null) : undefined)}
        danger
        title={t('membership.giaHanLoat.huyXacNhan', { days: reverting?.days ?? 0, total: reverting?.affectedCount ?? 0 })}
        description={t('membership.giaHanLoat.huyMoTa')}
        confirmLabel={t('membership.giaHanLoat.huyLenh')}
        pending={revert.isPending}
        onConfirm={() => {
          if (!reverting) return;
          revert.mutate({ id: reverting.id, reason: reason.trim() }, { onSuccess: () => setReverting(null) });
        }}
      >
        <FormField label={t('membership.giaHanLoat.lyDoHuy')} htmlFor="bulk-revert-reason" required error={revertError}>
          <textarea id="bulk-revert-reason" rows={2} maxLength={500} className="field" value={reason}
            onChange={(e) => setReason(e.target.value)} />
        </FormField>
      </ConfirmDialog>
    </section>
  );
}
