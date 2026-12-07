// Bản nối backend thật: đăng nhập thử, lịch PT, lớp nhóm đăng ký từng buổi, HLV đặt hộ và báo giờ bận.
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Route, Routes, useNavigate, useSearchParams } from 'react-router-dom'
import { useStore } from '../store'
import { DAY, MIN, fmtDate, fmtMinutes, fmtRange, fmtTime, relDay, sameDay, startOfDay } from '../lib/time'
import { Button, Chip, DateStrip, Empty, Note, Page, Row, Section, Sheet, SlotGrid, StatusChip, nextDays } from '../ui/kit'
import { ApiError, dangNhapThu, ngayIso, taoApi, type Api, type Buoi, type Goi, type GoiHlv, type Hlv, type HocVienChon, type ConfirmAttendance, type LopBuoi, type Phien, type ThaoTac, type VaiTro } from './client'
import { ConfirmSheet } from './ConfirmSheet'

const DURATIONS = [60, 45, 30]
const ms = (iso: string) => new Date(iso).getTime()
const phut = (b: Buoi) => Math.round((ms(b.ketThuc) - ms(b.batDau)) / MIN)

interface Ctx { api: Api; ten: string; baoLoi: (e: unknown) => void; thoat: () => void }

export default function ApiApp() {
  const { say } = useStore()
  const [phien, setPhien] = useState<Phien | null>(null) // chỉ giữ trong bộ nhớ: tải lại trang là đăng nhập lại

  const thoat = useCallback(() => setPhien(null), [])
  const baoLoi = useCallback((e: unknown) => {
    say(e instanceof Error ? e.message : 'Có lỗi xảy ra', 'bad')
    if (e instanceof ApiError && e.status === 401) setPhien(null) // phiên hết hạn
  }, [say])
  const api = useMemo(() => (phien ? taoApi(phien.token) : null), [phien])

  if (!phien || !api) return <div className="content"><DangNhap xong={setPhien} /></div>
  const ctx: Ctx = { api, ten: phien.ten, baoLoi, thoat }
  return (
    <div className="content">
      {phien.vaiTro === 'hlv' ? (
        <Routes>
          <Route path="/dat-ho" element={<DatHo {...ctx} />} />
          <Route path="/ban" element={<BaoBan {...ctx} />} />
          <Route path="/lop" element={<LopHlv {...ctx} />} />
          <Route path="*" element={<LichHlv {...ctx} />} />
        </Routes>
      ) : (
        <Routes>
          <Route path="/dat-pt" element={<DatLich {...ctx} />} />
          <Route path="/lop" element={<LopHoiVien {...ctx} />} />
          <Route path="*" element={<HoiVien {...ctx} />} />
        </Routes>
      )}
    </div>
  )
}

function DangNhap({ xong }: { xong: (p: Phien) => void }) {
  const { say } = useStore()
  const nav = useNavigate()
  const [so, setSo] = useState('')
  const [ma, setMa] = useState('')
  const [vaiTro, setVaiTro] = useState<VaiTro>('hoi-vien')
  const [busy, setBusy] = useState(false)
  return (
    <form
      className="login"
      onSubmit={async (e) => {
        e.preventDefault()
        setBusy(true)
        try {
          const p = await dangNhapThu(so.trim(), ma.trim(), vaiTro)
          nav('/', { replace: true })
          xong(p)
        } catch (err) {
          say(err instanceof Error ? err.message : 'Đăng nhập không thành công', 'bad')
          setBusy(false)
        }
      }}
    >
      <div className="mark">A One<small>Gym &amp; Fitness</small></div>
      <p className="lead">Đăng nhập thử với máy chủ A One.</p>
      <div className="chips">
        <Chip active={vaiTro === 'hoi-vien'} onClick={() => setVaiTro('hoi-vien')}>Hội viên</Chip>
        <Chip active={vaiTro === 'hlv'} onClick={() => setVaiTro('hlv')}>HLV</Chip>
      </div>
      <label className="field"><span>Số điện thoại</span><input className="input" type="tel" autoComplete="tel" value={so} onChange={(e) => setSo(e.target.value)} required /></label>
      <label className="field"><span>Mã đăng nhập thử</span><input className="input" type="password" autoComplete="off" value={ma} onChange={(e) => setMa(e.target.value)} required /></label>
      <div style={{ marginTop: 16 }}><Button type="submit" block disabled={busy}>{busy ? 'Đang đăng nhập…' : 'Đăng nhập'}</Button></div>
    </form>
  )
}

