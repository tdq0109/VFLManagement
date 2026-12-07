// Gọi API Mini App của ERP (/api/v1/ung-dung). Mọi luật nằm ở máy chủ; app chỉ hiển thị và gửi thao tác.
// Hình dạng dữ liệu bám theo UngDungViews / LichPtViews ở backend.
import type { PtStatus } from '../lib/types'

export const IS_API: boolean = typeof __API__ !== 'undefined' && __API__ === true

export type VaiTro = 'hoi-vien' | 'hlv'

export interface Phien { token: string; vaiTro: VaiTro; ten: string }

export interface Goi {
  goiId: string
  participantId?: string
  tenGoi: string
  trangThai: string
  hlvPhuTrachId?: string
  hlvPhuTrachTen?: string
  locationTen?: string
  khongGioiHan: boolean
  tong?: number
  daDung: number
  conLai?: number
  khaDung?: number
  hetHan?: string
  datDuoc: boolean
}

export interface Hlv { id: string; hoTen: string }

export type ThaoTac = 'doi-lich' | 'huy' | 'xac-nhan' | 'hoan-thanh' | 'vang'

export interface Buoi {
  id: string
  goiId?: string
  hlvId: string
  hlvTen: string
  khachTen?: string
  locationTen?: string
  batDau: string
  ketThuc: string
  trangThai: PtStatus
  daTruBuoi: boolean
  hanDoiLich?: string
  thaoTac: ThaoTac[]
  /** When the member confirmed they did this session. */
  customerConfirmedAt?: string
  /** Completed, not yet confirmed, and the viewer is the member. */
  canConfirm?: boolean
}

/** Ratings are 1–5; everything is optional. */
export interface ConfirmAttendance { sessionRating?: number; coachRating?: number; comment?: string }

export interface KhungTrong {
  khung: { batDau: string }[]
  /** Ngày HLV chưa được xếp ca. */
  chuaXepCa: unknown[]
}

/** Gói HLV phụ trách (đặt hộ). */
export interface GoiHlv {
  goiId: string
  participantId?: string
  khachTen: string
  tenGoi: string
  locationTen?: string
  khongGioiHan: boolean
  conLai?: number
  khaDung?: number
  datDuoc: boolean
}

export interface GioBan {
  clb: { id: string; ten: string }[]
  ban: { id: string; batDau: string; ketThuc: string; lyDo?: string; tuHuyDuoc: boolean }[]
}

/** Một buổi lớp nhóm. `hanHuy`: hạn hội viên tự huỷ đăng ký lẻ. */
export interface LopBuoi {
  id: string
  ten: string
  danhMucTen?: string
  batDau: string
  ketThuc: string
  hlvTen?: string
  studioTen?: string
  locationTen?: string
  trangThai: string
  siSoToiDa: number
  soDangKy: number
  dangKy?: 'buoi' | 'ca-khoa'
  hanHuy?: string
  thaoTac: ('dang-ky' | 'huy')[]
}

export interface HocVien { dangKyId: string; khachTen: string; caKhoa: boolean }
export interface HocVienChon { khachId: string; hoTen: string; maKhach?: string }

export class ApiError extends Error {
  constructor(message: string, readonly status: number) {
    super(message)
  }
}

/** Câu báo lỗi của máy chủ (ProblemDetails): ưu tiên lỗi gắn vào ô, rồi tới tiêu đề. */
export function cauBaoLoi(body: unknown, status: number): string {
  const b = (body ?? {}) as { title?: string; errors?: Record<string, string[]> }
  const oDau = b.errors ? Object.values(b.errors)[0]?.[0] : undefined
  return oDau ?? b.title ?? `Máy chủ báo lỗi ${status}`
}

