import { useMemo, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { genSlots, packageBalance, usablePackages } from '../lib/rules'
import { fmtDate, fmtRange, startOfDay } from '../lib/time'
import { useStore } from '../store'
import { Avatar, Button, Chip, DateStrip, Empty, Note, Page, Row, Section, SlotGrid, nextDays } from '../ui/kit'

const DURATIONS = [60, 45, 30]

/** Đặt PT / đổi lịch PT. Hội viên tự đặt (chờ xác nhận); HLV đặt hộ hội viên (xác nhận luôn). */
export default function BookPt() {
  const st = useStore()
  const { db, now, account } = st
  const nav = useNavigate()
  const [q] = useSearchParams()
  const reschedId = q.get('doi')
  const resched = reschedId ? db.pt.find((s) => s.id === reschedId) : undefined
  const isTrainer = account?.role === 'trainer'
  const presetStart = Number(q.get('start')) || 0

  // Với HLV: chọn hội viên trước. Với hội viên: chính mình.
  const myMembers = useMemo(() => {
    if (!isTrainer || !account) return []
    return db.members.filter((m) => usablePackages(db, m.id, now).some((p) => p.trainerId === account.id))
  }, [db, now, isTrainer, account])
  const [memberId, setMemberId] = useState<string>(resched?.memberId ?? (isTrainer ? q.get('hv') ?? '' : account?.id ?? ''))

  const pkgs = useMemo(() => {
    if (resched) return db.packages.filter((p) => p.id === resched.packageId)
    const all = memberId ? usablePackages(db, memberId, now) : []
    return isTrainer && account ? all.filter((p) => p.trainerId === account.id) : all
  }, [db, now, memberId, resched, isTrainer, account])
  const [pkgId, setPkgId] = useState<string>(resched?.packageId ?? '')
  const pkg = pkgs.find((p) => p.id === pkgId) ?? (pkgs.length === 1 ? pkgs[0] : undefined)
  const trainer = db.trainers.find((t) => t.id === pkg?.trainerId)

  const [dur, setDur] = useState(resched?.durationMin ?? 60)
  const [day, setDay] = useState(startOfDay(presetStart || resched?.start || now))
  const [slot, setSlot] = useState<number | null>(presetStart || null)
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)

  const days = nextDays(now, 14)
  const slots = trainer
    ? genSlots(db, {
        trainerId: trainer.id, day, durationMin: resched?.durationMin ?? dur, now,
        leadMin: isTrainer ? 0 : db.policy.datTruocPhut, memberId, ignorePtId: resched?.id,
      })
    : []
  const bal = pkg ? packageBalance(pkg, db.pt) : null

  const submit = () => {
    if (!slot) return
    setBusy(true)
    if (resched) {
      const r = st.reschedulePt(resched.id, slot, isTrainer ? 'trainer' : 'member')
      setBusy(false)
      if (!r.ok) return st.say(r.error, 'bad')
      st.say('Đã đổi lịch buổi tập')
      return nav(-1)
    }
    if (!pkg || !trainer) return setBusy(false)
    const r = st.bookPt({ memberId, trainerId: trainer.id, packageId: pkg.id, start: slot, durationMin: dur, by: isTrainer ? 'trainer' : 'member', note: note.trim() || undefined })
    setBusy(false)
    if (!r.ok) return st.say(r.error, 'bad')
    st.say(r.value.status === 'pending' ? 'Đã gửi yêu cầu, chờ HLV xác nhận' : 'Đã đặt lịch cho hội viên')
    nav(isTrainer ? '/' : '/lich', { replace: true })
  }

  return (
    <Page title={resched ? 'Đổi lịch PT' : isTrainer ? 'Đặt PT cho hội viên' : 'Đặt lịch PT'} back>
      {isTrainer && !resched && (
        <Section title="Hội viên">
          {myMembers.length === 0 ? (
            <Empty title="Chưa có hội viên còn gói PT với bạn" />
          ) : (
            <div className="chips">
              {myMembers.map((m) => (
                <Chip key={m.id} active={m.id === memberId} onClick={() => { setMemberId(m.id); setPkgId(''); setSlot(null) }}>{m.name}</Chip>
              ))}
            </div>
          )}
        </Section>
      )}

      {memberId && pkgs.length === 0 && !resched && (
        <Section title="Gói PT">
          <Empty title="Chưa có gói PT còn buổi" hint="Liên hệ lễ tân để mua gói PT." />
        </Section>
      )}

      {pkgs.length > 1 && (
        <Section title="Chọn gói">
          <div className="list">
            {pkgs.map((p) => {
              const b = packageBalance(p, db.pt)
              const t = db.trainers.find((x) => x.id === p.trainerId)
              return (
                <button key={p.id} type="button" className="card" style={{ textAlign: 'left', borderColor: p.id === pkg?.id ? 'var(--brand)' : undefined }} onClick={() => { setPkgId(p.id); setSlot(null) }}>
                  <div className="row">
                    <div className="grow"><strong>{p.name}</strong><div className="muted small">HLV {t?.name} · còn {b.remaining} buổi</div></div>
                    {p.id === pkg?.id && <span className="tag">Đang chọn</span>}
                  </div>
                </button>
              )
            })}
          </div>
        </Section>
      )}

      {pkg && trainer && bal && (
        <>
          <div className="card" style={{ marginTop: 14 }}>
            <div className="row">
              <Avatar name={trainer.name} tone={trainer.tone} />
              <div className="grow">
                <strong>{trainer.name}</strong>
                <div className="muted small">{trainer.title} · {db.branches.find((b) => b.id === pkg.branchId)?.name}</div>
              </div>
              <div style={{ textAlign: 'right' }}>
                <strong>{bal.remaining}</strong>
                <div className="muted small">buổi còn lại</div>
              </div>
            </div>
          </div>

          {!resched && (
            <Section title="Thời lượng">
              <div className="chips">{DURATIONS.map((d) => <Chip key={d} active={d === dur} onClick={() => { setDur(d); setSlot(null) }}>{d} phút</Chip>)}</div>
            </Section>
          )}

          <Section title="Chọn ngày">
            <DateStrip days={days} value={day} onChange={(d) => { setDay(d); setSlot(null) }} />
          </Section>
          <Section title="Chọn giờ">
            <SlotGrid slots={slots} value={slot} onChange={setSlot} />
          </Section>

          {!isTrainer && !resched && <Note>HLV sẽ xác nhận yêu cầu. Chưa được xác nhận thì bạn huỷ lúc nào cũng không mất buổi.</Note>}

          {!resched && (
            <label className="field">
              <span>Ghi chú (không bắt buộc)</span>
              <textarea className="input" value={note} maxLength={200} onChange={(e) => setNote(e.target.value)} placeholder="Ví dụ: tập vai, đang đau gối nhẹ" />
            </label>
          )}

          {slot && (
            <div className="card" style={{ marginTop: 14 }}>
              <Row label="Giờ tập" value={`${fmtRange(slot, resched?.durationMin ?? dur)} · ${fmtDate(slot)}`} />
              <Row label="HLV" value={trainer.name} />
              {isTrainer && <Row label="Hội viên" value={db.members.find((m) => m.id === memberId)?.name ?? ''} />}
            </div>
          )}
          <div style={{ marginTop: 16 }}>
            <Button block disabled={!slot || busy} onClick={submit}>{resched ? 'Lưu giờ mới' : isTrainer ? 'Đặt lịch cho hội viên' : 'Gửi yêu cầu đặt lịch'}</Button>
          </div>
        </>
      )}
    </Page>
  )
}