/** Tải dữ liệu, giữ trạng thái đang tải và cho tải lại. */
function useTai<T>(tai: () => Promise<T>, baoLoi: (e: unknown) => void) {
  const [data, setData] = useState<T | null>(null)
  const [dangTai, setDangTai] = useState(true)
  const [lan, setLan] = useState(0)
  useEffect(() => {
    let bo = false
    setDangTai(true)
    tai()
      .then((d) => !bo && setData(d))
      .catch((e) => !bo && baoLoi(e))
      .finally(() => !bo && setDangTai(false))
    return () => { bo = true }
  }, [tai, baoLoi, lan])
  return { data, dangTai, taiLai: useCallback(() => setLan((n) => n + 1), []) }
}

const NUT: Record<ThaoTac, string> = { 'doi-lich': 'Đổi lịch', huy: 'Huỷ buổi', 'xac-nhan': 'Xác nhận', 'hoan-thanh': 'Hoàn thành', vang: 'Ghi vắng' }
const HOI_LAI: Partial<Record<ThaoTac, string>> = {
  huy: 'Huỷ muộn có thể bị trừ buổi theo quy định của CLB.',
  'hoan-thanh': 'Buổi tập sẽ được ghi hoàn thành và trừ vào gói của hội viên.',
  vang: 'Ghi hội viên vắng buổi này. Có thể bị trừ buổi theo quy định của CLB.',
}

const HLV_HUY = 'HLV huỷ thì hội viên không bị trừ buổi.'

/** Một buổi PT. Nút hiện đúng theo `thaoTac` máy chủ trả về. */
function TheBuoi({ b, khach, lam, onConfirm }: {
  b: Buoi
  khach?: boolean
  lam: (viec: ThaoTac, b: Buoi) => Promise<void>
  onConfirm?: (b: Buoi, input: ConfirmAttendance) => Promise<boolean>
}) {
  const { now } = useStore()
  const [confirming, setConfirming] = useState(false)
  const [hoi, setHoi] = useState<ThaoTac | null>(null)
  const [busy, setBusy] = useState(false)
  const ai = khach ? b.khachTen : b.hlvTen
  // Máy chủ không trả nút đổi khi quá hạn; nói rõ lý do để hội viên khỏi tìm nút.
  const quaHanDoi = !khach && (b.trangThai === 'pending' || b.trangThai === 'confirmed')
    && !b.thaoTac.includes('doi-lich') && !!b.hanDoiLich && ms(b.hanDoiLich) <= now
  const chay = async (viec: ThaoTac) => {
    setBusy(true)
    await lam(viec, b)
    setBusy(false)
    setHoi(null)
  }
  return (
    <div className="card">
      <div className="row">
        <div className="timebox"><strong>{fmtTime(ms(b.batDau))}</strong><span>{phut(b)} phút</span></div>
        <div className="grow">
          <strong className="ellipsis" style={{ display: 'block' }}>{ai}</strong>
          <span className="muted small">{relDay(ms(b.batDau), now)} · {b.locationTen}</span>
        </div>
        <StatusChip status={b.trangThai} />
      </div>
      {b.trangThai === 'cancelled' && b.daTruBuoi && <p className="small" style={{ marginTop: 8, color: 'var(--bad)' }}>Đã bị trừ 1 buổi</p>}
      {quaHanDoi && <p className="muted small" style={{ marginTop: 8 }}>Đã quá hạn đổi lịch (hạn {fmtTime(ms(b.hanDoiLich!))} ngày {fmtDate(ms(b.hanDoiLich!))}). Cần đổi thì liên hệ HLV hoặc lễ tân.</p>}
      {b.customerConfirmedAt && (
        <p className="muted small" style={{ marginTop: 8 }}>{khach ? 'Hội viên đã xác nhận buổi tập' : 'Bạn đã xác nhận buổi tập'}</p>
      )}
      {b.canConfirm && onConfirm && (
        <>
          <div className="actions"><Button small onClick={() => setConfirming(true)}>Xác nhận đã tập</Button></div>
          <ConfirmSheet open={confirming} coachName={b.hlvTen} onClose={() => setConfirming(false)} onSubmit={(input) => onConfirm(b, input)} />
        </>
      )}
      {b.thaoTac.length > 0 && (
        <div className="actions">
          {b.thaoTac.map((v) => (
            <Button key={v} small kind={v === 'huy' || v === 'vang' ? 'danger' : v === 'doi-lich' ? 'ghost' : 'primary'} disabled={busy}
              onClick={() => (HOI_LAI[v] ? setHoi(v) : void chay(v))}>{NUT[v]}</Button>
          ))}
        </div>
      )}
      <Sheet open={hoi !== null} title={hoi ? `${NUT[hoi]}?` : ''} onClose={() => setHoi(null)}>
        <Row label="Buổi tập" value={`${fmtRange(ms(b.batDau), phut(b))} · ${fmtDate(ms(b.batDau))}`} />
        <Row label={khach ? 'Hội viên' : 'HLV'} value={ai ?? ''} />
        <div style={{ marginTop: 12 }}><Note tone="warn">{hoi && (khach && hoi === 'huy' ? HLV_HUY : HOI_LAI[hoi])}</Note></div>
        <div className="actions">
          <Button kind="ghost" onClick={() => setHoi(null)}>Đóng</Button>
          <Button kind="danger" disabled={busy} onClick={() => hoi && void chay(hoi)}>Đồng ý</Button>
        </div>
      </Sheet>
    </div>
  )
}

