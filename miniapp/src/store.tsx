// Kho trạng thái của A One. Toàn bộ thao tác đi qua đây để luật nghiệp vụ nằm một chỗ (rules.ts).
// Bản này giữ dữ liệu trong bộ nhớ; khi nối backend, mỗi hàm dưới đây thành một lời gọi API.
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import type { Account, Block, ClassSession, Db, PtSession } from './lib/types'
import { demoAccount, makeSeed } from './lib/seed'
import { IS_PREVIEW } from './lib/zalo'
import { MIN } from './lib/time'
import {
  CLASS_CANCEL_MIN, ACTIVE_PT, canCancelClassReg, canMarkNoShow, canReschedulePt, cancelOutcome,
  classConflict, classEligibility, CLASS_BLOCK_TEXT, memberBusy, packageBalance, ptEnd, trainerBusy,
} from './lib/rules'

export type Result<T = undefined> = { ok: true; value: T } | { ok: false; error: string }
const ok = <T,>(value: T): Result<T> => ({ ok: true, value })
const fail = (error: string): Result<never> => ({ ok: false, error })

interface Toast {
  id: number
  text: string
  tone: 'ok' | 'bad'
}

export interface BookInput {
  memberId: string
  trainerId: string
  packageId: string
  start: number
  durationMin: number
  by: 'member' | 'trainer'
  note?: string
}

export interface ClassInput {
  typeId: string
  roomId: string
  trainerId: string
  start: number
  durationMin: number
  capacity: number
}

interface Store {
  db: Db
  now: number
  account: Account | null
  toasts: Toast[]
  login: (a: Account) => void
  logout: () => void
  reset: () => void
  say: (text: string, tone?: 'ok' | 'bad') => void
  // PT
  bookPt: (i: BookInput) => Result<PtSession>
  reschedulePt: (id: string, start: number, by: 'member' | 'trainer') => Result
  cancelPt: (id: string, by: 'member' | 'trainer') => Result<{ deducted: boolean }>
  confirmPt: (id: string) => Result
  simulateCheckIn: (id: string) => Result
  completePt: (id: string) => Result
  noShowPt: (id: string) => Result
  // Lớp nhóm
  registerClass: (classId: string, memberId: string) => Result
  cancelClassReg: (classId: string, memberId: string, by: 'member' | 'trainer') => Result
  createClass: (i: ClassInput) => Result<ClassSession>
  cancelClassSession: (id: string) => Result
  // Lịch chặn
  addBlock: (b: Omit<Block, 'id'>) => Result<Block>
  removeBlock: (id: string) => Result
}

const Ctx = createContext<Store | null>(null)

export function useStore(): Store {
  const s = useContext(Ctx)
  if (!s) throw new Error('useStore ngoài StoreProvider')
  return s
}

