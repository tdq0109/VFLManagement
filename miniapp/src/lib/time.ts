const DOW = ['Chủ nhật', 'Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy']
const DOW_SHORT = ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7']

export const MIN = 60_000
export const DAY = 24 * 60 * MIN

const p2 = (n: number) => String(n).padStart(2, '0')

export function startOfDay(ts: number): number {
  const d = new Date(ts)
  d.setHours(0, 0, 0, 0)
  return d.getTime()
}

export function addDays(ts: number, n: number): number {
  const d = new Date(ts)
  d.setDate(d.getDate() + n)
  return d.getTime()
}

/** Đặt giờ trong ngày (phút từ 00:00) cho ngày của `day`. */
export function atMinutes(day: number, minutes: number): number {
  const d = new Date(startOfDay(day))
  d.setMinutes(minutes)
  return d.getTime()
}

export function minutesOfDay(ts: number): number {
  const d = new Date(ts)
  return d.getHours() * 60 + d.getMinutes()
}

export function sameDay(a: number, b: number): boolean {
  return startOfDay(a) === startOfDay(b)
}

export function fmtTime(ts: number): string {
  const d = new Date(ts)
  return `${p2(d.getHours())}:${p2(d.getMinutes())}`
}

export function fmtMinutes(m: number): string {
  return `${p2(Math.floor(m / 60))}:${p2(m % 60)}`
}

export function fmtRange(start: number, durationMin: number): string {
  return `${fmtTime(start)} – ${fmtTime(start + durationMin * MIN)}`
}

export function fmtDate(ts: number): string {
  const d = new Date(ts)
  return `${p2(d.getDate())}/${p2(d.getMonth() + 1)}/${d.getFullYear()}`
}

export function fmtDayMonth(ts: number): string {
  const d = new Date(ts)
  return `${p2(d.getDate())}/${p2(d.getMonth() + 1)}`
}

export function dowName(ts: number): string {
  return DOW[new Date(ts).getDay()]
}

export function dowShort(ts: number): string {
  return DOW_SHORT[new Date(ts).getDay()]
}

/** "Hôm nay", "Ngày mai" hoặc "Thứ ba, 02/12". */
export function relDay(ts: number, now: number): string {
  const diff = Math.round((startOfDay(ts) - startOfDay(now)) / DAY)
  if (diff === 0) return 'Hôm nay'
  if (diff === 1) return 'Ngày mai'
  if (diff === -1) return 'Hôm qua'
  return `${dowName(ts)}, ${fmtDayMonth(ts)}`
}

/** "Còn 3 giờ 20 phút" / "Còn 45 phút". */
export function fmtCountdown(ms: number): string {
  const m = Math.max(0, Math.round(ms / MIN))
  if (m < 60) return `${m} phút`
  const h = Math.floor(m / 60)
  const r = m % 60
  return r ? `${h} giờ ${r} phút` : `${h} giờ`
}