async function goi<T>(path: string, token: string | null, body?: unknown): Promise<T> {
  const headers: Record<string, string> = {}
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  let res: Response
  try {
    res = await fetch(`/api/v1/ung-dung${path}`, {
      method: body === undefined ? 'GET' : 'POST',
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError('Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.', 0)
  }
  const data: unknown = await res.json().catch(() => null)
  if (!res.ok) throw new ApiError(cauBaoLoi(data, res.status), res.status)
  return data as T
}

export const dangNhapThu = (soDienThoai: string, ma: string, vaiTro: VaiTro) =>
  goi<Phien>('/dang-nhap-thu', null, { soDienThoai, ma, vaiTro })

export function taoApi(token: string) {
  const q = (o: Record<string, string | number>) => new URLSearchParams(Object.entries(o).map(([k, v]) => [k, String(v)])).toString()
  return {
    toi: () => goi<{ ten: string; goi: Goi[] }>('/toi', token),
    hlv: (goiId: string) => goi<Hlv[]>(`/pt/hlv?${q({ goiId })}`, token),
    khungTrong: (goiId: string, hlvId: string, ngay: string, thoiLuong: number) =>
      goi<KhungTrong>(`/pt/khung-trong?${q({ goiId, hlvId, ngay, thoiLuong })}`, token),
    buoiCuaToi: () => goi<Buoi[]>('/pt', token),
    datLich: (in_: { goiId: string; participantId?: string; hlvId: string; batDau: string; thoiLuongPhut: number; ghiChu?: string }) =>
      goi<Buoi>('/pt', token, in_),
    doiLich: (id: string, batDau: string) => goi<Buoi>(`/pt/${id}/doi-lich`, token, { batDau }),
    huy: (id: string) => goi<Buoi>(`/pt/${id}/huy`, token, {}),
    confirmAttendance: (id: string, input: ConfirmAttendance) => goi<null>(`/pt/${id}/confirm-attendance`, token, input),
    lichHlv: (tuNgay: string, denNgay: string) => goi<Buoi[]>(`/hlv/lich?${q({ tuNgay, denNgay })}`, token),
    thaoTacHlv: (id: string, viec: 'xac-nhan' | 'hoan-thanh' | 'vang' | 'huy') => goi<Buoi>(`/hlv/pt/${id}/${viec}`, token, {}),
    goiHlv: () => goi<GoiHlv[]>('/hlv/goi', token),
    khungTrongHlv: (goiId: string, participantId: string, ngay: string, thoiLuong: number) =>
      goi<KhungTrong>(`/hlv/khung-trong?${q({ goiId, participantId, ngay, thoiLuong })}`, token),
    datHo: (in_: { goiId: string; participantId?: string; batDau: string; thoiLuongPhut: number }) => goi<Buoi>('/hlv/pt', token, in_),
    lop: () => goi<LopBuoi[]>('/lop', token),
    dangKyLop: (id: string) => goi<null>(`/lop/${id}/dang-ky`, token, {}),
    huyLop: (id: string) => goi<null>(`/lop/${id}/huy`, token, {}),
    lopHlv: () => goi<LopBuoi[]>('/hlv/lop', token),
    hocVien: (id: string) => goi<HocVien[]>(`/hlv/lop/${id}`, token),
    timHocVien: (id: string, tim: string) => goi<HocVienChon[]>(`/hlv/lop/${id}/hoi-vien?${q({ q: tim })}`, token),
    themHocVien: (id: string, khachId: string) => goi<null>(`/hlv/lop/${id}/them`, token, { khachId }),
    boHocVien: (id: string, dangKyId: string) => goi<null>(`/hlv/lop/${id}/bo/${dangKyId}`, token, {}),
    gioBan: () => goi<GioBan>('/hlv/ban', token),
    baoBan: (in_: { locationId: string; ngay: string; batDau: string; ketThuc: string; lyDo: string }) => goi<null>('/hlv/ban', token, in_),
    boBan: (id: string) => goi<null>(`/hlv/ban/${id}/huy`, token, {}),
  }
}

export type Api = ReturnType<typeof taoApi>

/** yyyy-MM-dd theo giờ máy (không dùng toISOString vì lệch ngày ở múi giờ +7). */
export function ngayIso(ts: number): string {
  const d = new Date(ts)
  const p2 = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p2(d.getMonth() + 1)}-${p2(d.getDate())}`
}
