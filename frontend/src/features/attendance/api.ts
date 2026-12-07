import { api } from '@/lib/api';
import type { DeskPunchInput, DeskPunchResult, LogPage, Monitor, Punch, PunchPhoto } from './types';

/* The only place that knows the attendance endpoints.
     AttendanceController  @RequestMapping("/api/v1/attendance") */

const BASE = '/v1/attendance';

export const attendanceApi = {
  /** Punch at the front desk (QR / Face ID). Needs CHECKIN_PERFORM or ATTENDANCE_MANAGE at the club. */
  punchAtDesk(input: DeskPunchInput): Promise<DeskPunchResult> {
    return api.post<DeskPunchResult>(`${BASE}/punches`, input);
  },

  /** The day's shifts at one club. Needs ATTENDANCE_MANAGE at the club. */
  monitor(locationId: string, date?: string): Promise<Monitor> {
    return api.get<Monitor>(`${BASE}/monitor`, { query: { locationId, date } });
  },

  /** One employee's punches on a day, every club and source. */
  punches(locationId: string, employeeId: string, date?: string): Promise<Punch[]> {
    return api.get<Punch[]>(`${BASE}/punches`, { query: { locationId, employeeId, date } });
  },

  /** Attendance log of a club: per person per day the first and the last scan only. Newest first, paginated. */
  log(q: { locationId: string; from: string; to: string; search?: string; page: number; pageSize: number }): Promise<LogPage> {
    return api.get<LogPage>(`${BASE}/log`, { query: q });
  },

  /** Selfie of a phone punch. Needs ATTENDANCE_MANAGE at the punch's club. */
  photo(punchId: string): Promise<PunchPhoto> {
    return api.get<PunchPhoto>(`${BASE}/punches/${encodeURIComponent(punchId)}/photo`);
  },
};
