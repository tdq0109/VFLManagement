// Mô hình dữ liệu của A One. Tên và trạng thái bám theo backend ERP (lich-pt, lop-nhom) để sau này nối API không phải đổi nghĩa.

export type Role = 'member' | 'trainer'

export interface Branch {
  id: string
  name: string
  address: string
  /** Giờ mở cửa CLB, phút trong ngày (vd 330 = 05:30). */
  openMin: number
  closeMin: number
}

export interface Room {
  id: string
  branchId: string
  name: string
  capacity: number
}

export interface Trainer {
  id: string
  name: string
  title: string
  branchId: string
  tone: string // màu nền avatar
  /** Ca làm do quản lý xếp (employee_shifts). days: 0=CN … 6=T7. */
  shift: { days: number[]; fromMin: number; toMin: number }
}

export interface Member {
  id: string
  name: string
  phone: string
  tone: string
  /** Gói hội viên có quyền lợi lớp nhóm (usage_kind = class). */
  groupClassUntil: number | null
}

export interface PtPackage {
  id: string
  memberId: string
  name: string
  trainerId: string
  branchId: string
  total: number
  /** Số buổi đã dùng từ trước khi có A One (sổ cái cũ). */
  usedBase: number
  validUntil: number
}

export type PtStatus = 'pending' | 'confirmed' | 'checked_in' | 'completed' | 'no_show' | 'cancelled'

export interface PtSession {
  id: string
  memberId: string
  trainerId: string
  branchId: string
  packageId: string
  start: number
  durationMin: number
  status: PtStatus
  createdBy: Role
  note?: string
  /** Huỷ muộn bị trừ buổi. */
  deducted?: boolean
}

export interface ClassType {
  id: string
  name: string
  level: string
  durationMin: number
  tone: string
}

export interface ClassSession {
  id: string
  typeId: string
  branchId: string
  roomId: string
  trainerId: string
  start: number
  durationMin: number
  capacity: number
  registered: string[] // memberId
  status: 'open' | 'cancelled'
}

export interface Block {
  id: string
  trainerId: string
  start: number
  end: number
  reason: string
}

export interface Policy {
  /** Buổi đặt xong chờ HLV / lễ tân xác nhận. */
  canXacNhan: boolean
  moCheckInTruocPhut: number
  anHanPhut: number
  /** Huỷ / đổi lịch trước giờ tập tối thiểu bấy nhiêu phút thì không mất buổi. */
  hanHuyPhut: number
  /** Hội viên chỉ đặt được các khung bắt đầu sau bây giờ ít nhất bấy nhiêu phút. */
  datTruocPhut: number
}

export interface Db {
  branches: Branch[]
  rooms: Room[]
  trainers: Trainer[]
  members: Member[]
  packages: PtPackage[]
  classTypes: ClassType[]
  pt: PtSession[]
  classes: ClassSession[]
  blocks: Block[]
  policy: Policy
}

export interface Account {
  role: Role
  /** memberId hoặc trainerId */
  id: string
  name: string
  phone: string
  avatar?: string
}
