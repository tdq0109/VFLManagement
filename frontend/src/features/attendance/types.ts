/* Attendance (HR SRS v1.1, UC-NS-08 / UC-NS-27). Mirrors backend `dto/hr/AttendanceViews.java`.
   Ids are strings, dates yyyy-MM-dd, instants ISO UTC; null fields are omitted by the backend. */

export type DeskPunchSource = 'qr' | 'kiosk_face';

export interface DeskPunchInput {
  locationId: string;
  code?: string;
  employeeId?: string;
  source: DeskPunchSource;
  /** One key per scan: resending the same key records nothing new. */
  idempotencyKey: string;
}

export interface DeskPunchResult {
  employeeId: string;
  employeeCode: string;
  fullName: string;
  punchedAt: string;
  /** Same person scanned again within 60 s (or same key) — nothing recorded. */
  duplicate: boolean;
  sessionId?: string;
  clockInAt?: string;
  clockOutAt?: string;
}

export type MonitorStatus = 'not_started' | 'missing' | 'on_time' | 'late' | 'off_shift';

export interface MonitorRow {
  employeeId: string;
  employeeCode: string;
  fullName: string;
  shiftStartAt?: string;
  shiftEndAt?: string;
  sessionId?: string;
  clockInAt?: string;
  clockOutAt?: string;
  punchCount?: number;
  lateMinutes?: number;
  earlyLeaveMinutes?: number;
  status: MonitorStatus;
  missingClockOut: boolean;
  approvalStatus?: 'pending' | 'approved' | 'rejected';
}

export interface Monitor {
  date: string;
  locationId: string;
  totalShifts: number;
  onTime: number;
  late: number;
  leftEarly: number;
  missing: number;
  notStarted: number;
  onShift: MonitorRow[];
  offShift: MonitorRow[];
}

export type PunchSource = 'face_device' | 'kiosk_face' | 'qr' | 'teaching' | 'mobile' | 'other';

export interface Punch {
  id: string;
  punchedAt: string;
  source: PunchSource;
  deviceRef?: string;
  locationId: string;
  locationName?: string;
  /** Phone punch: distance from the club when punching, metres. */
  distanceMeters?: number;
  /** Phone punch with a selfie. */
  hasPhoto?: boolean;
}

/** One line of the attendance log: per person per day only the first scan (in) and the last (out). */
export interface LogRow {
  punchId: string;
  kind: 'in' | 'out';
  punchedAt: string;
  source: PunchSource;
  deviceRef?: string;
  employeeId: string;
  employeeCode?: string;
  fullName: string;
  date: string;
  lateMinutes?: number;
  earlyLeaveMinutes?: number;
  distanceMeters?: number;
  hasPhoto?: boolean;
}

export interface LogPage {
  items: LogRow[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
}

/** Selfie of a phone punch, as a data URL. */
export interface PunchPhoto {
  photo: string;
}
