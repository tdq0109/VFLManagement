// Luật nghiệp vụ thuần (không phụ thuộc giao diện). Bám theo các luật đã chốt trong tài liệu Lịch PT và Lớp nhóm của ERP:
//  - Số buổi tính từ sổ cái: giữ chỗ (pending/confirmed/checked_in), tiêu (completed, no_show, huỷ muộn có trừ).
//  - Buổi chờ xác nhận huỷ lúc nào cũng không bị trừ; buổi đã xác nhận huỷ trước hạn thì không trừ, huỷ muộn thì trừ.
//  - Khung đặt được = ca của HLV ∩ giờ mở cửa CLB, trừ buổi PT, buổi dạy lớp, lịch chặn; bước 30 phút.
import type { ClassSession, Db, Member, Policy, PtPackage, PtSession, PtStatus } from './types'
import { MIN, atMinutes, startOfDay } from './time'

export const ACTIVE_PT: PtStatus[] = ['pending', 'confirmed', 'checked_in']

export const STATUS_LABEL: Record<PtStatus, string> = {
  pending: 'Chờ xác nhận',
  confirmed: 'Đã xác nhận',
  checked_in: 'Đã check-in',
  completed: 'Hoàn thành',
  no_show: 'Vắng',
  cancelled: 'Đã huỷ',
}

export const ptEnd = (s: Pick<PtSession, 'start' | 'durationMin'>): number => s.start + s.durationMin * MIN
export const classEnd = (c: Pick<ClassSession, 'start' | 'durationMin'>): number => c.start + c.durationMin * MIN

export function overlaps(aStart: number, aEnd: number, bStart: number, bEnd: number): boolean {
  return aStart < bEnd && bStart < aEnd
}

// ── Gói PT ────────────────────────────────────────────────────────────────────

export interface Balance {
  total: number
  used: number
  reserved: number
  remaining: number
}

export function packageBalance(pkg: PtPackage, sessions: PtSession[]): Balance {
  const mine = sessions.filter((s) => s.packageId === pkg.id)
  const used =
    pkg.usedBase +
    mine.filter((s) => s.status === 'completed' || s.status === 'no_show' || (s.status === 'cancelled' && s.deducted)).length
  const reserved = mine.filter((s) => ACTIVE_PT.includes(s.status)).length
  return { total: pkg.total, used, reserved, remaining: Math.max(0, pkg.total - used - reserved) }
}

/** Gói PT dùng được ở thời điểm `at`: còn hạn và còn buổi. */
export function usablePackages(db: Db, memberId: string, at: number): PtPackage[] {
  return db.packages.filter(
    (p) => p.memberId === memberId && p.validUntil >= at && packageBalance(p, db.pt).remaining > 0,
  )
}

// ── Lịch bận ─────────────────────────────────────────────────────────────────

export type BusyReason = 'busy' | 'blocked'

export function trainerBusy(
  db: Db,
  trainerId: string,
  start: number,
  end: number,
  ignore?: { ptId?: string; classId?: string },
): BusyReason | null {
  for (const s of db.pt) {
    if (s.trainerId !== trainerId || !ACTIVE_PT.includes(s.status) || s.id === ignore?.ptId) continue
    if (overlaps(start, end, s.start, ptEnd(s))) return 'busy'
  }
  for (const c of db.classes) {
    if (c.trainerId !== trainerId || c.status !== 'open' || c.id === ignore?.classId) continue
    if (overlaps(start, end, c.start, classEnd(c))) return 'busy'
  }
  for (const b of db.blocks) {
    if (b.trainerId === trainerId && overlaps(start, end, b.start, b.end)) return 'blocked'
  }
  return null
}

export function memberBusy(db: Db, memberId: string, start: number, end: number, ignorePtId?: string): boolean {
  for (const s of db.pt) {
    if (s.memberId !== memberId || !ACTIVE_PT.includes(s.status) || s.id === ignorePtId) continue
    if (overlaps(start, end, s.start, ptEnd(s))) return true
  }
  for (const c of db.classes) {
    if (c.status !== 'open' || !c.registered.includes(memberId)) continue
    if (overlaps(start, end, c.start, classEnd(c))) return true
  }
  return false
}

// ── Khung đặt PT ─────────────────────────────────────────────────────────────

export interface Slot {
  start: number
  free: boolean
  reason?: 'past' | 'busy' | 'blocked' | 'mine'
}

export interface SlotOptions {
  trainerId: string
  day: number
  durationMin: number
  now: number
  /** Chỉ khung bắt đầu sau now + leadMin. Hội viên dùng policy.datTruocPhut, HLV dùng 0. */
  leadMin: number
  memberId?: string
  ignorePtId?: string
  stepMin?: number
}

