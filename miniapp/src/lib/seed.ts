// Dữ liệu mẫu cho bản giao diện. Mọi mốc thời gian tính từ `now` để lúc nào mở cũng có lịch hôm nay và các ngày tới.
// Khi nối backend thật, file này bị thay bằng lời gọi API; kiểu trong types.ts giữ nguyên.
import type { Account, ClassSession, Db, PtSession, PtStatus } from './types'
import { DAY, MIN, addDays, atMinutes, startOfDay } from './time'

export const DEMO_MEMBER_ID = 'm1'
export const DEMO_TRAINER_ID = 't1'

export const demoAccount = (role: 'member' | 'trainer'): Account =>
  role === 'member'
    ? { role, id: DEMO_MEMBER_ID, name: 'Nguyễn Minh Anh', phone: '0901234567' }
    : { role, id: DEMO_TRAINER_ID, name: 'Trần Quốc Huy', phone: '0987654321' }

export function makeSeed(now: number): Db {
  const today = startOfDay(now)
  let n = 0
  const id = (p: string) => `${p}${++n}`

  const pt = (
    memberId: string,
    trainerId: string,
    packageId: string,
    branchId: string,
    dayOffset: number,
    startMin: number,
    status: PtStatus | 'auto',
    createdBy: 'member' | 'trainer' = 'member',
    extra: Partial<PtSession> = {},
  ): PtSession => {
    const start = atMinutes(addDays(today, dayOffset), startMin)
    const end = start + 60 * MIN
    let st: PtStatus
    if (status === 'auto') st = end < now ? 'completed' : start <= now ? 'checked_in' : 'confirmed'
    else st = status
    return { id: id('s'), memberId, trainerId, packageId, branchId, start, durationMin: 60, status: st, createdBy, ...extra }
  }

  const sessions: PtSession[] = [
    // Hôm nay (trạng thái theo giờ hiện tại)
    pt('m2', 't1', 'p3', 'b1', 0, 7 * 60, 'auto', 'trainer'),
    pt('m3', 't1', 'p4', 'b1', 0, 9 * 60, 'auto'),
    pt('m2', 't1', 'p3', 'b1', 0, 17 * 60, 'auto', 'trainer'),
    pt('m4', 't2', 'p5', 'b1', 0, 10 * 60, 'auto'),
    pt('m5', 't2', 'p6', 'b1', 0, 15 * 60, 'auto'),
    // Sắp tới
    pt('m3', 't1', 'p4', 'b1', 1, 9 * 60, 'pending'),
    pt('m1', 't1', 'p1', 'b1', 1, 18 * 60, 'confirmed'),
    pt('m2', 't1', 'p3', 'b1', 2, 7 * 60 + 30, 'pending'),
    pt('m1', 't1', 'p1', 'b1', 3, 7 * 60 + 30, 'pending'),
    pt('m1', 't2', 'p2', 'b1', 4, 16 * 60, 'confirmed'),
    pt('m5', 't2', 'p6', 'b1', 1, 11 * 60, 'confirmed'),
    pt('m6', 't3', 'p7', 'b2', 1, 18 * 60, 'confirmed'),
    // Đã qua của m1
    pt('m1', 't1', 'p1', 'b1', -2, 18 * 60, 'completed'),
    pt('m1', 't1', 'p1', 'b1', -5, 18 * 60, 'completed'),
    pt('m1', 't2', 'p2', 'b1', -7, 16 * 60, 'completed'),
    pt('m1', 't1', 'p1', 'b1', -9, 7 * 60, 'cancelled'),
    pt('m1', 't1', 'p1', 'b1', -12, 18 * 60, 'cancelled', 'member', { deducted: true }),
  ]

  const classes: ClassSession[] = []
  const ghost = (k: number) => Array.from({ length: k }, (_, i) => `x${i + 1}`)
  for (let d = 0; d <= 8; d++) {
    const day = addDays(today, d)
    const dow = new Date(day).getDay()
    const add = (typeId: string, branchId: string, roomId: string, trainerId: string, startMin: number, durationMin: number, capacity: number, filled: number, extraReg: string[] = []) =>
      classes.push({
        id: id('c'), typeId, branchId, roomId, trainerId, durationMin, capacity,
        start: atMinutes(day, startMin), registered: [...ghost(filled), ...extraReg], status: 'open',
      })
    add('yoga', 'b1', 'r1', 't4', 6 * 60 + 30, 60, 20, 6 + ((d * 3) % 8))
    if (dow === 1 || dow === 3 || dow === 5) add('pilates', 'b1', 'r1', 't4', 9 * 60 + 30, 60, 20, 8 + (d % 4))
    if (dow !== 0) add('cycling', 'b1', 'r3', 't5', 17 * 60 + 30, 45, 18, d === 1 ? 18 : 9 + (d % 6))
    add('zumba', 'b1', 'r2', 't5', 18 * 60 + 30, 60, 25, d === 1 ? 20 : 12 + (d % 9), d === 1 ? ['m1'] : [])
    add('yoga', 'b1', 'r1', 't4', 19 * 60 + 30, 60, 20, 10 + (d % 7))
    add('yoga', 'b2', 'r4', 't6', 6 * 60 + 30, 60, 20, 5 + (d % 6))
    add('yoga', 'b2', 'r4', 't6', 18 * 60, 60, 20, d === 2 ? 20 : 11 + (d % 5))
    if (dow === 2 || dow === 4) add('hiit', 'b1', 'r2', 't5', 12 * 60 + 15, 45, 25, 7 + d)
  }

  return {
    policy: { canXacNhan: true, moCheckInTruocPhut: 60, anHanPhut: 15, hanHuyPhut: 720, datTruocPhut: 60 },
    branches: [
      { id: 'b1', name: 'A One Tây Hồ', address: 'Tây Hồ, Hà Nội (mẫu)', openMin: 5 * 60 + 30, closeMin: 22 * 60 },
      { id: 'b2', name: 'A One Cầu Giấy', address: 'Cầu Giấy, Hà Nội (mẫu)', openMin: 6 * 60, closeMin: 21 * 60 + 30 },
    ],
    rooms: [
      { id: 'r1', branchId: 'b1', name: 'Studio Yoga', capacity: 20 },
      { id: 'r2', branchId: 'b1', name: 'Studio Dance', capacity: 25 },
      { id: 'r3', branchId: 'b1', name: 'Phòng Cycling', capacity: 18 },
      { id: 'r4', branchId: 'b2', name: 'Studio 1', capacity: 20 },
    ],
    trainers: [
      { id: 't1', name: 'Trần Quốc Huy', title: 'HLV PT · Giảm mỡ, tăng cơ', branchId: 'b1', tone: '#7A5A28', shift: { days: [1, 2, 3, 4, 5, 6], fromMin: 6 * 60, toMin: 21 * 60 } },
      { id: 't2', name: 'Lê Thu Hà', title: 'HLV PT · Phục hồi, thể hình nữ', branchId: 'b1', tone: '#B5603A', shift: { days: [0, 1, 2, 3, 4, 5, 6], fromMin: 9 * 60, toMin: 20 * 60 } },
      { id: 't3', name: 'Phạm Đức Long', title: 'HLV PT · Sức mạnh', branchId: 'b2', tone: '#3E6B5A', shift: { days: [1, 2, 3, 4, 5], fromMin: 6 * 60, toMin: 21 * 60 } },
      { id: 't4', name: 'Nguyễn Bảo Châu', title: 'HLV Yoga · Pilates', branchId: 'b1', tone: '#5B5A86', shift: { days: [0, 1, 2, 3, 4, 5, 6], fromMin: 6 * 60, toMin: 21 * 60 } },
      { id: 't5', name: 'Võ Minh Tuấn', title: 'HLV Zumba · Cycling', branchId: 'b1', tone: '#8E3B36', shift: { days: [1, 2, 3, 4, 5, 6], fromMin: 6 * 60, toMin: 21 * 60 } },
      { id: 't6', name: 'Đinh Mai Phương', title: 'HLV Yoga', branchId: 'b2', tone: '#6B655C', shift: { days: [0, 1, 2, 3, 4, 5, 6], fromMin: 6 * 60, toMin: 21 * 60 } },
    ],
    members: [
      { id: 'm1', name: 'Nguyễn Minh Anh', phone: '0901234567', tone: '#7A5A28', groupClassUntil: today + 120 * DAY },
      { id: 'm2', name: 'Lê Hoàng Nam', phone: '0912345678', tone: '#3E6B5A', groupClassUntil: today + 60 * DAY },
      { id: 'm3', name: 'Phạm Thu Trang', phone: '0923456789', tone: '#B5603A', groupClassUntil: null },
      { id: 'm4', name: 'Vũ Đức Anh', phone: '0934567890', tone: '#5B5A86', groupClassUntil: today + 200 * DAY },
      { id: 'm5', name: 'Đỗ Khánh Linh', phone: '0945678901', tone: '#8E3B36', groupClassUntil: null },
      { id: 'm6', name: 'Hoàng Gia Bảo', phone: '0956789012', tone: '#6B655C', groupClassUntil: today + 30 * DAY },
    ],
    packages: [
      { id: 'p1', memberId: 'm1', name: 'Gói PT 24 buổi', trainerId: 't1', branchId: 'b1', total: 24, usedBase: 9, validUntil: today + 150 * DAY },
      { id: 'p2', memberId: 'm1', name: 'Gói PT 10 buổi (Thu Hà)', trainerId: 't2', branchId: 'b1', total: 10, usedBase: 6, validUntil: today + 40 * DAY },
      { id: 'p3', memberId: 'm2', name: 'Gói PT 12 buổi', trainerId: 't1', branchId: 'b1', total: 12, usedBase: 4, validUntil: today + 90 * DAY },
      { id: 'p4', memberId: 'm3', name: 'Gói PT 36 buổi', trainerId: 't1', branchId: 'b1', total: 36, usedBase: 20, validUntil: today + 200 * DAY },
      { id: 'p5', memberId: 'm4', name: 'Gói PT 12 buổi', trainerId: 't2', branchId: 'b1', total: 12, usedBase: 6, validUntil: today + 70 * DAY },
      { id: 'p6', memberId: 'm5', name: 'Gói PT 24 buổi', trainerId: 't2', branchId: 'b1', total: 24, usedBase: 3, validUntil: today + 160 * DAY },
      { id: 'p7', memberId: 'm6', name: 'Gói PT 12 buổi', trainerId: 't3', branchId: 'b2', total: 12, usedBase: 0, validUntil: today + 90 * DAY },
    ],
    classTypes: [
      { id: 'yoga', name: 'Yoga Flow', level: 'Mọi trình độ', durationMin: 60, tone: '#7A5A28' },
      { id: 'pilates', name: 'Pilates Mat', level: 'Cơ bản', durationMin: 60, tone: '#5B5A86' },
      { id: 'cycling', name: 'Cycling', level: 'Trung bình', durationMin: 45, tone: '#3E6B5A' },
      { id: 'zumba', name: 'Zumba', level: 'Mọi trình độ', durationMin: 60, tone: '#B5603A' },
      { id: 'hiit', name: 'HIIT', level: 'Nâng cao', durationMin: 45, tone: '#8E3B36' },
    ],
    pt: sessions,
    classes,
    blocks: [
      { id: id('k'), trainerId: 't1', start: atMinutes(addDays(today, 1), 12 * 60), end: atMinutes(addDays(today, 1), 14 * 60), reason: 'Nghỉ trưa' },
      { id: id('k'), trainerId: 't1', start: atMinutes(addDays(today, 3), 13 * 60), end: atMinutes(addDays(today, 3), 17 * 60), reason: 'Việc cá nhân' },
    ],
  }
}
