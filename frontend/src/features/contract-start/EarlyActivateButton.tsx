'use client';

import { useState } from 'react';
import { Zap } from 'lucide-react';
import { Button, ConfirmDialog } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useActivateEarly } from './hooks';

/**
 * "Activate contract" for a package that waits for its start date (bug log row 16): the member came in,
 * so the package starts today. Shown only with MEMBERSHIP_EARLY_ACTIVATE; the backend checks again.
 */
export function EarlyActivateButton({
  membershipId,
  packageName,
  onDone,
  size = 'sm',
}: {
  membershipId: string;
  packageName?: string | null;
  /** Called after the package is active, e.g. to offer face enrolment at the desk. */
  onDone?: () => void;
  size?: 'sm' | 'md';
}) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const m = useActivateEarly();
  return (
    <>
      <Button size={size} variant="ghost" disabled={m.isPending} onClick={() => setOpen(true)}>
        <Zap className="h-4 w-4" aria-hidden />
        {t('contractStart.early.button')}
      </Button>
      <ConfirmDialog
        open={open}
        onOpenChange={setOpen}
        title={t('contractStart.early.title')}
        description={t('contractStart.early.description', { goi: packageName ?? '' })}
        confirmLabel={t('contractStart.early.confirm')}
        pending={m.isPending}
        onConfirm={() =>
          m.mutate(membershipId, {
            onSuccess: () => {
              setOpen(false);
              onDone?.();
            },
          })
        }
      />
    </>
  );
}
