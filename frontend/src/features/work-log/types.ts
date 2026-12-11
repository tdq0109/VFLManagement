/* Shapes of the work log endpoints. Backend: dto/worklog/WorkLogViews.java. */

export type WorkLogTemplate = 'coach' | 'sale' | 'operations';
/** none = nothing saved yet for the day. */
export type WorkLogStatus = 'none' | 'draft' | 'submitted';

export interface WorkLogDay {
  date: string;
  template: WorkLogTemplate;
  /** From the day's attendance (clock-in to clock-out, or to now today); absent when not clocked in. */
  hoursWorked?: number;
  status: WorkLogStatus;
  workDone?: string;
  supportNeeded?: string;
  submittedAt?: string;
}

export interface WorkLogInput {
  date: string;
  workDone: string;
  supportNeeded: string;
}

export interface TaskItem {
  id: string;
  content: string;
  dueDate?: string;
  done: boolean;
  overdue: boolean;
}

export interface DailyPlan {
  date: string;
  template: WorkLogTemplate;
  workLogStatus: WorkLogStatus;
  overdueCount: number;
  doneToday: number;
  tasks: TaskItem[];
}

export interface TaskInput {
  content: string;
  dueDate?: string;
}
