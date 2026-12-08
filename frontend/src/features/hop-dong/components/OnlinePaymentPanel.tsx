'use client';

import { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ExternalLink } from 'lucide-react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { MaQR } from '@/packages/vietqr';
import { money } from '@/lib/format';
import { hopDongApi } from '../api';
import { useCreateOnlinePayment, useRecordOnlineReceipt } from '../hooks/useHopDongMutations';
import type { OnlinePayment, OnlineProvider } from '../types';

interface Props {
  contractId: string;
  /** Amount to collect now (whole VND). */
  amount: number;
  /** True when a receipt cannot be recorded right now (closed contract, invalid amount). */
  blocked: boolean;
}

const POLL_MS = 3000;

/**
 * Pay online with VNPAY or MoMo (V79). Staff creates a link/QR, the customer pays, the gateway reports the
 * money to the backend (IPN) and this panel records the receipt through the normal contract collection path.
 * Refunds stay manual.
 */
export function OnlinePaymentPanel({ contractId, amount, blocked }: Props) {
  const t = useT();
  const create = useCreateOnlinePayment();
  const record = useRecordOnlineReceipt();
  const [payment, setPayment] = useState<OnlinePayment | null>(null);
  const recordedRef = useRef<string | null>(null);

  const status = useQuery({
    queryKey: ['hop-dong', 'online-payment', contractId, payment?.txnRef],
    queryFn: () => hopDongApi.onlinePaymentStatus(contractId, payment!.txnRef),
    enabled: payment !== null,
    refetchInterval: (q) => (q.state.data?.status === 'pending' || !q.state.data ? POLL_MS : false),
  });
  const state = status.data?.status;

  /* Money arrived → record the receipt once. The backend key is the transaction reference, so a retry is safe. */
  useEffect(() => {
    if (payment && state === 'paid' && !status.data?.recorded && recordedRef.current !== payment.txnRef) {
      recordedRef.current = payment.txnRef;
      record.mutate({ id: contractId, txnRef: payment.txnRef, amount: payment.amount });
    }
  }, [payment, state, status.data?.recorded, contractId, record]);

  function start(provider: OnlineProvider) {
    recordedRef.current = null;
    create.mutate({ id: contractId, amount, provider }, { onSuccess: setPayment });
  }

  const label = (p: OnlineProvider) => (p === 'vnpay' ? 'VNPAY' : 'MoMo');

  return (
    <div className="space-y-2.5 rounded-control border border-line p-3">
      <h4 className="text-sm font-bold text-ink">{t('hopDong.online.title')}</h4>

      {payment === null || state === 'expired' || state === 'failed' ? (
        <>
          {state === 'expired' ? <p className="text-xs text-warn">{t('hopDong.online.expired')}</p> : null}
          {state === 'failed' ? <p className="text-xs text-warn">{t('hopDong.online.failed')}</p> : null}
          <div className="grid grid-cols-2 gap-2">
            {(['vnpay', 'momo'] as const).map((p) => (
              <Button
                key={p}
                variant="subtle"
                disabled={blocked || amount <= 0 || create.isPending}
                onClick={() => start(p)}
              >
                {t('hopDong.online.pay', { provider: label(p), soTien: money(amount) })}
              </Button>
            ))}
          </div>
          <p className="text-xs text-muted">{t('hopDong.online.hint')}</p>
        </>
      ) : (
        <div className="space-y-2.5">
          <p className="text-sm text-ink">
            {t('hopDong.online.waiting', { provider: label(payment.provider), soTien: money(payment.amount) })}
          </p>
          {state === 'paid' ? (
            <p className="rounded-control bg-pill-ok-bg px-3 py-2 text-sm text-pill-ok-fg">
              {status.data?.recorded || record.isSuccess ? t('hopDong.online.recorded') : t('hopDong.online.recording')}
            </p>
          ) : (
            <>
              {payment.qrContent ? (
                <div className="mx-auto w-48">
                  <MaQR chuoi={payment.qrContent} vietQR={false} label={t('hopDong.online.qrLabel')} />
                </div>
              ) : null}
              <a
                className="inline-flex items-center gap-1 text-sm font-medium text-brand hover:underline"
                href={payment.payUrl}
                target="_blank"
                rel="noopener noreferrer"
              >
                <ExternalLink className="h-4 w-4" aria-hidden />
                {t('hopDong.online.openLink')}
              </a>
              <p className="text-xs text-muted">{t('hopDong.online.polling')}</p>
              <Button variant="subtle" onClick={() => setPayment(null)}>
                {t('hopDong.online.cancel')}
              </Button>
            </>
          )}
        </div>
      )}
    </div>
  );
}
