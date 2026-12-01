import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ACTIVE_PT, classEnd, ptEnd, trainerBusy } from '../lib/rules'
import { DAY, MIN, atMinutes, fmtDate, fmtMinutes, fmtRange, fmtTime, minutesOfDay, sameDay, startOfDay } from '../lib/time'
import { useStore } from '../store'
import { Avatar, Button, DateStrip, Empty, Note, Page, Row, Section, Sheet, nextDays } from '../ui/kit'
import { PtCard } from '../ui/PtCard'
import { ClassCard } from './Classes'

export function TrainerToday() {
  const { db, now, account } = useStore()
  const nav = useNavigate()
  const id = account!.id
  const mine = db.pt.filter((s) => s.trainerId === id)
  const pending = mine.filter((s) => s.status === 'pending' && s.start > now).sort((a, b) => a.start - b.start)
  const today = mine.filter((s) => sameDay(s.start, now) && s.status !== 'cancelled' && s.status !== 'pending').sort((a, b) => a.start - b.start)
  const classes = db.classes.filter((c) => c.trainerId === id && c.status === 'open' && sameDay(c.start, now)).sort((a, b) => a.start - b.start)
  const done = today.filter((s) => s.status === 'completed').length
  return (
    <Page>
      <div className="row" style={{ margin: '4px 0 16px' }}>
        <Avatar name={account!.name} src={account!.avatar} tone={db.trainers.find((t) => t.id === id)?.tone} size={44} />
        <div className="grow"><div className="muted small">HLV</div><strong style={{ fontSize: 18 }}>{account!.name}</strong></div>
      </div>
      <div className="stats">
        <div className="stat"><strong>{today.length}</strong><span>Buổi PT hôm nay</span></div>
        <div className="stat"><strong>{done}</strong><span>Đã hoàn thành</span></div>
        <div className="stat"><strong>{pending.length}</strong><span>Chờ xác nhận</span></div>
      </div>
      <div className="actions"><Button onClick={() => nav('/dat-pt')}>Đặt PT cho hội viên</Button></div>

      {pending.length > 0 && (
        <Section title={`Chờ bạn xác nhận (${pending.length})`}>
          <div className="list">{pending.map((s) => <PtCard key={s.id} s={s} role="trainer" />)}</div>
        </Section>
      )}
      <Section title="Lịch hôm nay">
        {today.length === 0 && classes.length === 0 ? <Empty title="Hôm nay chưa có buổi nào" /> : (
          <div className="list">
            {today.map((s) => <PtCard key={s.id} s={s} role="trainer" />)}
            {classes.map((c) => <ClassCard key={c.id} c={c} onOpen={() => nav(`/lop/${c.id}`)} />)}
          </div>
        )}
      </Section>
    </Page>
  )
}

const PX = 64 // px mỗi giờ