function HoiVien({ api, ten, baoLoi, thoat }: Ctx) {
  const { now, say } = useStore()
  const nav = useNavigate()
  const tai = useCallback(() => Promise.all([api.toi(), api.buoiCuaToi()]), [api])
  const { data, dangTai, taiLai } = useTai(tai, baoLoi)
  const goi = data?.[0].goi ?? []
  const buoi = data?.[1] ?? []
  const sapToi = buoi.filter((b) => b.trangThai !== 'cancelled' && ms(b.ketThuc) >= now).sort((a, b) => ms(a.batDau) - ms(b.batDau))
  const toConfirm = buoi.filter((b) => b.canConfirm).sort((a, b) => ms(b.batDau) - ms(a.batDau))
  const daQua = buoi.filter((b) => !sapToi.includes(b) && !b.canConfirm).sort((a, b) => ms(b.batDau) - ms(a.batDau))
  // A session can be completed before its end time (manager override): list it once, under "to confirm".
  const upcoming = sapToi.filter((b) => !b.canConfirm)

  const confirm = async (b: Buoi, input: ConfirmAttendance) => {
    try {
      await api.confirmAttendance(b.id, input)
      say('Cảm ơn bạn đã xác nhận buổi tập')
      taiLai()
      return true
    } catch (e) {
      baoLoi(e)
      return false
    }
  }

  const lam = async (viec: ThaoTac, b: Buoi) => {
    if (viec === 'doi-lich') return nav(`/dat-pt?doi=${b.id}`)
    try {
      const x = await api.huy(b.id)
      say(x.daTruBuoi ? 'Đã huỷ. Buổi này bị trừ vì huỷ muộn' : 'Đã huỷ buổi tập')
      taiLai()
    } catch (e) {
      baoLoi(e)
    }
  }

  return (
    <Page title={ten} sub="Hội viên" right={<Button small kind="ghost" onClick={thoat}>Đăng xuất</Button>}>
      <Section title="Gói PT" action={<button type="button" className="link" onClick={taiLai}>Tải lại</button>}>
        {goi.length === 0 ? <Empty title={dangTai ? 'Đang tải…' : 'Chưa có gói PT'} /> : (
          <div className="list">
            {goi.map((g) => (
              <div className="card" key={`${g.goiId}-${g.participantId}`}>
                <strong>{g.tenGoi}</strong>
                <div className="muted small">
                  {g.khongGioiHan ? 'Không giới hạn buổi' : `Còn ${g.conLai}/${g.tong} buổi, đặt thêm được ${g.khaDung}`}
                  {g.hetHan ? ` · hạn ${fmtDate(ms(g.hetHan))}` : ''}
                </div>
              </div>
            ))}
          </div>
        )}
      </Section>
      <div style={{ marginTop: 14 }}><Button block disabled={!goi.some((g) => g.datDuoc)} onClick={() => nav('/dat-pt')}>Đặt lịch PT</Button></div>
      <div style={{ marginTop: 8 }}><Button block kind="ghost" onClick={() => nav('/lop')}>Lớp nhóm</Button></div>
      {toConfirm.length > 0 && (
        <Section title="Chờ bạn xác nhận"><div className="list">{toConfirm.map((b) => <TheBuoi key={b.id} b={b} lam={lam} onConfirm={confirm} />)}</div></Section>
      )}
      <Section title="Sắp tới">
        {upcoming.length === 0 ? <Empty title={dangTai ? 'Đang tải…' : 'Chưa có buổi nào sắp tới'} /> : <div className="list">{upcoming.map((b) => <TheBuoi key={b.id} b={b} lam={lam} />)}</div>}
      </Section>
      {daQua.length > 0 && (
        <Section title="Đã qua và đã huỷ"><div className="list">{daQua.map((b) => <TheBuoi key={b.id} b={b} lam={lam} />)}</div></Section>
      )}
    </Page>
  )
}

