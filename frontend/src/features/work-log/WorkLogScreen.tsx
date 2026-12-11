'use client';

import { useRef, useState, type FormEvent } from 'react';
import { Plus, Send } from 'lucide-react';
import { Button, Card, FormField, NgayInput, Pill, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, fmtTime, toIsoDate } from '@/lib/format';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { cn } from '@/lib/utils';
import { useAddTask, useDailyPlan, useSaveWorkLog, useSetTaskDone, useSubmitWorkLog, useWorkLog } from './hooks';
import type { WorkLogDay, WorkLogStatus } from './types';

/* Daily plan and daily work log of the signed-in employee (Mobile app).
     Kế hoạch hôm nay   own to-do items; an open task past its due date carries over to today
     Nhật ký hôm nay    hours come from attendance; write what was done and what support is needed, save as a
                        draft during the day and submit at the end of the shift */

const STATUS_TONE: Record<WorkLogStatus, 'default' | 'warn' | 'ok'> = { none: 'default', draft: 'warn', submitted: 'ok' };

function fieldErrors(err: unknown): Record<string, string> {
  return err instanceof ApiError ? err.fieldErrors : {};
}

export function WorkLogScreen() {
  return (
    <div className="space-y-4">
      <PlanCard />
      <LogCard />
    </div>
  );
}

function PlanCard() {
  const t = useT();
  const plan = useDailyPlan();
  const setDone = useSetTaskDone();
  const tasks = plan.data?.tasks ?? [];

  return (
    <Card className="space-y-3 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-base font-bold text-ink">{t('workLog.plan.title')}</h2>
        {plan.data ? (
          <span className="text-sm text-muted">
            {t('workLog.plan.summary', { done: plan.data.doneToday, overdue: plan.data.overdueCount })}
          </span>
        ) : null}
      </div>
      <QueryState
        isLoading={plan.isLoading}
        isError={plan.isError}
        error={plan.error}
        onRetry={() => void plan.refetch()}
        isEmpty={tasks.length === 0}
        emptyText={t('workLog.plan.empty')}
      >
        <ul className="divide-y divide-line">
          {tasks.map((task) => (
            <li key={task.id} className="flex min-h-12 items-center gap-3 py-2">
              <input
                id={`task-${task.id}`}
                type="checkbox"
                className="h-5 w-5 shrink-0"
                checked={task.done}
                disabled={setDone.isPending}
                onChange={(e) => setDone.mutate({ id: task.id, done: e.target.checked })}
              />
              <label htmlFor={`task-${task.id}`} className="min-w-0 flex-1">
                <span className="block text-sm text-ink">{task.content}</span>
                {task.dueDate ? (
                  <span className={cn('block text-xs', task.overdue ? 'text-bad' : 'text-muted')}>
                    {task.overdue ? t('workLog.plan.overdue', { date: fmtDate(task.dueDate) }) : fmtDate(task.dueDate)}
                  </span>
                ) : null}
              </label>
            </li>
          ))}
        </ul>
      </QueryState>
      <AddTaskForm />
    </Card>
  );
}

function AddTaskForm() {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  useEnterChuyenO(formRef);
  const add = useAddTask();
  const [content, setContent] = useState('');
  const [due, setDue] = useState(() => toIsoDate(new Date()));
  const errors = fieldErrors(add.error);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    add.mutate({ content, dueDate: due || undefined }, { onSuccess: () => setContent('') });
  };

  return (
    <form ref={formRef} onSubmit={submit} className="grid gap-3 border-t border-line pt-3 sm:grid-cols-[1fr_auto_auto] sm:items-end">
      <FormField label={t('workLog.plan.newTask')} htmlFor="task-content" error={errors.content}>
        <input id="task-content" className="field" maxLength={300} value={content} onChange={(e) => setContent(e.target.value)} />
      </FormField>
      <FormField label={t('workLog.plan.dueDate')} htmlFor="task-due" error={errors.dueDate}>
        <NgayInput id="task-due" className="field" value={due} onChange={(e) => setDue(e.target.value)} />
      </FormField>
      <Button type="submit" variant="subtle" disabled={add.isPending || !content.trim()}>
        <Plus className="h-4 w-4" aria-hidden />
        {t('workLog.plan.add')}
      </Button>
    </form>
  );
}

