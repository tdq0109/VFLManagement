import { describe, expect, it } from 'vitest'
import { makeSeed, DEMO_MEMBER_ID, DEMO_TRAINER_ID } from './seed'
import { MIN, DAY, startOfDay, atMinutes } from './time'
import {
  CLASS_CANCEL_MIN, canCancelClassReg, canMarkNoShow, canReschedulePt, cancelOutcome, classConflict,
  classEligibility, genSlots, memberBusy, packageBalance, trainerBusy, usablePackages,
} from './rules'

// Cố định "bây giờ" = 10:00 sáng thứ Hai để kết quả không phụ thuộc giờ chạy test.
const NOW = (() => { const d = new Date(); d.setHours(10, 0, 0, 0); return d.getTime() })()
const db = () => makeSeed(NOW)

describe('gói PT', () => {
  it('còn lại = tổng - đã dùng - đã đặt', () => {
    const d = db()
    for (const p of d.packages) {
      const b = packageBalance(p, d.pt)
      expect(b.remaining).toBe(b.total - b.used - b.reserved)
      expect(b.remaining).toBeGreaterThanOrEqual(0)
    }
  })
  it('không dùng được gói hết hạn', () => {
    const d = db()
    const far = NOW + 800 * DAY
    expect(usablePackages(d, DEMO_MEMBER_ID, far)).toHaveLength(0)
  })
})

describe('huỷ / đổi lịch PT', () => {
  const mk = (status: 'pending' | 'confirmed', hoursAhead: number) => ({
    id: 'x', memberId: 'm1', trainerId: 't1', branchId: 'b1', packageId: 'p1', start: NOW + hoursAhead * 60 * MIN,
    durationMin: 60, status, createdBy: 'member' as const,
  })
  it('buổi chờ xác nhận huỷ lúc nào cũng miễn phí', () => {
    const d = db()
    expect(cancelOutcome(mk('pending', 1), NOW, d.policy).free).toBe(true)
  })
  it('buổi đã xác nhận: trước hạn miễn phí, sát giờ thì mất buổi', () => {
    const d = db()
    expect(cancelOutcome(mk('confirmed', 48), NOW, d.policy).free).toBe(true)
    expect(cancelOutcome(mk('confirmed', 2), NOW, d.policy).free).toBe(false)
  })
  it('chỉ đổi lịch được khi còn trong hạn miễn phí', () => {
    const d = db()
    expect(canReschedulePt(mk('confirmed', 48), NOW, d.policy)).toBe(true)
    expect(canReschedulePt(mk('confirmed', 2), NOW, d.policy)).toBe(false)
  })
  it('chỉ ghi vắng sau khi qua hạn', () => {
    const d = db()
    const s = mk('confirmed', 1)
    expect(canMarkNoShow(s, NOW, d.policy)).toBe(false)
    expect(canMarkNoShow(s, s.start + (d.policy.anHanPhut + 1) * MIN, d.policy)).toBe(true)
  })
})

describe('khung giờ trống', () => {
  it('không có khung quá khứ và không trùng lịch', () => {
    const d = db()
    const day = startOfDay(NOW)
    const slots = genSlots(d, { trainerId: DEMO_TRAINER_ID, day, durationMin: 60, now: NOW, leadMin: d.policy.datTruocPhut })
    for (const s of slots) {
      if (s.start < NOW + d.policy.datTruocPhut * MIN) expect(s.free).toBe(false)
      if (s.free) expect(trainerBusy(d, DEMO_TRAINER_ID, s.start, s.start + 60 * MIN)).toBeNull()
    }
  })
  it('ngày HLV nghỉ không có khung', () => {
    const d = db()
    const t = d.trainers.find((x) => x.id === DEMO_TRAINER_ID)!
    let day = startOfDay(NOW)
    while (t.shift.days.includes(new Date(day).getDay())) day += DAY
    expect(genSlots(d, { trainerId: t.id, day, durationMin: 60, now: NOW, leadMin: 0 })).toEqual([])
  })
})

describe('lớp nhóm', () => {
  it('hội viên không có quyền lợi không đăng ký được', () => {
    const d = db()
    const m = d.members.find((x) => x.groupClassUntil === null)
    const c = d.classes.find((x) => x.status === 'open' && x.start > NOW)!
    if (m) expect(classEligibility(d, m, c, NOW)).toEqual({ ok: false, reason: 'no_entitlement' })
  })
  it('lớp đầy báo hết chỗ, lớp đã đăng ký báo đã đăng ký', () => {
    const d = db()
    const m = d.members.find((x) => x.groupClassUntil)!
    const full = d.classes.find((c) => c.registered.length >= c.capacity && c.start > NOW && !c.registered.includes(m.id))
    if (full) expect(classEligibility(d, m, full, NOW)).toMatchObject({ ok: false })
    const mine = d.classes.find((c) => c.registered.includes(m.id) && c.start > NOW)
    if (mine) expect(classEligibility(d, m, mine, NOW)).toEqual({ ok: false, reason: 'already' })
  })
  it('hạn huỷ đăng ký lớp', () => {
    const d = db()
    const c = { ...d.classes[0], status: 'open' as const }
    expect(canCancelClassReg({ ...c, start: NOW + (CLASS_CANCEL_MIN + 5) * MIN }, NOW)).toBe(true)
    expect(canCancelClassReg({ ...c, start: NOW + (CLASS_CANCEL_MIN - 5) * MIN }, NOW)).toBe(false)
  })
  it('mở lớp trùng phòng hoặc trùng HLV bị chặn', () => {
    const d = db()
    const c = d.classes.find((x) => x.status === 'open' && x.start > NOW)!
    const end = c.start + c.durationMin * MIN
    expect(classConflict(d, { trainerId: c.trainerId, roomId: 'khác', start: c.start, end })).toMatch(/PT hoặc lớp/)
    expect(classConflict(d, { trainerId: 'khác', roomId: c.roomId, start: c.start, end })).toMatch(/Phòng/)
    expect(classConflict(d, { trainerId: 'khác', roomId: 'khác', start: atMinutes(startOfDay(NOW) + 400 * DAY, 600), end: atMinutes(startOfDay(NOW) + 400 * DAY, 660) })).toBeNull()
  })
  it('hội viên bận PT không đăng ký lớp trùng giờ', () => {
    const d = db()
    const s = d.pt.find((x) => x.status === 'confirmed' && x.start > NOW)!
    expect(memberBusy(d, s.memberId, s.start, s.start + 30 * MIN)).toBe(true)
  })
})
