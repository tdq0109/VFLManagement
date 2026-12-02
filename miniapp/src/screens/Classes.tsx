import { useMemo, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import type { ClassSession } from '../lib/types'
import { CLASS_BLOCK_TEXT, CLASS_CANCEL_MIN, canCancelClassReg, classEligibility, classEnd, classSpots } from '../lib/rules'
import { fmtDate, fmtRange, fmtTime, relDay, sameDay, startOfDay } from '../lib/time'
import { useStore } from '../store'
import { Avatar, Button, Chip, DateStrip, Empty, Note, Page, Row, Section, Sheet, StatusChip, nextDays } from '../ui/kit'

export function ClassCard({ c, onOpen }: { c: ClassSession; onOpen: () => void }) {
  const { db, account } = useStore()
  const type = db.classTypes.find((t) => t.id === c.typeId)
  const trainer = db.trainers.find((t) => t.id === c.trainerId)
  const spots = classSpots(c)
  const mine = account?.role === 'member' && c.registered.includes(account.id)
  const pct = (c.registered.length / c.capacity) * 100
  return (
    <button type="button" className="card class-card" style={{ textAlign: 'left', width: '100%' }} onClick={onOpen}>
      <span className="class-bar" style={{ background: type?.tone }} />
      <div className="grow" style={{ minWidth: 0 }}>
        <div className="row">
          <strong className="grow ellipsis">{type?.name}</strong>
          {c.status === 'cancelled' ? <StatusChip status="cancelled_class" /> : mine ? <span className="status gold">Đã đăng ký</span> : <StatusChip status={spots === 0 ? 'full' : 'open'} />}
        </div>
        <div className="muted small">{fmtRange(c.start, c.durationMin)} · {trainer?.name} · {db.rooms.find((r) => r.id === c.roomId)?.name}</div>
        <div className={`spots${spots === 0 ? ' full' : spots <= 3 ? ' low' : ''}`}><i style={{ width: `${pct}%` }} /></div>
        <div className="muted small" style={{ marginTop: 4 }}>{c.registered.length}/{c.capacity} chỗ</div>
      </div>
    </button>
  )
}

/** Danh sách lớp nhóm theo ngày; dùng chung hội viên và HLV (HLV chỉ thấy lớp mình dạy khi bật bộ lọc). */
export function ClassList({ mineOnly = false, createButton = false }: { mineOnly?: boolean; createButton?: boolean }) {
  const { db, now, account } = useStore()
  const nav = useNavigate()
  const [day, setDay] = useState(startOfDay(now))
  const [branch, setBranch] = useState('all')
  const days = nextDays(now, 14)
  const marks = useMemo(() => new Set(db.classes.filter((c) => c.status === 'open').map((c) => startOfDay(c.start))), [db.classes])
  const list = db.classes
    .filter((c) => sameDay(c.start, day) && (branch === 'all' || c.branchId === branch) && (!mineOnly || c.trainerId === account?.id))
    .sort((a, b) => a.start - b.start)
  const detail = (id: string) => nav(`/lop/${id}`)
  return (
    <Page title="Lớp nhóm" sub={mineOnly ? 'Các lớp bạn phụ trách' : 'Chọn lớp rồi đăng ký bằng quyền lợi lớp nhóm của bạn'}
      right={createButton ? <Button small onClick={() => nav('/lop-moi')}>Mở lớp</Button> : undefined}>
      <DateStrip days={days} value={day} onChange={setDay} marks={marks} />
      {!mineOnly && (
        <div className="chips">
          <Chip active={branch === 'all'} onClick={() => setBranch('all')}>Tất cả CLB</Chip>
          {db.branches.map((b) => <Chip key={b.id} active={branch === b.id} onClick={() => setBranch(b.id)}>{b.name}</Chip>)}
        </div>
      )}
      <div className="list" style={{ marginTop: 8 }}>
        {list.length === 0 ? <Empty title="Không có lớp nào ngày này" hint="Chọn ngày khác trên dải ngày." /> : list.map((c) => <ClassCard key={c.id} c={c} onOpen={() => detail(c.id)} />)}
      </div>
    </Page>
  )
}

export function ClassDetail() {
  const st = useStore()
  const { db, now, account } = st
  const { id } = useParams()
  const nav = useNavigate()
  const c = db.classes.find((x) => x.id === id)
  const [sheet, setSheet] = useState<'cancel' | 'add' | 'drop' | null>(null)
  const [dropId, setDropId] = useState('')
  if (!c || !account) return <Page title="Không tìm thấy lớp" back />
  const type = db.classTypes.find((t) => t.id === c.typeId)
  const trainer = db.trainers.find((t) => t.id === c.trainerId)
  const room = db.rooms.find((r) => r.id === c.roomId)
  const isTrainer = account.role === 'trainer'
  const isOwner = isTrainer && c.trainerId === account.id
  const me = db.members.find((m) => m.id === account.id)
  const elig = me ? classEligibility(db, me, c, now) : null
  const joined = !isTrainer && c.registered.includes(account.id)
  const spots = classSpots(c)

  const act = (r: { ok: boolean; error?: string }, text: string) => (r.ok ? st.say(text) : st.say(r.error ?? 'Không thực hiện được', 'bad'))
  const people = c.registered.map((rid) => ({ id: rid, m: db.members.find((m) => m.id === rid) }))
  const addable = db.members.filter((m) => !c.registered.includes(m.id) && classEligibility(db, m, c, now).ok)

  return (
    <Page title={type?.name} sub={`${type?.level} · ${fmtDate(c.start)}`} back>
      <div className="card">
        <Row label="Giờ học" value={`${fmtRange(c.start, c.durationMin)} (${relDay(c.start, now)})`} />
        <Row label="HLV" value={<span className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>{trainer && <Avatar name={trainer.name} tone={trainer.tone} size={24} />}{trainer?.name}</span>} />
        <Row label="Địa điểm" value={`${room?.name} · ${db.branches.find((b) => b.id === c.branchId)?.name}`} />
        <Row label="Chỗ" value={`${c.registered.length}/${c.capacity} (còn ${spots})`} />
        <Row label="Kết thúc" value={fmtTime(classEnd(c))} />
      </div>

      {c.status === 'cancelled' && <div style={{ marginTop: 14 }}><Note tone="warn">Buổi lớp này đã bị huỷ.</Note></div>}

      {!isTrainer && c.status === 'open' && (
        <div style={{ marginTop: 16 }}>
          {joined ? (
            <>
              <Note>Bạn đã đăng ký lớp này. Huỷ được trước giờ học {CLASS_CANCEL_MIN / 60} giờ.</Note>
              <div style={{ marginTop: 12 }}>
                <Button kind="danger" block disabled={!canCancelClassReg(c, now)} onClick={() => setSheet('cancel')}>Huỷ đăng ký</Button>
              </div>
            </>
          ) : (
            <>
              {elig && !elig.ok && <Note tone="warn">{CLASS_BLOCK_TEXT[elig.reason]}</Note>}
              <div style={{ marginTop: 12 }}>
                <Button block disabled={!elig?.ok} onClick={() => act(st.registerClass(c.id, account.id), 'Đã đăng ký lớp')}>Đăng ký lớp</Button>
              </div>
            </>
          )}
        </div>
      )}

      {isTrainer && (
        <Section title={`Hội viên đăng ký (${c.registered.length})`}
          action={isOwner && c.status === 'open' ? <button className="link" onClick={() => setSheet('add')}>Thêm hội viên</button> : undefined}>
          {people.length === 0 ? <Empty title="Chưa có ai đăng ký" /> : (
            <div className="list">
              {people.map(({ id: rid, m }) => (
                <div className="card flat" key={rid}>
                  <div className="row">
                    <Avatar name={m?.name ?? 'Khách'} tone={m?.tone} size={34} />
                    <div className="grow"><strong>{m?.name ?? 'Hội viên khác'}</strong><div className="muted small">{m?.phone ?? ''}</div></div>
                    {isOwner && c.status === 'open' && m && <button className="icon-btn" aria-label="Bỏ khỏi lớp" onClick={() => { setDropId(rid); setSheet('drop') }}>×</button>}
                  </div>
                </div>
              ))}
            </div>
          )}
          {isOwner && c.status === 'open' && (
            <div style={{ marginTop: 14 }}><Button kind="danger" block onClick={() => setSheet('cancel')}>Huỷ buổi lớp</Button></div>
          )}
        </Section>
      )}

      <Sheet open={sheet === 'cancel'} title={isTrainer ? 'Huỷ cả buổi lớp?' : 'Huỷ đăng ký lớp?'} onClose={() => setSheet(null)}>
        <p className="muted">{isTrainer ? `${c.registered.length} hội viên đã đăng ký sẽ thấy lớp bị huỷ.` : `${type?.name} lúc ${fmtRange(c.start, c.durationMin)}.`}</p>
        <div className="actions">
          <Button kind="ghost" onClick={() => setSheet(null)}>Giữ lại</Button>
          <Button kind="danger" onClick={() => {
            const r = isTrainer ? st.cancelClassSession(c.id) : st.cancelClassReg(c.id, account.id, 'member')
            setSheet(null)
            act(r, isTrainer ? 'Đã huỷ buổi lớp' : 'Đã huỷ đăng ký')
            if (r.ok && isTrainer) nav(-1)
          }}>Xác nhận</Button>
        </div>
      </Sheet>

      <Sheet open={sheet === 'add'} title="Thêm hội viên vào lớp" onClose={() => setSheet(null)}>
        {addable.length === 0 ? <Empty title="Không có hội viên nào thêm được" hint="Hội viên cần có quyền lợi lớp nhóm, không trùng lịch." /> : (
          <div className="list">
            {addable.map((m) => (
              <div className="row" key={m.id}>
                <Avatar name={m.name} tone={m.tone} size={34} />
                <div className="grow"><strong>{m.name}</strong><div className="muted small">{m.phone}</div></div>
                <Button small kind="soft" onClick={() => act(st.registerClass(c.id, m.id), `Đã thêm ${m.name}`)}>Thêm</Button>
              </div>
            ))}
          </div>
        )}
      </Sheet>

      <Sheet open={sheet === 'drop'} title="Bỏ hội viên khỏi lớp?" onClose={() => setSheet(null)}>
        <p className="muted">{db.members.find((m) => m.id === dropId)?.name} sẽ không còn trong danh sách lớp này.</p>
        <div className="actions">
          <Button kind="ghost" onClick={() => setSheet(null)}>Giữ lại</Button>
          <Button kind="danger" onClick={() => { const r = st.cancelClassReg(c.id, dropId, 'trainer'); setSheet(null); act(r, 'Đã bỏ khỏi lớp') }}>Bỏ khỏi lớp</Button>
        </div>
      </Sheet>
    </Page>
  )
}
