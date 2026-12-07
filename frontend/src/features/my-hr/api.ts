import { api } from '@/lib/api';
import type { MyAttendanceDay, MyLeave } from './types';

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
};