/** Đặt buổi mới, hoặc đổi giờ khi có ?doi=<id buổi>. */
function DatLich({ api, baoLoi }: Ctx) {
  const { now, say } = useStore()
  const nav = useNavigate()
  const [q] = useSearchParams()
  const doi = q.get('doi')
  const tai = useCallback(() => Promise.all([api.toi(), api.buoiCuaToi()]), [api])
  const { data } = useTai(tai, baoLoi)
  const buoiCu = data?.[1].find((b) => b.id === doi)
  const dsGoi: Goi[] = data?.[0].goi.filter((g) => (doi ? g.goiId === buoiCu?.goiId : g.datDuoc)) ?? []

  const [chonGoi, setChonGoi] = useState<Goi | null>(null)
  const goi = chonGoi ?? (dsGoi.length === 1 ? dsGoi[0] : undefined)
  const [dsHlv, setDsHlv] = useState<Hlv[]>([])
  const [chonHlv, setChonHlv] = useState('')
  const hlvId = buoiCu?.hlvId ?? (chonHlv || (dsHlv.some((h) => h.id === goi?.hlvPhuTrachId) ? goi!.hlvPhuTrachId! : ''))
  const [dur, setDur] = useState(60)
  const thoiLuong = buoiCu ? phut(buoiCu) : dur
  const [day, setDay] = useState(startOfDay(now))
  const [slot, setSlot] = useState<number | null>(null)
  const [busy, setBusy] = useState(false)

  const goiId = goi?.goiId
  useEffect(() => {
    if (!goiId || doi) return
    let bo = false
    api.hlv(goiId).then((d) => !bo && setDsHlv(d)).catch((e) => !bo && baoLoi(e))
    return () => { bo = true }
  }, [api, goiId, doi, baoLoi])

  const taiKhung = useCallback(
    () => (goiId && hlvId ? api.khungTrong(goiId, hlvId, ngayIso(day), thoiLuong) : Promise.resolve(null)),
    [api, goiId, hlvId, day, thoiLuong],
  )
  const { data: khung, dangTai, taiLai } = useTai(taiKhung, baoLoi)
  // Máy chủ chỉ trả khung trống; giữ lại chuỗi giờ gốc để gửi đúng khi đặt.
  const gio = new Map((khung?.khung ?? []).map((k) => [ms(k.batDau), k.batDau]))

  const gui = async () => {
    const batDau = slot ? gio.get(slot) : undefined
    if (!batDau || !goi) return
    setBusy(true)
    try {
      if (doi) await api.doiLich(doi, batDau)
      else await api.datLich({ goiId: goi.goiId, participantId: goi.participantId, hlvId, batDau, thoiLuongPhut: thoiLuong })
      say(doi ? 'Đã đổi lịch buổi tập' : 'Đã đặt lịch')
      nav('/', { replace: true })
    } catch (e) {
      baoLoi(e)
      setSlot(null)
      setBusy(false)
      taiLai()
    }
  }

  return (
    <Page title={doi ? 'Đổi lịch PT' : 'Đặt lịch PT'} back>
      {dsGoi.length > 1 && !doi && (
        <Section title="Chọn gói">
          <div className="chips">{dsGoi.map((g) => <Chip key={`${g.goiId}-${g.participantId}`} active={g === goi} onClick={() => { setChonGoi(g); setChonHlv(''); setDsHlv([]); setSlot(null) }}>{g.tenGoi}</Chip>)}</div>
        </Section>
      )}
      {data && dsGoi.length === 0 && <Empty title="Không có gói PT đặt được" hint="Liên hệ CLB." />}
      {goi && (
        <>
          <Section title="HLV">
            {buoiCu ? <div className="card">{buoiCu.hlvTen}</div> : (
              <select className="input" value={hlvId} onChange={(e) => { setChonHlv(e.target.value); setSlot(null) }}>
                <option value="">Chọn HLV</option>
                {dsHlv.map((h) => <option key={h.id} value={h.id}>{h.hoTen}</option>)}
              </select>
            )}
          </Section>
          {!doi && (
            <Section title="Thời lượng">
              <div className="chips">{DURATIONS.map((d) => <Chip key={d} active={d === dur} onClick={() => { setDur(d); setSlot(null) }}>{d} phút</Chip>)}</div>
            </Section>
          )}
          <Section title="Chọn ngày"><DateStrip days={nextDays(now, 14)} value={day} onChange={(d) => { setDay(d); setSlot(null) }} /></Section>
          <Section title="Chọn giờ">
            {!hlvId ? <Empty title="Chọn HLV để xem giờ trống" /> : dangTai ? <Empty title="Đang tải giờ trống…" /> : (
              <SlotGrid
                slots={[...gio.keys()].map((start) => ({ start, free: true }))}
                value={slot}
                onChange={setSlot}
                emptyText={khung?.chuaXepCa.length ? 'HLV chưa có ca làm ngày này' : 'Hết khung trống ngày này'}
              />
            )}
          </Section>
          <div style={{ marginTop: 16 }}><Button block disabled={!slot || busy} onClick={() => void gui()}>{doi ? 'Lưu giờ mới' : 'Đặt lịch'}</Button></div>
        </>
      )}
    </Page>
  )
}