export function TrainerCalendar() {
  const { db, now, account } = useStore()
  const nav = useNavigate()
  const [day, setDay] = useState(startOfDay(now))
  const t = db.trainers.find((x) => x.id === account!.id)!
  const branch = db.branches.find((b) => b.id === t.branchId)!
  const days = nextDays(now, 14)
  const dow = new Date(day).getDay()
  const works = t.shift.days.includes(dow)
  const from = Math.floor(branch.openMin / 60) * 60
  const to = Math.ceil(branch.closeMin / 60) * 60
  const y = (ts: number) => ((minutesOfDay(ts) - from) / 60) * PX
  const h = (a: number, b: number) => ((b - a) / MIN / 60) * PX
  const hours = Array.from({ length: (to - from) / 60 + 1 }, (_, i) => from + i * 60)

  const pts = db.pt.filter((s) => s.trainerId === t.id && sameDay(s.start, day) && ACTIVE_PT.includes(s.status))
  const cls = db.classes.filter((c) => c.trainerId === t.id && sameDay(c.start, day) && c.status === 'open')
  const blks = db.blocks.filter((b) => b.trainerId === t.id && b.start < day + DAY && b.end > day)
  const marks = useMemo(() => new Set([...db.pt.filter((s) => s.trainerId === t.id && ACTIVE_PT.includes(s.status)).map((s) => startOfDay(s.start)), ...db.classes.filter((c) => c.trainerId === t.id && c.status === 'open').map((c) => startOfDay(c.start))]), [db, t.id])

  // Các khung 30 phút trống, bấm để đặt PT.
  const free: number[] = []
  if (works) {
    for (let m = Math.max(t.shift.fromMin, branch.openMin); m + 30 <= Math.min(t.shift.toMin, branch.closeMin); m += 30) {
      const s = atMinutes(day, m)
      if (s > now && !trainerBusy(db, t.id, s, s + 30 * MIN)) free.push(s)
    }
  }
  const total = ((to - from) / 60) * PX

  return (
    <Page title="Lịch làm việc" sub={works ? `Ca ${fmtMinutes(t.shift.fromMin)} – ${fmtMinutes(t.shift.toMin)}` : 'Hôm nay không có ca làm'}>
      <DateStrip days={days} value={day} onChange={setDay} marks={marks} />
      <div className="tl" style={{ height: total, marginTop: 14 }}>
        {hours.map((m) => <div key={m} className="tl-hour" style={{ top: ((m - from) / 60) * PX }}><span>{fmtMinutes(m)}</span></div>)}
        {works && <div className="tl-off" style={{ top: 0, height: Math.max(0, ((t.shift.fromMin - from) / 60) * PX) }} />}
        {works && <div className="tl-off" style={{ top: ((t.shift.toMin - from) / 60) * PX, height: Math.max(0, ((to - t.shift.toMin) / 60) * PX) }} />}
        {!works && <div className="tl-off" style={{ top: 0, height: total }} />}
        {free.map((s) => (
          <button key={s} className="tl-free" aria-label={`Đặt PT lúc ${fmtTime(s)}`} style={{ top: y(s), height: h(s, s + 30 * MIN) }} onClick={() => nav(`/dat-pt?start=${s}`)} />
        ))}
        {blks.map((b) => <div key={b.id} className="tl-ev blk" style={{ top: Math.max(0, y(Math.max(b.start, day))), height: h(Math.max(b.start, day), Math.min(b.end, day + DAY)) }}><strong>Không nhận lịch</strong>{b.reason}</div>)}
        {cls.map((c) => (
          <button key={c.id} className="tl-ev cls" style={{ top: y(c.start), height: h(c.start, classEnd(c)) }} onClick={() => nav(`/lop/${c.id}`)}>
            <strong>{db.classTypes.find((x) => x.id === c.typeId)?.name}</strong>{c.registered.length}/{c.capacity} hội viên
          </button>
        ))}
        {pts.map((s) => (
          <div key={s.id} className={`tl-ev pt${s.status === 'pending' ? ' pending' : ''}`} style={{ top: y(s.start), height: h(s.start, ptEnd(s)) }}>
            <strong>{db.members.find((m) => m.id === s.memberId)?.name}</strong>{fmtRange(s.start, s.durationMin)}{s.status === 'pending' ? ' · chờ xác nhận' : ''}
          </div>
        ))}
        {sameDay(day, now) && minutesOfDay(now) >= from && minutesOfDay(now) <= to && <div className="tl-now" style={{ top: y(now) }} />}
      </div>
      <p className="muted small" style={{ marginTop: 10 }}>Bấm vào khung trống để đặt PT cho hội viên.</p>
    </Page>
  )
}

export function Availability() {
  const st = useStore()
  const { db, now, account } = st
  const [open, setOpen] = useState(false)
  const [d, setD] = useState(startOfDay(now))
  const [fromM, setFromM] = useState(720)
  const [toM, setToM] = useState(840)
  const [reason, setReason] = useState('')
  const t = db.trainers.find((x) => x.id === account!.id)!
  const mine = db.blocks.filter((b) => b.trainerId === t.id && b.end > now).sort((a, b) => a.start - b.start)
  const steps = Array.from({ length: 37 }, (_, i) => 330 + i * 30).filter((m) => m <= 1350)
  const save = () => {
    const r = st.addBlock({ trainerId: t.id, start: atMinutes(d, fromM), end: atMinutes(d, toM), reason: reason.trim() || 'Bận việc riêng' })
    if (!r.ok) return st.say(r.error, 'bad')
    st.say('Đã chặn khung giờ')
    setOpen(false)
    setReason('')
  }
  return (
    <Page title="Giờ không nhận lịch" sub="Hội viên sẽ không đặt được PT trong các khung này">
      <Button block onClick={() => setOpen(true)}>Thêm khung giờ bận</Button>
      <Section title="Đã chặn">
        {mine.length === 0 ? <Empty title="Chưa chặn khung nào" /> : (
          <div className="list">
            {mine.map((b) => (
              <div className="card" key={b.id}>
                <div className="row">
                  <div className="grow"><strong>{fmtDate(b.start)}</strong><div className="muted small">{fmtRange(b.start, (b.end - b.start) / MIN)} · {b.reason}</div></div>
                  <Button small kind="ghost" onClick={() => { st.removeBlock(b.id); st.say('Đã bỏ chặn') }}>Bỏ chặn</Button>
                </div>
              </div>
            ))}
          </div>
        )}
      </Section>
      <Section title="Ca làm theo quản lý xếp">
        <div className="card"><Row label="Ngày làm" value={t.shift.days.map((x) => (x === 0 ? 'CN' : `T${x + 1}`)).join(', ')} /><Row label="Giờ" value={`${fmtMinutes(t.shift.fromMin)} – ${fmtMinutes(t.shift.toMin)}`} /></div>
        <div style={{ marginTop: 10 }}><Note>Muốn đổi ca làm hãy báo quản lý. Màn này chỉ để báo giờ bận trong ca.</Note></div>
      </Section>

      <Sheet open={open} title="Thêm khung giờ bận" onClose={() => setOpen(false)}>
        <label className="field"><span>Ngày</span>
          <select className="input" value={d} onChange={(e) => setD(Number(e.target.value))}>{nextDays(now, 21).map((x) => <option key={x} value={x}>{fmtDate(x)}</option>)}</select>
        </label>
        <div className="row" style={{ gap: 10 }}>
          <label className="field grow"><span>Từ</span><select className="input" value={fromM} onChange={(e) => setFromM(Number(e.target.value))}>{steps.map((m) => <option key={m} value={m}>{fmtMinutes(m)}</option>)}</select></label>
          <label className="field grow"><span>Đến</span><select className="input" value={toM} onChange={(e) => setToM(Number(e.target.value))}>{steps.map((m) => <option key={m} value={m}>{fmtMinutes(m)}</option>)}</select></label>
        </div>
        <label className="field"><span>Lý do</span><input className="input" value={reason} maxLength={80} onChange={(e) => setReason(e.target.value)} placeholder="Ví dụ: khám bệnh, họp" /></label>
        <div className="actions"><Button kind="ghost" onClick={() => setOpen(false)}>Đóng</Button><Button onClick={save}>Lưu</Button></div>
      </Sheet>
    </Page>
  )
}

