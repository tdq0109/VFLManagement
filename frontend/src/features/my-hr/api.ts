import { api } from '@/lib/api';
import type { PunchPhoto } from '@/features/attendance/types';
import type { MyAttendanceDay, MyLeave, PhonePunchInput, PhonePunchResult } from './types';

/* The only place that knows the "Của tôi" endpoints.
     MeController  @RequestMapping("/api/v1/me")
   Registering a day off / a leave request and cancelling go through the leave endpoints of features/nhan-vien,
   which accept own requests without HR_VIEW. */

const BASE = '/v1/me';

export const myHrApi = {
  leave(): Promise<MyLeave> {
    return api.get<MyLeave>(`${BASE}/leave-requests`);
  },

  attendance(date?: string): Promise<MyAttendanceDay> {
    return api.get<MyAttendanceDay>(`${BASE}/attendance`, { query: { date } });
  },

  /** Punch in / out on my phone: accepted within the radius of the nearest club that has a position. */
  punch(input: PhonePunchInput): Promise<PhonePunchResult> {
    return api.post<PhonePunchResult>(`${BASE}/attendance/punches`, input);
  },

  /** Selfie of one of my phone punches. */
  photo(punchId: string): Promise<PunchPhoto> {
    return api.get<PunchPhoto>(`${BASE}/attendance/punches/${encodeURIComponent(punchId)}/photo`);
  },
};