const XEM_LUI = 7
const XEM_TOI = 14

function LichHlv({ api, ten, baoLoi, thoat }: Ctx) {
  const { now, say } = useStore()
  const nav = useNavigate()
  const homNay = startOfDay(now)
  const [day, setDay] = useState(homNay)
  const tai = useCallback(() => api.lichHlv(ngayIso(homNay - XEM_LUI * DAY), ngayIso(homNay + (XEM_TOI - 1) * DAY)), [api, homNay])
  const { data, dangTai, taiLai } = useTai(tai, baoLoi)
  const buoi = (data ?? []).filter((b) => b.trangThai !== 'cancelled').sort((a, b) => ms(a.batDau) - ms(b.batDau))
  const trongNgay = buoi.filter((b) => sameDay(ms(b.batDau), day))

  const lam = async (viec: ThaoTac, b: Buoi) => {
    if (viec === 'doi-lich') return
    try {
      await api.thaoTacHlv(b.id, viec)
      if (viec === 'huy') say('Đã huỷ buổi tập')
      else say(viec === 'xac-nhan' ? 'Đã xác nhận buổi tập' : viec === 'vang' ? 'Đã ghi vắng' : 'Đã hoàn thành buổi tập')
      taiLai()
    } catch (e) {
      baoLoi(e)
    }
  }

  return (
    <Page title={ten} sub="HLV" right={<Button small kind="ghost" onClick={thoat}>Đăng xuất</Button>}>
      <div className="actions" style={{ marginTop: 0, marginBottom: 14 }}>
        <Button onClick={() => nav('/dat-ho')}>Đặt hộ hội viên</Button>
        <Button kind="ghost" onClick={() => nav('/lop')}>Lớp nhóm</Button>
        <Button kind="ghost" onClick={() => nav('/ban')}>Giờ bận</Button>
      </div>
      <DateStrip days={nextDays(homNay - XEM_LUI * DAY, XEM_LUI + XEM_TOI)} value={day} onChange={setDay} marks={new Set(buoi.map((b) => startOfDay(ms(b.batDau))))} />
      <Section title={`Buổi PT ${fmtDate(day)}`} action={<button type="button" className="link" onClick={taiLai}>Tải lại</button>}>
        {trongNgay.length === 0 ? <Empty title={dangTai ? 'Đang tải…' : 'Không có buổi nào'} /> : <div className="list">{trongNgay.map((b) => <TheBuoi key={b.id} b={b} khach lam={lam} />)}</div>}
      </Section>
    </Page>
  )
}