export function StoreProvider({ children }: { children: ReactNode }) {
  const [db, setDb] = useState<Db>(() => makeSeed(Date.now()))
  const [now, setNow] = useState(() => Date.now())
  const [account, setAccount] = useState<Account | null>(() => {
    // Chỉ bản xem thử: ?as=member|trainer vào thẳng tài khoản mẫu (tiện chụp màn hình, chia sẻ liên kết).
    if (!IS_PREVIEW) return null
    const as = new URLSearchParams(location.search).get('as')
    return as === 'member' || as === 'trainer' ? demoAccount(as) : null
  })
  const [toasts, setToasts] = useState<Toast[]>([])
  const dbRef = useRef(db)
  dbRef.current = db
  const nowRef = useRef(now)
  nowRef.current = now
  const seq = useRef(1000)

  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), 30_000)
    return () => clearInterval(t)
  }, [])

  const say = useCallback((text: string, tone: 'ok' | 'bad' = 'ok') => {
    const id = ++seq.current
    setToasts((l) => [...l, { id, text, tone }])
    setTimeout(() => setToasts((l) => l.filter((x) => x.id !== id)), 3200)
  }, [])

  const commit = useCallback((fn: (d: Db) => Db) => {
    const next = fn(dbRef.current)
    dbRef.current = next
    setDb(next)
  }, [])

  const patchPt = useCallback(
    (id: string, patch: Partial<PtSession>) =>
      commit((d) => ({ ...d, pt: d.pt.map((s) => (s.id === id ? { ...s, ...patch } : s)) })),
    [commit],
  )
  const patchClass = useCallback(
    (id: string, fn: (c: ClassSession) => ClassSession) =>
      commit((d) => ({ ...d, classes: d.classes.map((c) => (c.id === id ? fn(c) : c)) })),
    [commit],
  )

  const store = useMemo<Store>(() => {
    const nid = (p: string) => `${p}${++seq.current}`

    const bookPt: Store['bookPt'] = (i) => {
      const d = dbRef.current
      const now0 = nowRef.current
      const pkg = d.packages.find((p) => p.id === i.packageId)
      if (!pkg || pkg.memberId !== i.memberId) return fail('Không tìm thấy gói PT của hội viên')
      if (pkg.validUntil < i.start) return fail('Gói PT hết hạn trước ngày tập này')
      if (packageBalance(pkg, d.pt).remaining <= 0) return fail('Gói PT đã hết buổi')
      const end = i.start + i.durationMin * MIN
      if (i.start <= now0) return fail('Không đặt được giờ đã qua')
      const busy = trainerBusy(d, i.trainerId, i.start, end)
      if (busy === 'busy') return fail('HLV đã có lịch khác trong khung giờ này')
      if (busy === 'blocked') return fail('HLV không nhận lịch trong khung giờ này')
      if (memberBusy(d, i.memberId, i.start, end)) return fail('Hội viên đã có lịch khác trong khung giờ này')
      const status = i.by === 'trainer' || !d.policy.canXacNhan ? 'confirmed' : 'pending'
      const s: PtSession = {
        id: nid('s'), memberId: i.memberId, trainerId: i.trainerId, packageId: pkg.id, branchId: pkg.branchId,
        start: i.start, durationMin: i.durationMin, status, createdBy: i.by, note: i.note,
      }
      commit((x) => ({ ...x, pt: [...x.pt, s] }))
      return ok(s)
    }

    const reschedulePt: Store['reschedulePt'] = (id, start, by) => {
      const d = dbRef.current
      const now0 = nowRef.current
      const s = d.pt.find((x) => x.id === id)
      if (!s) return fail('Không tìm thấy buổi tập')
      if (by === 'member' && !canReschedulePt(s, now0, d.policy)) {
        return fail('Đã quá hạn đổi lịch. Hãy liên hệ HLV hoặc lễ tân')
      }
      if (start <= now0) return fail('Không đặt được giờ đã qua')
      const end = start + s.durationMin * MIN
      const busy = trainerBusy(d, s.trainerId, start, end, { ptId: s.id })
      if (busy === 'busy') return fail('HLV đã có lịch khác trong khung giờ này')
      if (busy === 'blocked') return fail('HLV không nhận lịch trong khung giờ này')
      if (memberBusy(d, s.memberId, start, end, s.id)) return fail('Hội viên đã có lịch khác trong khung giờ này')
      patchPt(id, { start })
      return ok(undefined)
    }

    const cancelPt: Store['cancelPt'] = (id, by) => {
      const d = dbRef.current
      const now0 = nowRef.current
      const s = d.pt.find((x) => x.id === id)
      if (!s || (s.status !== 'pending' && s.status !== 'confirmed')) return fail('Buổi này không huỷ được')
      if (s.start <= now0) return fail('Buổi tập đã bắt đầu')
      // HLV huỷ thì hội viên không bị trừ buổi (quyết định Q70).
      const deducted = by === 'member' && !cancelOutcome(s, now0, d.policy).free
      patchPt(id, { status: 'cancelled', deducted })
      return ok({ deducted })
    }

    const confirmPt: Store['confirmPt'] = (id) => {
      const s = dbRef.current.pt.find((x) => x.id === id)
      if (!s || s.status !== 'pending') return fail('Buổi này không ở trạng thái chờ xác nhận')
      patchPt(id, { status: 'confirmed' })
      return ok(undefined)
    }

    const simulateCheckIn: Store['simulateCheckIn'] = (id) => {
      const s = dbRef.current.pt.find((x) => x.id === id)
      if (!s || s.status !== 'confirmed') return fail('Chỉ buổi đã xác nhận mới check-in được')
      patchPt(id, { status: 'checked_in' })
      return ok(undefined)
    }

    const completePt: Store['completePt'] = (id) => {
      const s = dbRef.current.pt.find((x) => x.id === id)
      // Hoàn thành chỉ từ trạng thái đã check-in (quyết định Q68); sửa sai đi qua quản lý.
      if (!s || s.status !== 'checked_in') return fail('Khách chưa check-in nên chưa hoàn thành được buổi này')
      patchPt(id, { status: 'completed' })
      return ok(undefined)
    }

    const noShowPt: Store['noShowPt'] = (id) => {
      const d = dbRef.current
      const s = d.pt.find((x) => x.id === id)
      if (!s || !canMarkNoShow(s, nowRef.current, d.policy)) {
        return fail(`Chỉ ghi vắng sau giờ tập ${d.policy.anHanPhut} phút`)
      }
      patchPt(id, { status: 'no_show' })
      return ok(undefined)
    }

    const registerClass: Store['registerClass'] = (classId, memberId) => {
      const d = dbRef.current
      const c = d.classes.find((x) => x.id === classId)
      const m = d.members.find((x) => x.id === memberId)
      if (!c || !m) return fail('Không tìm thấy lớp hoặc hội viên')
      const e = classEligibility(d, m, c, nowRef.current)
      if (!e.ok) return fail(CLASS_BLOCK_TEXT[e.reason])
      patchClass(classId, (x) => ({ ...x, registered: [...x.registered, memberId] }))
      return ok(undefined)
    }

    const cancelClassReg: Store['cancelClassReg'] = (classId, memberId, by) => {
      const d = dbRef.current
      const c = d.classes.find((x) => x.id === classId)
      if (!c || !c.registered.includes(memberId)) return fail('Chưa đăng ký lớp này')
      if (by === 'member' && !canCancelClassReg(c, nowRef.current)) {
        return fail(`Chỉ huỷ được trước giờ học ${CLASS_CANCEL_MIN / 60} giờ`)
      }
      patchClass(classId, (x) => ({ ...x, registered: x.registered.filter((r) => r !== memberId) }))
      return ok(undefined)
    }

    const createClass: Store['createClass'] = (i) => {
      const d = dbRef.current
      const room = d.rooms.find((r) => r.id === i.roomId)
      if (!room) return fail('Chưa chọn phòng')
      if (i.start <= nowRef.current) return fail('Không mở được lớp ở giờ đã qua')
      if (i.capacity < 1 || i.capacity > room.capacity) return fail(`Sức chứa tối đa của phòng là ${room.capacity}`)
      const conflict = classConflict(d, { trainerId: i.trainerId, roomId: i.roomId, start: i.start, end: i.start + i.durationMin * MIN })
      if (conflict) return fail(conflict)
      const c: ClassSession = { id: nid('c'), ...i, branchId: room.branchId, registered: [], status: 'open' }
      commit((x) => ({ ...x, classes: [...x.classes, c] }))
      return ok(c)
    }

    const cancelClassSession: Store['cancelClassSession'] = (id) => {
      const c = dbRef.current.classes.find((x) => x.id === id)
      if (!c || c.status !== 'open') return fail('Buổi lớp không huỷ được')
      patchClass(id, (x) => ({ ...x, status: 'cancelled' }))
      return ok(undefined)
    }

    const addBlock: Store['addBlock'] = (b) => {
      const d = dbRef.current
      if (b.end <= b.start) return fail('Giờ kết thúc phải sau giờ bắt đầu')
      if (b.end <= nowRef.current) return fail('Không chặn được khung giờ đã qua')
      const clash = d.pt.find((s) => s.trainerId === b.trainerId && ACTIVE_PT.includes(s.status) && s.start < b.end && b.start < ptEnd(s))
      if (clash) return fail('Khung này đã có buổi PT. Hãy đổi lịch hoặc huỷ buổi đó trước')
      const blk: Block = { ...b, id: nid('k') }
      commit((x) => ({ ...x, blocks: [...x.blocks, blk] }))
      return ok(blk)
    }

    const removeBlock: Store['removeBlock'] = (id) => {
      commit((x) => ({ ...x, blocks: x.blocks.filter((b) => b.id !== id) }))
      return ok(undefined)
    }

    return {
      db, now, account, toasts, say,
      login: setAccount,
      logout: () => setAccount(null),
      reset: () => commit(() => makeSeed(Date.now())),
      bookPt, reschedulePt, cancelPt, confirmPt, simulateCheckIn, completePt, noShowPt,
      registerClass, cancelClassReg, createClass, cancelClassSession, addBlock, removeBlock,
    }
  }, [db, now, account, toasts, say, commit, patchPt, patchClass])

  return <Ctx.Provider value={store}>{children}</Ctx.Provider>
}
