import { api } from '@/lib/api';

/* Front-desk account of a club (V87). Backend: DeskController (/api/v1/desk). Only the desk account
   itself may call these; a personal account gets 403. */

/** A receptionist with a shift at this club now (or starting within 30 minutes). */
export interface OnShift {
  employeeId: string;
  name: string;
  shiftStart: string;
  shiftEnd: string;
}

/** Receptionist on duty on this computer until `until` (end of their shift). */
export interface DeskOperator {
  employeeId: string;
  name: string;
  until: string;
}

export interface DeskRoster {
  locationId: string;
  locationName: string;
  operator: DeskOperator | null;
  onShift: OnShift[];
}

export interface DeskStarted {
  /** Goes back in the X-Desk-Operator header (lib/api/deskOperator.ts). */
  token: string;
  operator: DeskOperator;
}

const BASE = '/v1/desk';

export const deskApi = {
  roster(): Promise<DeskRoster> {
    return api.get<DeskRoster>(`${BASE}/roster`);
  },

  /** The receptionist types their own login at the start of the shift. */
  start(login: string, password: string): Promise<DeskStarted> {
    return api.post<DeskStarted>(`${BASE}/operator`, { login, password });
  },

  end(): Promise<void> {
    return api.delete<void>(`${BASE}/operator`);
  },
};
