import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import type { PtSession, Role } from '../lib/types'
import { canMarkNoShow, cancelOutcome, canReschedulePt, checkInWindow } from '../lib/rules'
import { fmtCountdown, fmtDate, fmtRange, fmtTime, relDay } from '../lib/time'
import { useStore } from '../store'
import { Avatar, Button, Note, Row, Sheet, StatusChip } from './kit'

/** Thẻ một buổi PT, dùng chung cho hội viên và HLV; nút thao tác đổi theo vai trò và trạng thái. */
export function PtCard({ s, role }: { s: PtSession; role: Role }) {
  const st = useStore()
  const nav = useNavigate()
  const { db, now } = st
  const [cancelOpen, setCancelOpen] = useState(false)
  const trainer = db.trainers.find((t) => t.id === s.trainerId)
  const member = db.members.find((m) => m.id === s.memberId)
  const branch = db.branches.find((b) => b.id === s.branchId)
  const other = role === 'member' ? trainer : member
  const who = role === 'member' ? trainer?.name : member?.name
  const out = cancelOutcome(s, now, db.policy)
  const live = s.status === 'pending' || s.status === 'confirmed'
  const win = checkInWindow(s, db.policy)

  const run = <T,>(r: { ok: true; value: T } | { ok: false; error: string }, okText: string) =>
    r.ok ? st.say(okText) : st.say(r.error, 'bad')

  const doCancel = () => {
    const r = st.cancelPt(s.id, role)
    setCancelOpen(false)
    if (!r.ok) return st.say(r.error, 'bad')
    st.say(r.value.deducted ? 'Đã huỷ. Buổi này bị trừ vì huỷ muộn' : 'Đã huỷ buổi tập')
  }

  return (
    <div className="card">
      <div className="row">
        <div className="timebox">
          <strong>{fmtTime(s.start)}</strong>
          <span>{s.durationMin} phút</span>
        </div>
        <div className="grow">
          <div className="row" style={{ gap: 8 }}>
            {other && <Avatar name={other.name} tone={'tone' in other ? other.tone : undefined} size={30} />}
            <div className="grow">
              <strong className="ellipsis" style={{ display: 'block' }}>{who}</strong>
              <span className="muted small">{relDay(s.start, now)} · {branch?.name}</span>
            </div>
          </div>
        </div>
        <StatusChip status={s.status} />
      </div>

      {s.note && <p className="muted small" style={{ marginTop: 8 }}>Ghi chú: {s.note}</p>}
      {s.status === 'cancelled' && s.deducted && <p className="small" style={{ marginTop: 8, color: 'var(--bad)' }}>Huỷ muộn, bị trừ 1 buổi</p>}

      {role === 'member' && live && (
        <div className="actions">
          <Button kind="ghost" small onClick={() => nav(`/dat-pt?doi=${s.id}`)} disabled={!canReschedulePt(s, now, db.policy)}>Đổi lịch</Button>
          <Button kind="danger" small onClick={() => setCancelOpen(true)}>Huỷ buổi</Button>
        </div>
      )}
      {role === 'member' && live && !canReschedulePt(s, now, db.policy) && (
        <p className="muted small" style={{ marginTop: 8 }}>Đã quá hạn đổi lịch. Cần đổi thì nhắn HLV.</p>
      )}

      {role === 'trainer' && (
        <>
          {s.status === 'pending' && (
            <div className="actions">
              <Button small onClick={() => run(st.confirmPt(s.id), 'Đã xác nhận buổi tập')}>Xác nhận</Button>
              <Button kind="danger" small onClick={() => setCancelOpen(true)}>Từ chối</Button>
            </div>
          )}
          {s.status === 'confirmed' && (
            <>
              <div className="actions">
                {/* Trong sản phẩm thật, check-in do máy chấm khuôn mặt ghi nhận; nút này chỉ để chạy thử. */}
                <Button kind="soft" small onClick={() => run(st.simulateCheckIn(s.id), 'Đã ghi nhận khách check-in (demo)')}>Giả lập check-in</Button>
                <Button kind="ghost" small onClick={() => run(st.noShowPt(s.id), 'Đã ghi vắng')} disabled={!canMarkNoShow(s, now, db.policy)}>Vắng</Button>
                <Button kind="danger" small onClick={() => setCancelOpen(true)}>Huỷ</Button>
              </div>
              <p className="muted small" style={{ marginTop: 8 }}>
                {now < win.from ? `Mở check-in sau ${fmtCountdown(win.from - now)}. ` : ''}
                Hoàn thành được khi khách đã check-in; ghi vắng sau giờ tập {db.policy.anHanPhut} phút.
              </p>
            </>
          )}
          {s.status === 'checked_in' && (
            <div className="actions">
              <Button small onClick={() => run(st.completePt(s.id), 'Đã hoàn thành buổi tập')}>Hoàn thành buổi tập</Button>
            </div>
          )}
        </>
      )}

      <Sheet open={cancelOpen} title={role === 'trainer' && s.status === 'pending' ? 'Từ chối buổi này?' : 'Huỷ buổi tập?'} onClose={() => setCancelOpen(false)}>
        <Row label="Buổi tập" value={`${fmtRange(s.start, s.durationMin)} · ${fmtDate(s.start)}`} />
        <Row label={role === 'member' ? 'HLV' : 'Hội viên'} value={who ?? ''} />
        <div style={{ marginTop: 12 }}>
          {role === 'trainer' ? (
            <Note>HLV huỷ thì hội viên không bị trừ buổi.</Note>
          ) : out.free ? (
            <Note>Huỷ lúc này không mất buổi.</Note>
          ) : (
            <Note tone="warn">Đã quá hạn huỷ miễn phí ({db.policy.hanHuyPhut / 60} giờ trước giờ tập). Huỷ bây giờ sẽ bị trừ 1 buổi.</Note>
          )}
        </div>
        <div className="actions">
          <Button kind="ghost" onClick={() => setCancelOpen(false)}>Giữ lại</Button>
          <Button kind="danger" onClick={doCancel}>Xác nhận huỷ</Button>
        </div>
      </Sheet>
    </div>
  )
}
