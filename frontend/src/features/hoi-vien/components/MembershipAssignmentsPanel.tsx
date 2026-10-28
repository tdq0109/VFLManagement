'use client';

import { useState } from 'react';
import { UserRoundPlus } from 'lucide-react';
import { Button, FormField, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { useAssignMembershipStaff } from '../hooks/useMembershipMutations';
import type { EmployeeOption, StaffAssignment } from '../types';

function toIso(value: string): string | undefined {
  if (!value) return undefined;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString();
}

export function MembershipAssignmentsPanel({
  membershipId,
  assignments,
  employees,
  isLoading,
  error,
  onRetry,
  canManage,
}: {
  membershipId: string;
  assignments?: StaffAssignment[];
  employees?: EmployeeOption[];
  isLoading: boolean;
  error?: unknown;
  onRetry: () => void;
  canManage: boolean;
}) {
  const t = useT();
  const assign = useAssignMembershipStaff();
  const [showForm, setShowForm] = useState(false);
  const [employeeId, setEmployeeId] = useState('');
  const [role, setRole] = useState<'care_sale' | 'trainer'>('care_sale');
  const [validFrom, setValidFrom] = useState('');
  const [reason, setReason] = useState('');
  const fields = assign.error instanceof ApiError ? assign.error.fieldErrors : {};

  function reset() {
    setShowForm(false);
    setEmployeeId('');
    setRole('care_sale');
    setValidFrom('');
    setReason('');
    assign.reset();
  }

  const ready = employeeId !== '' && validFrom !== '' && reason.trim() !== '';
  return (
    <div className="space-y-4">
      {canManage ? (
        <div className="flex justify-end">
          <Button size="sm" variant="ghost" onClick={() => setShowForm((value) => !value)}>
            <UserRoundPlus className="h-4 w-4" />{t('membership.assignment.create')}
          </Button>
        </div>
      ) : null}
      {showForm ? (
        <div className="space-y-3 border-b border-line pb-4">
          <FormField label={t('membership.assignment.role')} htmlFor="assignment-role" error={fields.assignmentRole} required>
            <select id="assignment-role" className="field" value={role} onChange={(event) => setRole(event.target.value as 'care_sale' | 'trainer')}>
              <option value="care_sale">{t('membership.assignment.careSale')}</option>
              <option value="trainer">{t('membership.assignment.trainer')}</option>
            </select>
          </FormField>
          <FormField label={t('membership.assignment.employee')} htmlFor="assignment-employee" error={fields.employeeId} hint={t('membership.assignment.employeeHint')} required>
            <select id="assignment-employee" className="field" value={employeeId} onChange={(event) => setEmployeeId(event.target.value)}>
              <option value="">{t('membership.assignment.chooseEmployee')}</option>
              {(employees ?? []).filter((employee) => employee.employmentStatus !== 'terminated').map((employee) => (
                <option key={employee.id} value={employee.id}>{employee.employeeCode} · {employee.displayName ?? employee.fullName} · {employee.homeBranchName ?? '—'}</option>
              ))}
            </select>
          </FormField>
          <FormField label={t('membership.assignment.validFrom')} htmlFor="assignment-valid-from" error={fields.validFrom} required>
            <input id="assignment-valid-from" type="datetime-local" className="field" value={validFrom} onChange={(event) => setValidFrom(event.target.value)} />
          </FormField>
          <FormField label={t('membership.assignment.reason')} htmlFor="assignment-reason" error={fields.reason} required>
            <textarea id="assignment-reason" className="field min-h-20" value={reason} onChange={(event) => setReason(event.target.value)} />
          </FormField>
          <div className="flex justify-end gap-2"><Button size="sm" variant="ghost" onClick={reset}>{t('action.huy')}</Button><Button size="sm" disabled={!ready || assign.isPending} onClick={() => {
            const from = toIso(validFrom);
            if (!from) return;
            assign.mutate({ id: membershipId, command: { employeeId, assignmentRole: role, validFrom: from, reason: reason.trim() } }, { onSuccess: reset });
          }}>{t('chung.xacNhan')}</Button></div>
        </div>
      ) : null}
      <QueryState isLoading={isLoading} isError={error != null} error={error} isEmpty={assignments?.length === 0} emptyText={t('membership.assignment.empty')} onRetry={onRetry}>
        <div className="divide-y divide-line">
          {(assignments ?? []).map((assignment) => (
            <div key={assignment.id} className="space-y-1 py-3 text-sm">
              <div className="flex items-center justify-between gap-2"><span className="font-medium text-ink">{assignment.employeeName}</span><span className={assignment.current ? 'text-ok' : 'text-muted'}>{assignment.current ? t('membership.assignment.current') : t('membership.assignment.history')}</span></div>
              <p className="text-muted">{assignment.assignmentRole === 'trainer' ? t('membership.assignment.trainer') : t('membership.assignment.careSale')}</p>
              <p className="text-xs text-muted">{fmtDateTime(assignment.validFrom)} → {fmtDateTime(assignment.validUntil)}</p>
            </div>
          ))}
        </div>
      </QueryState>
    </div>
  );
}
