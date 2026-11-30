import { useState, type ReactNode } from 'react'
import { HashRouter, MemoryRouter, NavLink, Navigate, Route, Routes } from 'react-router-dom'
import { StoreProvider, useStore } from './store'
import { IS_PREVIEW, loginWithZalo } from './lib/zalo'
import { demoAccount } from './lib/seed'
import ApiApp from './api/ApiApp'
import { IS_API } from './api/client'
import { Button, Toasts } from './ui/kit'
import { Icon, type IconName } from './ui/Icon'
import BookPt from './screens/BookPt'
import { ClassDetail, ClassList } from './screens/Classes'
import { MemberHome, MemberProfile, MySchedule } from './screens/Member'
import { Availability, CreateClass, TrainerCalendar, TrainerProfile, TrainerToday } from './screens/Trainer'

function Login() {
  const st = useStore()
  const [busy, setBusy] = useState(false)
  const zalo = async () => {
    setBusy(true)
    try {
      const p = await loginWithZalo()
      // Chưa có backend: tạm vào tài khoản hội viên mẫu với tên Zalo. Khi nối API, máy chủ đổi phoneToken lấy số
      // điện thoại rồi khớp hội viên / HLV thật (xem docs/API_UNG_DUNG.md).
      st.login({ ...demoAccount('member'), name: p.name || 'Hội viên', avatar: p.avatar })
    } catch (e) {
      st.say(e instanceof Error ? e.message : 'Đăng nhập Zalo không thành công', 'bad')
    } finally {
      setBusy(false)
    }
  }
  return (
    <div className="login content">
      <div className="mark">A One<small>Gym &amp; Fitness</small></div>
      <p className="lead">Đặt lịch tập PT và lớp nhóm ngay trên Zalo.</p>
      <div className="feat">
        <div><Icon name="calendar" /> Chọn giờ trống của HLV, đặt trong vài chạm</div>
        <div><Icon name="users" /> Đăng ký lớp nhóm còn chỗ</div>
        <div><Icon name="refresh" /> Đổi hoặc huỷ lịch rõ ràng, biết trước có mất buổi không</div>
      </div>
      <div className="push">
        <Button block onClick={zalo} disabled={busy || IS_PREVIEW}>{busy ? 'Đang đăng nhập…' : 'Đăng nhập bằng Zalo'}</Button>
        <p className="muted small" style={{ textAlign: 'center', marginTop: 8 }}>Dùng số điện thoại Zalo để khớp với tài khoản hội viên tại CLB.</p>
        <div className="demo-box">
          <strong>Bản dùng thử</strong>
          <p className="muted small" style={{ margin: '4px 0 10px' }}>Dữ liệu mẫu, thao tác không lưu lại. Chọn vai trò để xem.</p>
          <div className="actions" style={{ marginTop: 0 }}>
            <Button kind="soft" onClick={() => st.login(demoAccount('member'))}>Vào như Hội viên</Button>
            <Button kind="soft" onClick={() => st.login(demoAccount('trainer'))}>Vào như HLV</Button>
          </div>
        </div>
      </div>
    </div>
  )
}

const MEMBER_TABS: { to: string; label: string; icon: IconName; end?: boolean }[] = [
  { to: '/', label: 'Trang chủ', icon: 'home', end: true },
  { to: '/lop', label: 'Lớp nhóm', icon: 'users' },
  { to: '/lich', label: 'Lịch của tôi', icon: 'calendar' },
  { to: '/toi', label: 'Tài khoản', icon: 'user' },
]
const TRAINER_TABS: typeof MEMBER_TABS = [
  { to: '/', label: 'Hôm nay', icon: 'home', end: true },
  { to: '/lich', label: 'Lịch', icon: 'calendar' },
  { to: '/lop', label: 'Lớp', icon: 'users' },
  { to: '/toi', label: 'Tài khoản', icon: 'user' },
]

function TabBar({ tabs, pending }: { tabs: typeof MEMBER_TABS; pending: number }) {
  return (
    <nav className="tabbar" aria-label="Điều hướng chính">
      {tabs.map((t) => (
        <NavLink key={t.to} to={t.to} end={t.end} className={({ isActive }) => `tab${isActive ? ' active' : ''}`}>
          <Icon name={t.icon} size={22} />
          {t.label}
          {pending > 0 && t.to === '/' && <span className="pip">{pending}</span>}
        </NavLink>
      ))}
    </nav>
  )
}

function Shell() {
  const { account, db } = useStore()
  if (!account) return <Login />
  const trainer = account.role === 'trainer'
  const pending = trainer ? db.pt.filter((s) => s.trainerId === account.id && s.status === 'pending').length : 0
  return (
    <>
      <div className="content">
        <Routes>
          <Route path="/" element={trainer ? <TrainerToday /> : <MemberHome />} />
          <Route path="/lich" element={trainer ? <TrainerCalendar /> : <MySchedule />} />
          <Route path="/lop" element={<ClassList mineOnly={trainer} createButton={trainer} />} />
          <Route path="/lop/:id" element={<ClassDetail />} />
          <Route path="/dat-pt" element={<BookPt />} />
          <Route path="/toi" element={trainer ? <TrainerProfile /> : <MemberProfile />} />
          {trainer && <Route path="/lop-moi" element={<CreateClass />} />}
          {trainer && <Route path="/ban" element={<Availability />} />}
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </div>
      <TabBar tabs={trainer ? TRAINER_TABS : MEMBER_TABS} pending={pending} />
    </>
  )
}

// Bản xem thử nhúng trong khung sandbox nên dùng bộ định tuyến trong bộ nhớ; trong Zalo dùng HashRouter.
const startPath = () => (location.hash.startsWith('#/') ? location.hash.slice(1) : '/')
function Router({ children }: { children: ReactNode }) {
  return IS_PREVIEW ? <MemoryRouter initialEntries={[startPath()]}>{children}</MemoryRouter> : <HashRouter>{children}</HashRouter>
}

export default function App() {
  return (
    <StoreProvider>
      <Router>
        <div className="app">
          {IS_PREVIEW && <div className="banner">Bản xem thử · <b>dữ liệu mẫu</b></div>}
          {IS_API ? <ApiApp /> : <Shell />}
          <Toasts />
        </div>
      </Router>
    </StoreProvider>
  )
}
