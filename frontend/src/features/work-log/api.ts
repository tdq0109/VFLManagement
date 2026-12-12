import { api } from '@/lib/api';
import type { DailyPlan, RemindResult, TaskInput, TaskItem, TeamDay, WorkLogDay, WorkLogInput } from './types';

/* The only place that knows the work log endpoints.
     WorkLogController  @RequestMapping("/api/v1"), paths /me/work-log, /me/daily-plan and /work-log/team */

const BASE = '/v1/me';

export const workLogApi = {
  log(date?: string): Promise<WorkLogDay> {
    return api.get<WorkLogDay>(`${BASE}/work-log`, { query: { date } });
  },

  /** Save my log; a submitted log stays submitted. */
  save(input: WorkLogInput): Promise<WorkLogDay> {
    return api.put<WorkLogDay>(`${BASE}/work-log`, input);
  },

  submit(date: string): Promise<WorkLogDay> {
    return api.post<WorkLogDay>(`${BASE}/work-log/submit`, { date });
  },

  /** Today's open tasks; overdue ones carry over until done. */
  plan(): Promise<DailyPlan> {
    return api.get<DailyPlan>(`${BASE}/daily-plan`);
  },

  addTask(input: TaskInput): Promise<TaskItem> {
    return api.post<TaskItem>(`${BASE}/daily-plan/tasks`, input);
  },

  setDone(id: string, done: boolean): Promise<TaskItem> {
    return api.patch<TaskItem>(`${BASE}/daily-plan/tasks/${encodeURIComponent(id)}`, { done });
  },

  /** Manager view of a club on a day (HR_VIEW): who submitted, what they wrote, who has overdue tasks. */
  team(branchId: string, date: string): Promise<TeamDay> {
    return api.get<TeamDay>('/v1/work-log/team', { query: { branchId, date } });
  },

  /** Remind one employee to submit the log of a day (in-app + push; the server allows it once an hour). */
  remind(branchId: string, employeeId: string, date: string): Promise<RemindResult> {
    return api.post<RemindResult>('/v1/work-log/team/remind', { branchId, employeeId, date });
  },
};
