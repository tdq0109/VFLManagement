import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ACTIVE_PT, packageBalance, ptEnd, usablePackages } from '../lib/rules'
import { fmtDate, fmtTime, relDay, startOfDay } from '../lib/time'
import { useStore } from '../store'
import { Avatar, Button, Empty, Note, Page, Progress, Section } from '../ui/kit'
import { Icon } from '../ui/Icon'
import { PtCard } from '../ui/PtCard'
import { ClassCard } from './Classes'

export function MemberHome() {
  const { db, now, account } = useStore()
  const nav = useNavigate()
  const me = db.members.find((m) => m.id === account?.id)
  const pkgs = usablePackages(db, account!.id, now)
  const total = pkgs.reduce((a, p) => a + packageBalance(p, db.pt).remaining, 0)
  const first = pkgs[0]
  const b = first ? packageBalance(first, db.pt) : null
  const nextPt = db.pt.filter((s) => s.memberId === account!.id && (s.status === 'pending' || s.status === 'confirmed') && s.start > now).sort((a, c) => a.start - c.start)[0]
  const myClasses = db.classes.filter((c) => c.status === 'open' && c.registered.includes(account!.id) && c.start > now).sort((a, c) => a.start - c.start).slice(0, 2)

  return (
    <Page>
      <div className="row" style={{ margin: '4px 0 16px' }}>
        <Avatar name={account!.name} src={account!.avatar} tone={me?.tone} size={44} />
        <div className="grow"><div className="muted small">Xin chào</div><strong style={{ fontSize: 18 }}>{account!.name}</strong></div>
      </div>

      <div className="hero">
        <small>Buổi PT còn lại</small>
        <div className="big">{total}</div>
        {first && b ? (
          <>
            <Progress value={b.used} reserved={b.reserved} max={b.total} />
            <small style={{ display: 'block', marginTop: 8 }}>{first.name} · đã dùng {b.used}, đã đặt {b.reserved}, hạn {fmtDate(first.validUntil)}</small>
          </>
        ) : <small style={{ display: 'block', marginTop: 8 }}>Bạn chưa có gói PT còn hiệu lực.</small>}
      </div>

      <div className="quick">
        <button type="button" onClick={() => nav('/dat-pt')}><Icon name="dumbbell" size={24} />Đặt lịch PT<small>Chọn giờ với HLV của bạn</small></button>
        <button type="button" onClick={() => nav('/lop')}><Icon name="users" size={24} />Lớp nhóm<small>{me?.groupClassUntil ? `Quyền lợi đến ${fmtDate(me.groupClassUntil)}` : 'Chưa có quyền lợi'}</small></button>
      </div>

      <Section title="Buổi tập sắp tới" action={<button className="link" onClick={() => nav('/lich')}>Xem lịch</button>}>
        {nextPt ? <PtCard s={nextPt} role="member" /> : <Empty title="Chưa có buổi PT nào sắp tới" action={<Button small kind="soft" onClick={() => nav('/dat-pt')}>Đặt ngay</Button>} />}
      </Section>

      {myClasses.length > 0 && (
        <Section title="Lớp đã đăng ký">
          <div className="list">{myClasses.map((c) => <ClassCard key={c.id} c={c} onOpen={() => nav(`/lop/${c.id}`)} />)}</div>
        </Section>
      )}
    </Page>
  )
}

