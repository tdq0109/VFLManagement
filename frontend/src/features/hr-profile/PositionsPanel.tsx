'use client';

import { useMemo, useRef, useState } from 'react';
import { Plus } from 'lucide-react';
import { Button, ChonMot, ConfirmDialog, FormField, HopThoai, NgayInput, Pill, QueryState, Table, Td, Th, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import type { Location } from '@/lib/api/types';
import { fmtDate, toIsoDate } from '@/lib/format';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useDanhMucNhanVien } from '@/features/nhan-vien/hooks/useNhanVienDetail';
import { useManagerCandidates, usePositionMutations, usePositions } from './hooks';
import { RANKED_ROLES, RANKS, type Position, type Rank } from './types';

/* Positions & direct manager (UC-NS-03): one row per position at a club, with PT / teacher rank, the direct
   manager (approves leave and attendance) and the primary flag (leave requests go to its manager). Adding the
   same position at the same club from a later date ends the current one the day before; history is kept. */

interface Props {
  employeeId: string;
  locations: Location[];
}

export function PositionsPanel({ employeeId, locations }: Props) {
  const t = useT();
  const q = usePositions(employeeId);
  const [showEnded, setShowEnded] = useState(false);
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<Position | null>(null);
  const [ending, setEnding] = useState<Position | null>(null);

  const items = q.data?.items ?? [];
  const visible = showEnded ? items : items.filter((p) => p.active);
  const endedCount = items.length - items.filter((p) => p.active).length;
  const canEdit = q.data?.canEdit ?? false;

  return (
    <section className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-xs text-muted">{t('hrProfile.positions.hint')}</p>
        {canEdit ? (
          <Button size="sm" onClick={() => setAdding(true)}>
            <Plus className="h-4 w-4" aria-hidden />
            {t('hrProfile.positions.add')}
          </Button>
        ) : null}
      </div>

      <QueryState
        isLoading={q.isLoading}
        isError={q.isError}
        error={q.error}
        onRetry={() => void q.refetch()}
        isEmpty={visible.length === 0}
        emptyText={t('hrProfile.positions.empty')}
      >
        <Table>
          <thead>
            <tr>
              <Th>{t('hrProfile.positions.col.position')}</Th>
              <Th>{t('hrProfile.positions.col.club')}</Th>
              <Th>{t('hrProfile.positions.col.rank')}</Th>
              <Th>{t('hrProfile.positions.col.manager')}</Th>
              <Th>{t('hrProfile.positions.col.period')}</Th>
              {canEdit ? <Th /> : null}
            </tr>
          </thead>
          <tbody>
            {visible.map((p) => (
              <tr key={p.id} className={p.active ? undefined : 'text-muted'}>
                <Td>
                  <span className="font-medium">{p.jobRoleName}</span>{' '}
                  {p.primary ? <Pill tone="ok">{t('hrProfile.positions.primary')}</Pill> : null}
                </Td>
                <Td nhan={t('hrProfile.positions.col.club')}>{p.locationName}</Td>
                <Td nhan={t('hrProfile.positions.col.rank')}>{p.rank ? t(`hrProfile.rank.${p.rank}`) : '—'}</Td>
                <Td nhan={t('hrProfile.positions.col.manager')}>
                  {p.managerName ? `${p.managerName} · ${p.managerCode ?? ''}` : '—'}
                </Td>
                <Td nhan={t('hrProfile.positions.col.period')} className="tabular-nums">
                  {fmtDate(p.validFrom)} → {p.validTo ? fmtDate(p.validTo) : t('hrProfile.now')}
                </Td>
                {canEdit ? (
                  <Td align="right">
                    {p.active ? (
                      <span className="inline-flex gap-1">
                        <Button variant="link" onClick={() => setEditing(p)}>
                          {t('action.sua')}
                        </Button>
                        <Button variant="link" onClick={() => setEnding(p)}>
                          {t('hrProfile.positions.end')}
                        </Button>
                      </span>
                    ) : null}
                  </Td>
                ) : null}
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>

      {endedCount > 0 ? (
        <Button variant="link" onClick={() => setShowEnded((v) => !v)}>
          {showEnded ? t('hrProfile.positions.hideEnded') : t('hrProfile.positions.showEnded', { n: endedCount })}
        </Button>
      ) : null}

      {adding ? (
        <PositionForm employeeId={employeeId} locations={locations} onClose={() => setAdding(false)} />
      ) : null}
      {editing ? (
        <PositionForm employeeId={employeeId} locations={locations} position={editing} onClose={() => setEditing(null)} />
      ) : null}
      {ending ? <EndPosition employeeId={employeeId} position={ending} onClose={() => setEnding(null)} /> : null}
    </section>
  );
}

/** Add a position, or change rank / manager / primary of an existing one. */
function PositionForm({
  employeeId,
  locations,
  position,
  onClose,
}: {
  employeeId: string;
  locations: Location[];
  position?: Position;
  onClose: () => void;
}) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  const catalog = useDanhMucNhanVien();
  const candidates = useManagerCandidates(employeeId, true);
  const { add, change } = usePositionMutations(employeeId);
  const m = position ? change : add;
  const reportError = useBaoLoiGhi();
  const [jobRoleId, setJobRoleId] = useState(position?.jobRoleId ?? '');
  const [locationId, setLocationId] = useState(position?.locationId ?? '');
  const [rank, setRank] = useState<Rank | ''>(position?.rank ?? '');
  const [managerId, setManagerId] = useState<string | null>(position?.managerId ?? null);
  const [validFrom, setValidFrom] = useState(toIsoDate(new Date()));
  const [primary, setPrimary] = useState(position?.primary ?? false);
  const error = m.error instanceof ApiError ? m.error : undefined;
  useEnterChuyenO(formRef);
  useFocusLoiDau(formRef, error);

  const roleCode = position?.jobRoleCode ?? catalog.data?.viTri.find((v) => v.id === jobRoleId)?.ma;
  const ranked = roleCode !== undefined && RANKED_ROLES.includes(roleCode);
  const managerOptions = useMemo(
    () => (candidates.data ?? []).map((c) => ({ giaTri: c.id, nhan: c.fullName, phu: c.code })),
    [candidates.data],
  );

  function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const done = {
      onSuccess: () => {
        toast.ok(t('hrProfile.saved'));
        onClose();
      },
      onError: reportError,
    };
    if (position) {
      change.mutate(
        { positionId: position.id, input: { rank: ranked && rank ? rank : null, managerId, primary } },
        done,
      );
    } else {
      add.mutate(
        { jobRoleId, locationId, rank: ranked && rank ? rank : null, managerId, validFrom, primary },
        done,
      );
    }
  }

  const formId = position ? `position-edit-${position.id}` : 'position-add';
  return (
    <HopThoai
      open
      onOpenChange={(o) => !o && onClose()}
      title={position ? t('hrProfile.positions.editTitle', { name: position.jobRoleName }) : t('hrProfile.positions.add')}
      focusODau
    >
      <form id={formId} ref={formRef} onSubmit={submit} className="space-y-3" noValidate>
        {position ? null : (
          <>
            <FormField label={t('hrProfile.positions.col.position')} htmlFor="pos-role" error={error?.fieldError('jobRoleId')} required>
              <select id="pos-role" className="field" value={jobRoleId} onChange={(e) => setJobRoleId(e.target.value)}>
                <option value="">{t('hrProfile.pick')}</option>
                {(catalog.data?.viTri ?? []).map((v) => (
                  <option key={v.id} value={v.id}>
                    {v.ten}
                  </option>
                ))}
              </select>
            </FormField>
            <FormField label={t('hrProfile.positions.col.club')} htmlFor="pos-club" error={error?.fieldError('locationId')} required>
              <select id="pos-club" className="field" value={locationId} onChange={(e) => setLocationId(e.target.value)}>
                <option value="">{t('hrProfile.pick')}</option>
                {locations.map((l) => (
                  <option key={l.id} value={l.id}>
                    {l.name}
                  </option>
                ))}
              </select>
            </FormField>
          </>
        )}
        {ranked ? (
          <FormField label={t('hrProfile.positions.col.rank')} htmlFor="pos-rank" error={error?.fieldError('rank')}>
            <select id="pos-rank" className="field" value={rank} onChange={(e) => setRank(e.target.value as Rank | '')}>
              <option value="">{t('hrProfile.none')}</option>
              {RANKS.map((r) => (
                <option key={r} value={r}>
                  {t(`hrProfile.rank.${r}`)}
                </option>
              ))}
            </select>
          </FormField>
        ) : null}
        <FormField label={t('hrProfile.positions.col.manager')} htmlFor="pos-manager" error={error?.fieldError('managerId')}>
          <ChonMot
            id="pos-manager"
            muc={managerOptions}
            giaTri={managerId}
            onChange={setManagerId}
            coTheXoa
            placeholder={t('hrProfile.positions.managerPlaceholder')}
          />
        </FormField>
        {position ? null : (
          <FormField label={t('hrProfile.validFrom')} htmlFor="pos-from" error={error?.fieldError('validFrom')}>
            <NgayInput id="pos-from" className="field" value={validFrom} onChange={(e) => setValidFrom(e.target.value)} />
          </FormField>
        )}
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" checked={primary} disabled={position?.primary} onChange={(e) => setPrimary(e.target.checked)} />
          {t('hrProfile.positions.makePrimary')}
        </label>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="ghost" onClick={onClose}>
            {t('action.huy')}
          </Button>
          <Button type="submit" form={formId} disabled={m.isPending || (!position && (!jobRoleId || !locationId))}>
            {m.isPending ? t('state.dangLuu') : t('action.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}

function EndPosition({ employeeId, position, onClose }: { employeeId: string; position: Position; onClose: () => void }) {
  const t = useT();
  const { end } = usePositionMutations(employeeId);
  const reportError = useBaoLoiGhi();
  const [validTo, setValidTo] = useState(toIsoDate(new Date()));
  const error = end.error instanceof ApiError ? end.error : undefined;
  return (
    <ConfirmDialog
      open
      onOpenChange={(o) => !o && onClose()}
      danger
      pending={end.isPending}
      title={t('hrProfile.positions.endTitle', { name: position.jobRoleName, club: position.locationName })}
      description={position.primary ? t('hrProfile.positions.endPrimaryHint') : t('hrProfile.positions.endHint')}
      confirmLabel={t('hrProfile.positions.end')}
      onConfirm={() =>
        end.mutate(
          { positionId: position.id, validTo },
          {
            onSuccess: () => {
              toast.ok(t('hrProfile.saved'));
              onClose();
            },
            onError: reportError,
          },
        )
      }
    >
      <FormField label={t('hrProfile.positions.lastDay')} htmlFor="pos-end" error={error?.fieldError('validTo')}>
        <NgayInput id="pos-end" className="field" value={validTo} onChange={(e) => setValidTo(e.target.value)} />
      </FormField>
    </ConfirmDialog>
  );
}
