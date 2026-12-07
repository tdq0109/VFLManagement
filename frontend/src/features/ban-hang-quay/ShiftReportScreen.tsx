'use client';

import { useRouter } from 'next/navigation';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Printer } from 'lucide-react';
import { Button, Card, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { banHangQuayApi } from './api';
import { ChiTietCa } from './components/ChiTietCa';
import { doiSoatMotCa } from './giamSat';

/* Shift report: opened right after "Đóng ca" so the cashier can screenshot (or print) the closing figures.
   Same content as the supervisor's shift drawer (ChiTietCa), so both sides read the same sheet. */
export function ShiftReportScreen({ caId }: { caId: string }) {
  const t = useT();
  const router = useRouter();
  const q = useQuery({
    queryKey: keys.banHangQuay.chiTietCa(caId),
    queryFn: () => banHangQuayApi.chiTietCa(caId),
  });

  return (
    <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
      {q.data ? (
        <div className="mx-auto max-w-2xl space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2 print:hidden">
            <Button variant="ghost" size="sm" onClick={() => router.push('/ban-hang/quay')}>
              <ArrowLeft className="h-4 w-4" />
              {t('quay.baoCaoCa.veQuay')}
            </Button>
            <Button size="sm" onClick={() => window.print()}>
              <Printer className="h-4 w-4" />
              {t('quay.baoCaoCa.in')}
            </Button>
          </div>
          <p className="rounded-control bg-brand-tint px-3 py-2 text-sm text-ink print:hidden">
            {t('quay.baoCaoCa.huongDan')}
          </p>
          <Card>
            <div className="mb-3">
              <h1 className="text-lg font-bold text-ink">
                {t('quay.baoCaoCa.tieuDe', { maCa: q.data.maCa })}
              </h1>
              <p className="text-xs text-muted">
                {t('quay.baoCaoCa.xuatLuc', { luc: fmtDateTime(new Date()) })}
              </p>
            </div>
            <ChiTietCa dong={doiSoatMotCa(q.data, new Date())} />
          </Card>
        </div>
      ) : null}
    </QueryState>
  );
}