export function MySchedule() {
  const { db, now, account } = useStore()
  const nav = useNavigate()
  const [tab, setTab] = useState<'up' | 'past' | 'x'>('up')
  const id = account!.id
  const pts = db.pt.filter((s) => s.memberId === id)
  const cls = db.classes.filter((c) => c.registered.includes(id) && c.status === 'open')
  type Item = { key: string; at: number; node: JSX.Element }
  const items: Item[] = []
  for (const s of pts) {
    const cancelled = s.status === 'cancelled'
    const past = !ACTIVE_PT.includes(s.status) || ptEnd(s) < now
    if ((tab === 'x') !== cancelled) continue
    if (tab !== 'x' && (tab === 'up') === (past || s.status === 'completed')) continue
    items.push({ key: s.id, at: s.start, node: <PtCard key={s.id} s={s} role="member" /> })
  }
  if (tab !== 'x') {
    for (const c of cls) {
      const past = c.start + c.durationMin * 60000 < now
      if ((tab === 'up') === past) continue
      items.push({ key: c.id, at: c.start, node: <ClassCard key={c.id} c={c} onOpen={() => nav(`/lop/${c.id}`)} /> })
    }
  }
  items.sort((a, b) => (tab === 'up' ? a.at - b.at : b.at - a.at))
  // Nhóm theo ngày để dễ quét
  const groups: { day: number; list: Item[] }[] = []
  for (const it of items) {
    const d = startOfDay(it.at)
    const g = groups.find((x) => x.day === d)
    if (g) g.list.push(it)
    else groups.push({ day: d, list: [it] })
  }
  return (
    <Page title="Lịch của tôi">
      <div className="seg">
        <button className={tab === 'up' ? 'on' : ''} onClick={() => setTab('up')}>Sắp tới</button>
        <button className={tab === 'past' ? 'on' : ''} onClick={() => setTab('past')}>Đã qua</button>
        <button className={tab === 'x' ? 'on' : ''} onClick={() => setTab('x')}>Đã huỷ</button>
      </div>
      {groups.length === 0 ? <div style={{ marginTop: 16 }}><Empty title="Chưa có buổi nào" /></div> : groups.map((g) => (
        <Section key={g.day} title={relDay(g.day, now)}>
          <div className="list">{g.list.map((i) => i.node)}</div>
        </Section>
      ))}
    </Page>
  )
}

export function MemberProfile() {
  const st = useStore()
  const { db, now, account } = st
  const me = db.members.find((m) => m.id === account!.id)
  const pkgs = db.packages.filter((p) => p.memberId === account!.id)
  return (
    <Page title="Tài khoản">
      <div className="card">
        <div className="row">
          <Avatar name={account!.name} src={account!.avatar} tone={me?.tone} size={52} />
          <div className="grow"><strong style={{ fontSize: 17 }}>{account!.name}</strong><div className="muted small">{account!.phone}</div></div>
        </div>
      </div>
      <Section title="Gói PT">
        {pkgs.length === 0 ? <Empty title="Chưa có gói PT" /> : (
          <div className="list">
            {pkgs.map((p) => {
              const b = packageBalance(p, db.pt)
              const t = db.trainers.find((x) => x.id === p.trainerId)
              const expired = p.validUntil < now
              return (
                <div className="card" key={p.id}>
                  <div className="row"><strong className="grow">{p.name}</strong>{expired && <span className="status mute">Hết hạn</span>}</div>
                  <div className="muted small" style={{ margin: '2px 0 10px' }}>HLV {t?.name} · hạn {fmtDate(p.validUntil)}</div>
                  <Progress value={b.used} reserved={b.reserved} max={b.total} />
                  <div className="muted small" style={{ marginTop: 6 }}>Đã dùng {b.used} · đã đặt {b.reserved} · còn {b.remaining}/{b.total}</div>
                </div>
              )
            })}
          </div>
        )}
      </Section>
      <Section title="Lớp nhóm">
        <div className="card">{me?.groupClassUntil ? `Có quyền lợi lớp nhóm đến ${fmtDate(me.groupClassUntil)}` : 'Gói hội viên của bạn chưa gồm lớp nhóm. Liên hệ lễ tân để nâng cấp.'}</div>
      </Section>
      <Section title="Quy định đặt lịch">
        <Note>Huỷ hoặc đổi lịch PT trước giờ tập {db.policy.hanHuyPhut / 60} giờ thì không mất buổi. Huỷ muộn hơn sẽ bị trừ 1 buổi. Đặt chỗ cần cách giờ tập ít nhất {db.policy.datTruocPhut} phút.</Note>
      </Section>
      <div className="actions" style={{ marginTop: 22 }}>
        <Button kind="ghost" onClick={st.reset}>Đặt lại dữ liệu mẫu</Button>
        <Button kind="ghost" onClick={st.logout}>Đăng xuất</Button>
      </div>
      <p className="muted small" style={{ textAlign: 'center', marginTop: 12 }}>{fmtTime(now)} · bản dùng thử, dữ liệu chỉ lưu tạm</p>
    </Page>
  )
}
