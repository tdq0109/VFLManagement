'use client';

import Link from 'next/link';
import { useMemo } from 'react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Card } from '@/components/ui';
import { toIsoDate } from '@/lib/format';
import { TrangThaiPill, gio } from '@/features/lich-pt/chung';
import { useDanhMucPt, useLichPt } from '@/features/lich-pt/hooks';

/** The signed-in coach's PT sessions for today, as a short read-only list. Actions live on the "today" screen. */
export function TodaySessions() {
  const t = useT();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const catalog = useDanhMucPt(locationId);
  const coachId = catalog.data?.quyen.toiLaHlvId;
  const isCoach = Boolean(coachId && catalog.data?.hlv.some((h) => h.id === coachId));
  const today = useMemo(() => toIsoDate(new Date()), []);
  const sessions = useLichPt({ tuNgay: today, denNgay: today, locationId, hlvId: isCoach ? coachId : undefined });

  if (!isCoach) return null;
  const rows = (sessions.data?.buoi ?? []).filter((b) => b.trangThai !== 'cancelled');

  return (
    <Card className="space-y-2 p-4">
      <div className="flex items-center justify-between gap-2">
        <h2 className="text-base font-bold text-ink">{t('mobile.today.title')}</h2>
        <Link href="/lich-pt/hom-nay" className="text-sm font-semibold text-brand">
          {t('mobile.today.all')}
        </Link>
      </div>
      {sessions.isLoading ? (
        <p className="text-sm text-muted">{t('mobile.today.loading')}</p>
      ) : rows.length === 0 ? (
        <p className="text-sm text-muted">{t('mobile.today.empty')}</p>
      ) : (
        <ul className="divide-y divide-line">
          {rows.map((b) => (
            <li key={b.id}>
              <Link href="/lich-pt/hom-nay" className="flex min-h-12 items-center justify-between gap-3 py-2">
                <span className="min-w-0">
                  <span className="block text-sm font-semibold tabular-nums text-ink">
                    {gio(b.batDau)}–{gio(b.ketThuc)}
                  </span>
                  <span className="block truncate text-sm text-muted">{b.khachTen}</span>
                </span>
                <TrangThaiPill b={b} />
              </Link>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}