/** HLV đặt cho hội viên mà mình được giao phụ trách. */
function DatHo({ api, baoLoi }: Ctx) {
  const { now, say } = useStore()
  const nav = useNavigate()
  const tai = useCallback(() => api.goiHlv(), [api])
  const { data } = useTai(tai, baoLoi)
  const dsGoi = data?.filter((g) => g.datDuoc) ?? []
  const [goi, setGoi] = useState<GoiHlv | null>(null)
  const [dur, setDur] = useState(60)
  const [day, setDay] = useState(startOfDay(now))
  const [slot, setSlot] = useState<number | null>(null)
  const [busy, setBusy] = useState(false)

  const taiKhung = useCallback(
    () => (goi ? api.khungTrongHlv(goi.goiId, goi.participantId ?? '', ngayIso(day), dur) : Promise.resolve(null)),
    [api, goi, day, dur],
  )
  const { data: khung, dangTai, taiLai } = useTai(taiKhung, baoLoi)
  const gio = new Map((khung?.khung ?? []).map((k) => [ms(k.batDau), k.batDau]))

  const gui = async () => {
    const batDau = slot ? gio.get(slot) : undefined
    if (!batDau || !goi) return
    setBusy(true)
    try {
      const b = await api.datHo({ goiId: goi.goiId, participantId: goi.participantId, batDau, thoiLuongPhut: dur })
      say(b.trangThai === 'pending' ? 'Đã đặt, đang chờ xác nhận' : 'Đã đặt lịch cho hội viên')
      nav('/', { replace: true })
    } catch (e) {
      baoLoi(e)
      setSlot(null)
      setBusy(false)
      taiLai()
    }
  }

  return (
    <Page title="Đặt hộ hội viên" back>
      <Section title="Hội viên">
        {!data ? <Empty title="Đang tải…" /> : dsGoi.length === 0 ? (
          <Empty title="Chưa có hội viên còn gói PT do bạn phụ trách" hint="Nhờ quản lý gán HLV phụ trách cho gói." />
        ) : (
          <div className="chips">
            {dsGoi.map((g) => (
              <Chip key={`${g.goiId}-${g.participantId}`} active={g === goi} onClick={() => { setGoi(g); setSlot(null) }}>{g.khachTen}</Chip>
            ))}
          </div>
        )}
      </Section>
      {goi && (
        <>
          <p className="muted small" style={{ marginTop: 8 }}>{goi.tenGoi}{goi.khongGioiHan ? '' : ` · đặt thêm được ${goi.khaDung} buổi`} · {goi.locationTen}</p>
          <Section title="Thời lượng">
            <div className="chips">{DURATIONS.map((d) => <Chip key={d} active={d === dur} onClick={() => { setDur(d); setSlot(null) }}>{d} phút</Chip>)}</div>
          </Section>
          <Section title="Chọn ngày"><DateStrip days={nextDays(now, 14)} value={day} onChange={(d) => { setDay(d); setSlot(null) }} /></Section>
          <Section title="Chọn giờ">
            {dangTai ? <Empty title="Đang tải giờ trống…" /> : (
              <SlotGrid
                slots={[...gio.keys()].map((start) => ({ start, free: true }))}
                value={slot}
                onChange={setSlot}
                emptyText={khung?.chuaXepCa.length ? 'Bạn chưa có ca làm ngày này' : 'Hết khung trống ngày này'}
              />
            )}
          </Section>
          <div style={{ marginTop: 16 }}><Button block disabled={!slot || busy} onClick={() => void gui()}>Đặt lịch cho hội viên</Button></div>
        </>
      )}
    </Page>
  )
}

/** 05:30 → 22:30, bước 30 phút. Máy chủ kiểm lại trùng lịch. */
const MOC_GIO = Array.from({ length: 35 }, (_, i) => 330 + i * 30)