export function CreateClass() {
  const st = useStore()
  const { db, now, account } = st
  const nav = useNavigate()
  const t = db.trainers.find((x) => x.id === account!.id)!
  const rooms = db.rooms.filter((r) => r.branchId === t.branchId)
  const [typeId, setTypeId] = useState(db.classTypes[0]?.id ?? '')
  const [roomId, setRoomId] = useState(rooms[0]?.id ?? '')
  const [day, setDay] = useState(startOfDay(now))
  const [startM, setStartM] = useState(1080)
  const type = db.classTypes.find((c) => c.id === typeId)
  const room = rooms.find((r) => r.id === roomId)
  const [cap, setCap] = useState(room?.capacity ?? 12)
  const steps = Array.from({ length: 33 }, (_, i) => 330 + i * 30)
  const save = () => {
    if (!type) return
    const r = st.createClass({ typeId, roomId, trainerId: t.id, start: atMinutes(day, startM), durationMin: type.durationMin, capacity: cap })
    if (!r.ok) return st.say(r.error, 'bad')
    st.say('Đã mở lớp')
    nav(`/lop/${r.value.id}`, { replace: true })
  }
  return (
    <Page title="Mở buổi lớp nhóm" back>
      <label className="field"><span>Loại lớp</span>
        <select className="input" value={typeId} onChange={(e) => setTypeId(e.target.value)}>{db.classTypes.map((c) => <option key={c.id} value={c.id}>{c.name} · {c.durationMin} phút</option>)}</select>
      </label>
      <label className="field"><span>Phòng</span>
        <select className="input" value={roomId} onChange={(e) => { setRoomId(e.target.value); setCap(rooms.find((r) => r.id === e.target.value)?.capacity ?? cap) }}>{rooms.map((r) => <option key={r.id} value={r.id}>{r.name} (tối đa {r.capacity})</option>)}</select>
      </label>
      <Section title="Ngày"><DateStrip days={nextDays(now, 14)} value={day} onChange={setDay} /></Section>
      <div className="row" style={{ gap: 10 }}>
        <label className="field grow"><span>Giờ bắt đầu</span><select className="input" value={startM} onChange={(e) => setStartM(Number(e.target.value))}>{steps.map((m) => <option key={m} value={m}>{fmtMinutes(m)}</option>)}</select></label>
        <label className="field grow"><span>Số chỗ</span><input className="input" type="number" inputMode="numeric" min={1} max={room?.capacity} value={cap} onChange={(e) => setCap(Number(e.target.value))} /></label>
      </div>
      <div style={{ marginTop: 18 }}><Button block onClick={save}>Mở lớp</Button></div>
    </Page>
  )
}

export function TrainerProfile() {
  const st = useStore()
  const { db, account } = st
  const nav = useNavigate()
  const t = db.trainers.find((x) => x.id === account!.id)
  return (
    <Page title="Tài khoản">
      <div className="card"><div className="row"><Avatar name={account!.name} src={account!.avatar} tone={t?.tone} size={52} /><div className="grow"><strong style={{ fontSize: 17 }}>{account!.name}</strong><div className="muted small">{t?.title} · {db.branches.find((b) => b.id === t?.branchId)?.name}</div></div></div></div>
      <div className="list" style={{ marginTop: 14 }}>
        <Button kind="ghost" block onClick={() => nav('/ban')}>Giờ không nhận lịch</Button>
      </div>
      <div className="actions" style={{ marginTop: 22 }}>
        <Button kind="ghost" onClick={st.reset}>Đặt lại dữ liệu mẫu</Button>
        <Button kind="ghost" onClick={st.logout}>Đăng xuất</Button>
      </div>
    </Page>
  )
}