function LogCard() {
  const t = useT();
  const [date, setDate] = useState(() => toIsoDate(new Date()));
  const log = useWorkLog(date);

  return (
    <Card className="space-y-3 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-base font-bold text-ink">{t('workLog.log.title')}</h2>
        <NgayInput
          className="field h-9 w-auto py-1.5 text-sm"
          aria-label={t('workLog.log.date')}
          max={toIsoDate(new Date())}
          value={date}
          onChange={(e) => e.target.value && setDate(e.target.value)}
        />
      </div>
      <QueryState isLoading={log.isLoading} isError={log.isError} error={log.error} onRetry={() => void log.refetch()}>
        {log.data ? <LogForm key={`${log.data.date}-${log.data.status}`} day={log.data} /> : null}
      </QueryState>
    </Card>
  );
}

function LogForm({ day }: { day: WorkLogDay }) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  useEnterChuyenO(formRef);
  const save = useSaveWorkLog();
  const submit = useSubmitWorkLog();
  const [workDone, setWorkDone] = useState(day.workDone ?? '');
  const [support, setSupport] = useState(day.supportNeeded ?? '');
  const errors = { ...fieldErrors(save.error), ...fieldErrors(submit.error) };
  const busy = save.isPending || submit.isPending;
  const changed = workDone !== (day.workDone ?? '') || support !== (day.supportNeeded ?? '');

  const onSave = (e: FormEvent) => {
    e.preventDefault();
    save.mutate({ date: day.date, workDone, supportNeeded: support });
  };
  /* Submitting saves the current text first, so nothing typed is lost. */
  const onSubmitLog = () => {
    save.mutate(
      { date: day.date, workDone, supportNeeded: support },
      { onSuccess: () => submit.mutate(day.date) },
    );
  };

  return (
    <form ref={formRef} onSubmit={onSave} className="space-y-3">
      <div className="flex flex-wrap items-center gap-2 text-sm">
        <Pill tone={STATUS_TONE[day.status]}>{t(`workLog.status.${day.status}`)}</Pill>
        <span className="text-muted">{t(`workLog.template.${day.template}`)}</span>
        <span className="text-muted">
          {day.hoursWorked != null ? t('workLog.log.hours', { hours: day.hoursWorked }) : t('workLog.log.noHours')}
        </span>
        {day.submittedAt ? <span className="text-muted">{t('workLog.log.submittedAt', { time: fmtTime(day.submittedAt) })}</span> : null}
      </div>
      <FormField label={t('workLog.log.workDone')} htmlFor="log-work-done" hint={t(`workLog.hint.${day.template}`)} error={errors.workDone}>
        <textarea id="log-work-done" className="field min-h-28" maxLength={4000} value={workDone} onChange={(e) => setWorkDone(e.target.value)} />
      </FormField>
      <FormField label={t('workLog.log.support')} htmlFor="log-support" error={errors.supportNeeded}>
        <textarea id="log-support" className="field min-h-20" maxLength={4000} value={support} onChange={(e) => setSupport(e.target.value)} />
      </FormField>
      <div className="flex flex-wrap justify-end gap-2">
        <Button type="submit" variant="ghost" disabled={busy || !changed}>
          {t('workLog.log.save')}
        </Button>
        {day.status !== 'submitted' ? (
          <Button type="button" disabled={busy || !workDone.trim()} onClick={onSubmitLog}>
            <Send className="h-4 w-4" aria-hidden />
            {t('workLog.log.submit')}
          </Button>
        ) : null}
      </div>
    </form>
  );
}