function BaoBan({ api, baoLoi }: Ctx) {
  const { now, say } = useStore()
  const tai = useCallback(() => api.gioBan(), [api])
  const { data, dangTai, taiLai } = useTai(tai, baoLoi)
  const [clb, setClb] = useState('')
  const [day, setDay] = useState(startOfDay(now))
  const [tu, setTu] = useState(720)
  const [den, setDen] = useState(840)
  const [lyDo, setLyDo] = useState('')
  const [busy, setBusy] = useState(false)
  const clbId = clb || data?.clb[0]?.id || ''

  const lam = async (viec: () => Promise<unknown>, xong: string) => {
    setBusy(true)
    try {
      await viec()
      say(xong)
      taiLai()
      return true
    } catch (e) {
      baoLoi(e)
      return false
    } finally {
      setBusy(false)
    }
  }

  return (
    <Page title="Giờ không nhận lịch" sub="Hội viên sẽ không đặt được PT trong các khung này" back>
      <form
        onSubmit={(e) => {
          e.preventDefault()
          void lam(
            () => api.baoBan({ locationId: clbId, ngay: ngayIso(day), batDau: fmtMinutes(tu), ketThuc: fmtMinutes(den), lyDo: lyDo.trim() }),
            'Đã chặn khung giờ',
          ).then((ok) => ok && setLyDo(''))
        }}
      >
        {(data?.clb.length ?? 0) > 1 && (
          <label className="field"><span>CLB</span>
            <select className="input" value={clbId} onChange={(e) => setClb(e.target.value)}>{data!.clb.map((c) => <option key={c.id} value={c.id}>{c.ten}</option>)}</select>
          </label>
        )}
        <label className="field"><span>Ngày</span>
          <select className="input" value={day} onChange={(e) => setDay(Number(e.target.value))}>{nextDays(now, 21).map((x) => <option key={x} value={x}>{fmtDate(x)}</option>)}</select>
        </label>
        <div className="row" style={{ gap: 10 }}>
          <label className="field grow"><span>Từ</span><select className="input" value={tu} onChange={(e) => setTu(Number(e.target.value))}>{MOC_GIO.map((m) => <option key={m} value={m}>{fmtMinutes(m)}</option>)}</select></label>
          <label className="field grow"><span>Đến</span><select className="input" value={den} onChange={(e) => setDen(Number(e.target.value))}>{MOC_GIO.map((m) => <option key={m} value={m}>{fmtMinutes(m)}</option>)}</select></label>
        </div>
        <label className="field"><span>Lý do</span><input className="input" value={lyDo} maxLength={200} required onChange={(e) => setLyDo(e.target.value)} placeholder="Ví dụ: khám bệnh, họp" /></label>
        <div style={{ marginTop: 12 }}><Button type="submit" block disabled={busy || !clbId}>Chặn khung giờ</Button></div>
      </form>
      <Section title="Đã chặn">
        {!data?.ban.length ? <Empty title={dangTai ? 'Đang tải…' : 'Chưa chặn khung nào'} /> : (
          <div className="list">
            {data.ban.map((b) => (
              <div className="card" key={b.id}>
                <div className="row">
                  <div className="grow">
                    <strong>{fmtDate(ms(b.batDau))}</strong>
                    <div className="muted small">{fmtTime(ms(b.batDau))} – {fmtTime(ms(b.ketThuc))}{b.lyDo ? ` · ${b.lyDo}` : ''}</div>
                  </div>
                  {b.tuHuyDuoc ? <Button small kind="ghost" disabled={busy} onClick={() => void lam(() => api.boBan(b.id), 'Đã bỏ chặn')}>Bỏ chặn</Button> : <span className="muted small">Quản lý chặn</span>}
                </div>
              </div>
            ))}
          </div>
        )}
      </Section>
    </Page>
  )
}

function TheLop({ l, children }: { l: LopBuoi; children?: React.ReactNode }) {
  return (
    <div className="card">
      <div className="row">
        <div className="grow">
          <strong>{l.ten}</strong>
          <div className="muted small">{fmtDate(ms(l.batDau))} · {fmtTime(ms(l.batDau))} – {fmtTime(ms(l.ketThuc))}</div>
          <div className="muted small">{[l.hlvTen, l.studioTen, l.locationTen].filter(Boolean).join(' · ')}</div>
          <div className="muted small">
            {l.soDangKy}/{l.siSoToiDa} chỗ
            {l.trangThai === 'cancelled' ? ' · Buổi đã huỷ' : l.dangKy === 'ca-khoa' ? ' · Bạn đăng ký cả khoá' : l.dangKy ? ' · Đã đăng ký' : ''}
          </div>
        </div>
        {children}
      </div>
    </div>
  )
}

function LopHoiVien({ api, baoLoi }: Ctx) {
  const { say } = useStore()
  const tai = useCallback(() => api.lop(), [api])
  const { data, dangTai, taiLai } = useTai(tai, baoLoi)
  const [busy, setBusy] = useState(false)
  const [hoi, setHoi] = useState<LopBuoi | null>(null)

  const lam = async (viec: () => Promise<unknown>, xong: string) => {
    setBusy(true)
    try {
      await viec()
      say(xong)
    } catch (e) {
      baoLoi(e)
    }
    setBusy(false)
    taiLai()
  }

  return (
    <Page title="Lớp nhóm" sub="14 ngày tới" back>
      {!data?.length ? <Empty title={dangTai ? 'Đang tải…' : 'Chưa có lớp nào cho bạn'} hint={dangTai ? undefined : 'Chỉ gói có quyền học lớp nhóm mới đăng ký được.'} /> : (
        <div className="list">
          {data.map((l) => (
            <TheLop key={l.id} l={l}>
              {l.thaoTac.includes('dang-ky') && <Button small disabled={busy} onClick={() => void lam(() => api.dangKyLop(l.id), 'Đã đăng ký lớp')}>Đăng ký</Button>}
              {l.thaoTac.includes('huy') && <Button small kind="ghost" disabled={busy} onClick={() => setHoi(l)}>Huỷ</Button>}
              {!l.dangKy && l.thaoTac.length === 0 && l.soDangKy >= l.siSoToiDa && <span className="muted small">Hết chỗ</span>}
              {l.dangKy === 'buoi' && l.trangThai === 'scheduled' && !l.thaoTac.includes('huy') && <span className="muted small">Quá hạn huỷ</span>}
            </TheLop>
          ))}
        </div>
      )}
      <Sheet open={!!hoi} title="Huỷ đăng ký buổi này?" onClose={() => setHoi(null)}>
        {hoi && <p>{hoi.ten} · {fmtDate(ms(hoi.batDau))} {fmtTime(ms(hoi.batDau))}</p>}
        <div className="actions">
          <Button kind="ghost" onClick={() => setHoi(null)}>Không</Button>
          <Button onClick={() => { const l = hoi!; setHoi(null); void lam(() => api.huyLop(l.id), 'Đã huỷ đăng ký') }}>Đồng ý</Button>
        </div>
      </Sheet>
    </Page>
  )
}

