'use client';

import { useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Gift } from 'lucide-react';
import { Button, FormField, HopThoai, Pill, QueryState, Table, Td, Th, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useSession } from '@/components/auth/SessionProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { ApiError } from '@/lib/api';
import { fmtDate } from '@/lib/format';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { keys } from '@/lib/query/keys';
import { focApi } from './api';
import type { FocGrant } from './types';

/* FOC (V87): PT sessions the company gives a member. Only PT_FOC_GRANT holders (Admin, Director, senior
   managers given the permission) see the button; the grant takes effect at once. */

export const FOC_PERMISSION = 'PT_FOC_GRANT';
const MAX_SESSIONS = 1000;

function useInvalidateFoc() {
  const qc = useQueryClient();
  return async () => {
    await qc.invalidateQueries({ queryKey: keys.lichPt.all });
    await qc.invalidateQueries({ queryKey: keys.hoiVien.all });
  };
}

/** "Tặng buổi FOC" on a member's profile, at the member's club. */
export function FocGrantButton({ customerId, locationId, locationName }: {
  customerId: string;
  locationId: string;
  locationName?: string | null;
}) {
  const t = useT();
  const user = useSession();
  const [open, setOpen] = useState(false);
  if (!coQuyenTaiClb(user, FOC_PERMISSION, locationId)) return null;
  return (
    <>
      <Button size="sm" variant="ghost" onClick={() => setOpen(true)}>
        <Gift className="h-4 w-4" aria-hidden />
        {t('foc.nut')}
      </Button>
      {open ? (
        <SessionsDialog
          title={t('foc.tieuDe')}
          description={t('foc.moTa', { clb: locationName ?? '' })}
          submitLabel={t('foc.tang')}
          successKey="foc.daTang"
          onClose={() => setOpen(false)}
          save={(sessions, reason) => focApi.grant({ customerId, branchId: locationId, sessions, reason })}
        />
      ) : null}
    </>
  );
}

/** The member's FOC packages, with "Sửa số buổi" for those the user may manage. Hidden when there are none. */
export function FocGrantsPanel({ customerId }: { customerId: string }) {
  const t = useT();
  const list = useQuery({ queryKey: keys.lichPt.foc(customerId), queryFn: () => focApi.list(customerId) });
  const [editing, setEditing] = useState<FocGrant | null>(null);
  if (list.isSuccess && list.data.length === 0) return null;

  return (
    <section className="space-y-2">
      <h3 className="text-sm font-semibold text-ink">{t('foc.danhSach')}</h3>
      <QueryState isLoading={list.isLoading} isError={list.isError} error={list.error} onRetry={() => void list.refetch()}
        kieu="bang">
        <Table>
          <thead>
            <tr>
              <Th>{t('foc.cot.goi')}</Th>
              <Th align="right">{t('foc.cot.soBuoi')}</Th>
              <Th align="right">{t('foc.cot.conLai')}</Th>
              <Th>{t('foc.cot.hetHan')}</Th>
              <Th>{t('foc.cot.lyDo')}</Th>
              <Th />
            </tr>
          </thead>
          <tbody>
            {list.data?.map((g) => (
              <tr key={g.id}>
                <Td>
                  <div className="font-medium text-ink">{g.membershipNo}</div>
                  <div className="text-xs text-muted">
                    {t('foc.nguoiTang', { ten: g.grantedByName ?? '—', ngay: fmtDate(g.grantedAt) })} · {g.branchName}
                  </div>
                </Td>
                <Td align="right">{g.sessions}</Td>
                <Td align="right">
                  {g.available}
                  {g.reserved > 0 ? <div className="text-xs text-muted">{t('foc.dangDat', { n: g.reserved })}</div> : null}
                </Td>
                <Td>
                  {g.validUntil ? fmtDate(g.validUntil) : '—'}
                  {g.status !== 'active' ? <div><Pill>{t(`foc.trangThai.${g.status}`)}</Pill></div> : null}
                </Td>
                <Td>{g.reason}</Td>
                <Td align="right">
                  {g.canManage && (g.status === 'active' || g.status === 'exhausted') ? (
                    <Button size="sm" variant="ghost" onClick={() => setEditing(g)}>{t('foc.suaSoBuoi')}</Button>
                  ) : null}
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>
      {editing ? (
        <SessionsDialog
          title={t('foc.suaTieuDe', { goi: editing.membershipNo })}
          description={t('foc.suaMoTa', { daDung: editing.used + editing.reserved, hienTai: editing.sessions })}
          submitLabel={t('action.luu')}
          successKey="foc.daSua"
          initialSessions={editing.sessions}
          onClose={() => setEditing(null)}
          save={(sessions, reason) => focApi.adjust(editing.id, { sessions, reason })}
        />
      ) : null}
    </section>
  );
}

function SessionsDialog({ title, description, submitLabel, successKey, initialSessions, onClose, save }: {
  title: string;
  description: string;
  submitLabel: string;
  successKey: string;
  initialSessions?: number;
  onClose: () => void;
  save: (sessions: number, reason: string) => Promise<FocGrant>;
}) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  const [sessionsText, setSessionsText] = useState(initialSessions != null ? String(initialSessions) : '');
  const [reason, setReason] = useState('');
  const invalidate = useInvalidateFoc();
  const onError = useBaoLoiGhi();
  const m = useMutation({
    mutationFn: () => save(Number(sessionsText), reason.trim()),
    onSuccess: async () => {
      await invalidate();
      toast.ok(t(successKey));
      onClose();
    },
    onError,
  });
  useEnterChuyenO(formRef);
  useFocusLoiDau(formRef, m.error);
  const error = m.error instanceof ApiError ? m.error : null;
  const sessions = sessionsText.trim() === '' ? NaN : Number(sessionsText);
  const sessionsValid = Number.isInteger(sessions) && sessions >= 1 && sessions <= MAX_SESSIONS;
  const dirty = reason !== '' || sessionsText !== (initialSessions != null ? String(initialSessions) : '');

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={title} description={description}
      size="md" chuaLuu={dirty} focusODau>
      <form
        ref={formRef}
        id="foc-form"
        className="space-y-4"
        onSubmit={(e) => {
          e.preventDefault();
          if (sessionsValid && reason.trim() && !m.isPending) m.mutate();
        }}
      >
        <FormField label={t('foc.soBuoi')} htmlFor="foc-sessions" required hint={t('foc.soBuoiGoiY')}
          error={error?.fieldError('sessions')
            ?? (sessionsText !== '' && !sessionsValid ? t('foc.soBuoiLoi', { max: MAX_SESSIONS }) : undefined)}>
          <input id="foc-sessions" type="number" inputMode="numeric" min={1} max={MAX_SESSIONS} step={1} className="field"
            value={sessionsText} onChange={(e) => setSessionsText(e.target.value)} />
        </FormField>
        <FormField label={t('foc.lyDo')} htmlFor="foc-reason" required
          error={error?.fieldError('reason') ?? error?.fieldError('customerId') ?? error?.fieldError('branchId')}>
          <textarea id="foc-reason" rows={3} maxLength={500} className="field" value={reason}
            onChange={(e) => setReason(e.target.value)} />
        </FormField>
        <div className="flex justify-end gap-2">
          <Button type="button" variant="ghost" onClick={onClose}>{t('action.huy')}</Button>
          <Button type="submit" data-nut-luu disabled={!sessionsValid || !reason.trim() || m.isPending}>
            {submitLabel}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}