export function genSlots(db: Db, o: SlotOptions): Slot[] {
  const trainer = db.trainers.find((t) => t.id === o.trainerId)
  if (!trainer) return []
  const branch = db.branches.find((b) => b.id === trainer.branchId)
  if (!branch) return []
  const dow = new Date(o.day).getDay()
  if (!trainer.shift.days.includes(dow)) return []
  const from = Math.max(trainer.shift.fromMin, branch.openMin)
  const to = Math.min(trainer.shift.toMin, branch.closeMin)
  const step = o.stepMin ?? 30
  const day = startOfDay(o.day)
  const out: Slot[] = []
  for (let m = from; m + o.durationMin <= to; m += step) {
    const start = atMinutes(day, m)
    const end = start + o.durationMin * MIN
    if (start < o.now + o.leadMin * MIN) {
      out.push({ start, free: false, reason: 'past' })
      continue
    }
    const busy = trainerBusy(db, o.trainerId, start, end, { ptId: o.ignorePtId })
    if (busy) {
      out.push({ start, free: false, reason: busy })
      continue
    }
    if (o.memberId && memberBusy(db, o.memberId, start, end, o.ignorePtId)) {
      out.push({ start, free: false, reason: 'mine' })
      continue
    }
    out.push({ start, free: true })
  }
  return out
}

// ── Huỷ / đổi lịch / check-in / vắng ─────────────────────────────────────────

export interface CancelOutcome {
  /** Huỷ không mất buổi. */
  free: boolean
  deadline: number
}

export function cancelOutcome(s: PtSession, now: number, policy: Policy): CancelOutcome {
  const deadline = s.start - policy.hanHuyPhut * MIN
  // Buổi chờ xác nhận chưa được duyệt nên huỷ lúc nào cũng không tính huỷ muộn.
  if (s.status === 'pending') return { free: true, deadline }
  return { free: now <= deadline, deadline }
}

export const canCancelPt = (s: PtSession, now: number): boolean =>
  (s.status === 'pending' || s.status === 'confirmed') && s.start > now

export const canReschedulePt = (s: PtSession, now: number, policy: Policy): boolean =>
  (s.status === 'pending' || s.status === 'confirmed') && s.start > now && cancelOutcome(s, now, policy).free

/** Check-in mở từ (giờ tập − mở check-in) đến (giờ tập + ân hạn). Check-in do lễ tân / thiết bị ghi. */
export const checkInWindow = (s: PtSession, policy: Policy): { from: number; to: number } => ({
  from: s.start - policy.moCheckInTruocPhut * MIN,
  to: s.start + policy.anHanPhut * MIN,
})

/** Chỉ ghi vắng khi buổi đã xác nhận và qua hết thời gian ân hạn. */
export const canMarkNoShow = (s: PtSession, now: number, policy: Policy): boolean =>
  s.status === 'confirmed' && now > s.start + policy.anHanPhut * MIN

// ── Lớp nhóm ─────────────────────────────────────────────────────────────────

export const classSpots = (c: ClassSession): number => Math.max(0, c.capacity - c.registered.length)

export type ClassBlock = 'no_entitlement' | 'full' | 'already' | 'started' | 'conflict' | 'cancelled'

export const CLASS_BLOCK_TEXT: Record<ClassBlock, string> = {
  no_entitlement: 'Gói hiện tại chưa có quyền lợi lớp nhóm',
  full: 'Lớp đã hết chỗ',
  already: 'Đã đăng ký lớp này',
  started: 'Lớp đã bắt đầu',
  conflict: 'Trùng với lịch khác của hội viên',
  cancelled: 'Buổi lớp đã bị huỷ',
}

export function classEligibility(db: Db, member: Member, c: ClassSession, now: number): { ok: true } | { ok: false; reason: ClassBlock } {
  if (c.status === 'cancelled') return { ok: false, reason: 'cancelled' }
  if (c.registered.includes(member.id)) return { ok: false, reason: 'already' }
  if (c.start <= now) return { ok: false, reason: 'started' }
  if (member.groupClassUntil === null || member.groupClassUntil < c.start) return { ok: false, reason: 'no_entitlement' }
  if (classSpots(c) === 0) return { ok: false, reason: 'full' }
  if (memberBusy(db, member.id, c.start, classEnd(c))) return { ok: false, reason: 'conflict' }
  return { ok: true }
}

/** Kiểm tra khi HLV mở buổi lớp mới. Trả về câu báo lỗi hoặc null. */
export function classConflict(
  db: Db,
  p: { trainerId: string; roomId: string; start: number; end: number; ignoreClassId?: string },
): string | null {
  const busy = trainerBusy(db, p.trainerId, p.start, p.end, { classId: p.ignoreClassId })
  if (busy === 'busy') return 'Bạn đã có buổi PT hoặc lớp khác trong khung giờ này'
  if (busy === 'blocked') return 'Khung giờ này nằm trong lịch chặn của bạn'
  for (const c of db.classes) {
    if (c.id === p.ignoreClassId || c.roomId !== p.roomId || c.status !== 'open') continue
    if (overlaps(p.start, p.end, c.start, classEnd(c))) return 'Phòng đã có lớp khác trong khung giờ này'
  }
  return null
}

/** GIẢ ĐỊNH, cần Business chốt: hội viên chỉ huỷ đăng ký lớp được trước giờ học bấy nhiêu phút. */
export const CLASS_CANCEL_MIN = 120

export const canCancelClassReg = (c: ClassSession, now: number): boolean =>
  c.status === 'open' && c.start - CLASS_CANCEL_MIN * MIN > now