/** HLV: buổi lớp mình dạy; bấm "Học viên" để thêm / bỏ người đăng ký lẻ. */
function LopHlv({ api, baoLoi }: Ctx) {
  const tai = useCallback(() => api.lopHlv(), [api])
  const { data, dangTai, taiLai } = useTai(tai, baoLoi)
  const [chon, setChon] = useState<string | null>(null)
  const buoi = data?.find((l) => l.id === chon)

  return (
    <Page title="Lớp tôi dạy" sub="14 ngày tới" back>
      {!data?.length ? <Empty title={dangTai ? 'Đang tải…' : 'Bạn chưa có buổi lớp nào'} /> : (
        <div className="list">
          {data.map((l) => (
            <TheLop key={l.id} l={l}>
              <Button small kind="ghost" onClick={() => setChon(l.id)}>Học viên</Button>
            </TheLop>
          ))}
        </div>
      )}
      <Sheet open={!!buoi} title={buoi ? `${buoi.ten} · ${fmtDate(ms(buoi.batDau))}` : ''} onClose={() => setChon(null)}>
        {buoi && <HocVienLop key={buoi.id} api={api} baoLoi={baoLoi} l={buoi} doi={taiLai} />}
      </Sheet>
    </Page>
  )
}

function HocVienLop({ api, baoLoi, l, doi }: { api: Api; baoLoi: Ctx['baoLoi']; l: LopBuoi; doi: () => void }) {
  const { now, say } = useStore()
  const tai = useCallback(() => api.hocVien(l.id), [api, l.id])
  const { data, taiLai } = useTai(tai, baoLoi)
  const [q, setQ] = useState('')
  const [tim, setTim] = useState<HocVienChon[] | null>(null)
  const [busy, setBusy] = useState(false)
  const conNhan = l.trangThai === 'scheduled' && ms(l.batDau) > now

  const lam = async (viec: () => Promise<unknown>, xong: string) => {
    setBusy(true)
    try {
      await viec()
      say(xong)
      setTim(null)
      setQ('')
      taiLai()
      doi()
    } catch (e) {
      baoLoi(e)
    }
    setBusy(false)
  }

  return (
    <>
      {!data?.length ? <p className="muted small">Chưa có học viên.</p> : data.map((h) => (
        <div className="row" key={h.dangKyId} style={{ padding: '6px 0' }}>
          <span className="grow">{h.khachTen}</span>
          {h.caKhoa ? <span className="muted small">Cả khoá</span> : (
            <Button small kind="ghost" disabled={busy} onClick={() => void lam(() => api.boHocVien(l.id, h.dangKyId), 'Đã bỏ khỏi buổi')}>Bỏ</Button>
          )}
        </div>
      ))}
      {conNhan && (
        <form
          onSubmit={(e) => {
            e.preventDefault()
            api.timHocVien(l.id, q.trim()).then(setTim, baoLoi)
          }}
        >
          <label className="field"><span>Thêm hội viên (tên, mã hoặc số điện thoại)</span>
            <input className="input" value={q} minLength={2} required onChange={(e) => setQ(e.target.value)} />
          </label>
          <Button type="submit" block kind="ghost">Tìm</Button>
          {tim?.length === 0 && <p className="muted small">Không có hội viên đủ điều kiện khớp từ khoá.</p>}
          {tim?.map((h) => (
            <div className="row" key={h.khachId} style={{ padding: '6px 0' }}>
              <span className="grow">{h.hoTen}{h.maKhach ? <span className="muted small"> · {h.maKhach}</span> : null}</span>
              <Button small disabled={busy} onClick={() => void lam(() => api.themHocVien(l.id, h.khachId), 'Đã thêm vào buổi')}>Thêm</Button>
            </div>
          ))}
        </form>
      )}
    </>
  )
}
