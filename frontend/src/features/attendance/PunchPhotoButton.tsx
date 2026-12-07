'use client';

import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, HopThoai, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { PunchPhoto } from './types';

/* "Xem ảnh" next to a phone punch: loads the selfie only when opened. `load` picks the endpoint
   (manager: /attendance, own punch: /me). */

export function PunchPhotoButton({ punchId, load }: { punchId: string; load: (id: string) => Promise<PunchPhoto> }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const q = useQuery({ queryKey: ['attendance', 'photo', punchId], queryFn: () => load(punchId), enabled: open });
  return (
    <>
      <Button variant="link" onClick={() => setOpen(true)}>
        {t('attendance.photo.view')}
      </Button>
      <HopThoai open={open} onOpenChange={setOpen} title={t('attendance.photo.title')} size="md">
        <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
          {q.data ? (
            // eslint-disable-next-line @next/next/no-img-element -- data URL from the API
            <img src={q.data.photo} alt={t('attendance.photo.title')} className="mx-auto max-h-[70dvh] rounded-card" />
          ) : null}
        </QueryState>
      </HopThoai>
    </>
  );
}
