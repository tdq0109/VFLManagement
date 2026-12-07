'use client';

import { useRef, useState } from 'react';
import { AlertTriangle, PenLine } from 'lucide-react';
import { Button, NhomChon, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { ChuKyPad, type ChuKyPadHandle } from '@/packages/signature-pad';
import { viSaoKhongLuuDuocChuKy } from '@/packages/signature-pad/chu-ky';
import { useParq } from '../../hooks/useLead';
import { useConfirmParq } from '../../hooks/useLeadMutations';
import type { LeadChiTiet, ParqForm } from '../../types';

/* PAR-Q dialog: shows the signed form while it is valid, otherwise (or on "fill in again") the seven
   questions, the customer's confirmation and signature. Staff hand the device to the customer. */

const QUESTIONS = [1, 2, 3, 4, 5, 6, 7] as const;
type Answer = 'yes' | 'no' | '';

interface Props {
  lead: LeadChiTiet;
  onDone: () => void;
}

export function ParqPanel({ lead, onDone }: Props) {
  const q = useParq(lead.id);
  const [redo, setRedo] = useState(false);

  return (
    <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
      {q.data ? (
        q.data.summary?.valid && !redo ? (
          <SignedForm form={q.data} onRedo={() => setRedo(true)} />
        ) : (
          <NewForm leadId={lead.id} onDone={onDone} />
        )
      ) : null}
    </QueryState>
  );
}

function SignedForm({ form, onRedo }: { form: ParqForm; onRedo: () => void }) {
  const t = useT();
  return (
    <div className="space-y-3">
      <ol className="divide-y divide-line">
        {QUESTIONS.map((n, i) => (
          <li key={n} className="flex items-start justify-between gap-3 py-2 text-sm">
            <span className="text-ink">
              {n}. {t(`lead.parq.question${n}`)}
            </span>
            <b className={form.answers?.[i] ? 'text-bad' : 'text-ink'}>
              {t(form.answers?.[i] ? 'lead.parq.yes' : 'lead.parq.no')}
            </b>
          </li>
        ))}
      </ol>
      {form.signature ? (
        // eslint-disable-next-line @next/next/no-img-element -- data URL, nothing to optimise
        <img src={form.signature} alt={t('lead.parq.signature')} className="h-24 rounded-control border border-line" />
      ) : null}
      <p className="text-xs text-muted">
        {t('lead.parq.signedAt', {
          time: fmtDateTime(form.summary?.confirmedAt ?? ''),
          name: form.recordedByName ?? '—',
        })}
      </p>
      <div className="flex justify-end">
        <Button variant="ghost" onClick={onRedo}>
          {t('lead.parq.redo')}
        </Button>
      </div>
    </div>
  );
}

function NewForm({ leadId, onDone }: { leadId: string; onDone: () => void }) {
  const t = useT();
  const save = useConfirmParq();
  const padRef = useRef<ChuKyPadHandle>(null);
  const [answers, setAnswers] = useState<Answer[]>(() => QUESTIONS.map(() => ''));
  const [acknowledged, setAcknowledged] = useState(false);
  const [confirmed, setConfirmed] = useState(false);
  const [signed, setSigned] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const complete = answers.every((a) => a !== '');
  const hasRisk = answers.includes('yes');
  const ready = complete && confirmed && signed && (!hasRisk || acknowledged);

  function submit() {
    const signature = padRef.current?.layAnh() ?? null;
    const reason = viSaoKhongLuuDuocChuKy(signature);
    if (reason || !signature) {
      setError(reason ? t(reason.khoa, reason.thamSo) : null);
      return;
    }
    setError(null);
    save.mutate(
      {
        id: leadId,
        input: {
          answers: answers.map((a) => a === 'yes'),
          confirmed,
          riskAcknowledged: hasRisk && acknowledged,
          signature,
        },
      },
      { onSuccess: onDone },
    );
  }

  return (
    <div className="space-y-3">
      <ol className="divide-y divide-line">
        {QUESTIONS.map((n, i) => (
          <li key={n} className="flex flex-wrap items-center justify-between gap-2 py-2">
            <span className="min-w-0 flex-1 basis-60 text-sm text-ink">
              {n}. {t(`lead.parq.question${n}`)}
            </span>
            <NhomChon<Answer>
              aria-label={t(`lead.parq.question${n}`)}
              value={answers[i] ?? ''}
              disabled={save.isPending}
              onChange={(v) => {
                setAnswers((old) => old.map((a, j) => (j === i ? v : a)));
                /* A changed answer must be committed to again. */
                setAcknowledged(false);
              }}
              options={[
                { value: 'no', label: t('lead.parq.no') },
                { value: 'yes', label: t('lead.parq.yes') },
              ]}
            />
          </li>
        ))}
      </ol>
      {complete ? null : <p className="text-xs text-muted">{t('lead.parq.answerAll')}</p>}

      {hasRisk ? (
        <div className="space-y-2 rounded-control border border-bad/30 bg-pill-bad-bg p-3 text-sm text-pill-bad-fg">
          <p className="flex gap-2 font-semibold">
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
            {t('lead.parq.riskWarning')}
          </p>
          <label className="flex items-start gap-2">
            <input
              type="checkbox"
              className="mt-0.5 h-4 w-4 shrink-0 accent-brand"
              checked={acknowledged}
              onChange={(e) => setAcknowledged(e.target.checked)}
            />
            <span>{t('lead.parq.riskAcknowledge')}</span>
          </label>
        </div>
      ) : null}

      <label className="flex items-start gap-2 text-sm text-ink">
        <input
          type="checkbox"
          className="mt-0.5 h-4 w-4 shrink-0 accent-brand"
          checked={confirmed}
          onChange={(e) => setConfirmed(e.target.checked)}
        />
        <span>{t('lead.parq.confirm')}</span>
      </label>

      <div className="space-y-1">
        <p className="text-sm font-medium text-ink">{t('lead.parq.signature')}</p>
        <ChuKyPad
          ref={padRef}
          label={t('lead.parq.signature')}
          disabled={save.isPending}
          onChange={(has) => {
            setSigned(has);
            setError(null);
          }}
        />
        {error ? <p className="text-xs text-bad">{error}</p> : null}
      </div>

      <div className="flex justify-end">
        <Button data-nut-luu disabled={!ready || save.isPending} onClick={submit}>
          <PenLine className="h-4 w-4" aria-hidden />
          {save.isPending ? t('state.dangLuu') : t('lead.parq.save')}
        </Button>
      </div>
    </div>
  );
}
