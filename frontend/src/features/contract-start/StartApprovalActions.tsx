'use client';

import { useId, useState } from 'react';
import { Button, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { useStartDecision } from './hooks';

/**
 * Director's approve / reject of a start date further out than allowed (bug log row 16). Rejecting needs
 * a note; the package then starts automatically N days after signing.
 */
export function StartApprovalActions({ orderItemId, onDone }: { orderItemId: string; onDone?: () => void }) {
  const t = useT();
  const uid = useId();
  const [note, setNote] = useState('');
  const m = useStartDecision();
  const noteError = m.error instanceof ApiError ? m.error.fieldError('note') : undefined;
  return (
    <div className="space-y-2">
      <FormField label={t('contractStart.note')} htmlFor={`${uid}-note`} error={noteError} hint={t('contractStart.noteHint')}>
        <textarea
          id={`${uid}-note`}
          rows={2}
          maxLength={500}
          className="field w-full"
          value={note}
          onChange={(e) => setNote(e.target.value)}
        />
      </FormField>
      <div className="flex flex-wrap gap-2">
        <Button
          size="sm"
          disabled={m.isPending}
          onClick={() => m.mutate({ kind: 'approve', orderItemId, note: note.trim() || undefined }, { onSuccess: onDone })}
        >
          {t('contractStart.approve')}
        </Button>
        <Button
          size="sm"
          variant="danger"
          disabled={m.isPending}
          onClick={() => m.mutate({ kind: 'reject', orderItemId, note: note.trim() }, { onSuccess: onDone })}
        >
          {t('contractStart.reject')}
        </Button>
      </div>
    </div>
  );
}
