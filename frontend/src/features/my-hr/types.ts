/* "Của tôi" (HR SRS v1.1, S-08). Mirrors backend `dto/hr/MeViews.java`. */
import type { Punch } from '@/features/attendance/types';

export interface LeaveBalance {
  annualDays: number;
  used: number;
  remaining: number;
  compDays: number;
}

export type LeaveType = 'weekly_off' | 'annual_paid' | 'personal_paid' | 'unpaid' | 'sick_bhxh';
export type LeaveStatus = 'requested' | 'approved' | 'rejected' | 'cancelled';

export interface LeaveItem {
  id: string;
  type: LeaveType;
  from: string;
  to: string;
  /** 0.5 for a half day. */
  days: number;
  dayPart: 'full' | 'morning' | 'afternoon';
  paid: boolean;
  status: LeaveStatus;
  reason?: string;
  decidedBy?: string;
  decidedAt?: string;
  decisionNote?: string;
  canCancel: boolean;
}

export interface MyLeave {
  balance: LeaveBalance;
  items: LeaveItem[];
}

export interface MyAttendanceDay {
  date: string;
  shiftStartAt?: string;
  shiftEndAt?: string;
  sessionId?: string;
  clockInAt?: string;
  clockOutAt?: string;
  lateMinutes?: number;
  earlyLeaveMinutes?: number;
  approvalStatus?: 'pending' | 'approved' | 'rejected';
  punches: Punch[];
}

/** A punch from my own phone: selfie + GPS position. */
export interface PhonePunchInput {
  latitude: number;
  longitude: number;
  /** Accuracy reported by the browser, metres. */
  accuracy?: number;
  /** 2–5 camera frames (JPEG data URLs), checked against my registered face; the first is kept. */
  photos: string[];
  idempotencyKey: string;
}

export interface PhonePunchResult {
  punchedAt: string;
  /** The nearest club with a position — where the punch was recorded. */
  locationId: string;
  locationName: string;
  distanceMeters: number;
  /** Already recorded (same tap, or a punch within 60 s). */
  duplicate: boolean;
  clockInAt?: string;
  clockOutAt?: string;
}
