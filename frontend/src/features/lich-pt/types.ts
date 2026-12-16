/* Dữ liệu cụm Lịch PT — khớp từng field với VLF_CRM_Backend/.../dto/lichpt/LichPtViews.java
   (LichPtController, /api/v1/lich-pt). */

import type { Paged } from '@/lib/api/types';

export interface Clb {
  id: string;
  ten: string;
}

export interface Hlv {
  id: string;
  hoTen: string;
  locationIds: string[];
}

export interface Quyen {
  datLich: boolean;
  override: boolean;
  /** employees.id của người đang xem — HLV dùng để lọc "lịch của tôi". */
  toiLaHlvId?: string;
  /** Sửa luật thời gian Lịch PT (Quản lý trở lên; luật chung: Quản trị / Giám đốc). */
  cauHinh: boolean;
}

/** Luật thời gian buổi PT đang áp dụng (pt_booking_policies). */
export interface CauHinhPt {
  /** undefined = luật chung của đơn vị. */
  locationId?: string;
  /** CLB có luật riêng (không dùng luật chung). */
  rieng: boolean;
  /** Đặt xong ở "Chờ xác nhận", PT / lễ tân bấm Xác nhận. */
  canXacNhan: boolean;
  moCheckInTruocPhut: number;
  /** Sau giờ bắt đầu: trong ân hạn còn check-in; quá thì ghi Vắng. */
  anHanPhut: number;
  /** Hạn đổi lịch trước giờ tập; undefined = theo hạn huỷ của từng gói. */
  hanDoiLichPhut?: number;
  /** Huỷ muộn có trừ buổi; undefined = theo thiết lập của từng gói. */
  huyMuonTruBuoi?: boolean;
  maxAdvanceDays: number;
  maxDailySessions: number;
  /** 15 = no extra restriction. */
  minSessionMinutes: number;
  /** Break between two sessions of a coach; 0 = none. */
  sessionGapMinutes: number;
  /** false = only the assigned coach, unless the user may override. */
  allowOtherCoach: boolean;
  /** Khi bật trừ: huỷ sát giờ hơn số phút này là huỷ muộn. */
  hanHuyPhut?: number;
}

export interface DatCauHinhInput {
  locationId?: string;
  canXacNhan: boolean;
  moCheckInTruocPhut: number;
  anHanPhut: number;
  /** null = theo hạn huỷ của gói. */
  hanDoiLichPhut: number | null;
  huyMuonTruBuoi: boolean;
  hanHuyPhut: number | null;
  maxAdvanceDays: number;
  maxDailySessions: number;
  minSessionMinutes: number;
  sessionGapMinutes: number;
  allowOtherCoach: boolean;
}

/** Khung giờ trống (PTB-01): HLV rảnh trọn khung trong ca làm và giờ CLB. */
export interface KhungTrong {
  hlvId: string;
  hlvTen: string;
  ngay: string;
  batDau: string;
  ketThuc: string;
}

export interface KetQuaKhungTrong {
  locationId: string;
  thoiLuongPhut: number;
  khung: KhungTrong[];
  /** Ngày HLV chưa có ca ở CLB — không tính khung trống. */
  chuaXepCa: { hlvId: string; ngay: string }[];
  /** 'NO_AVAILABLE_SLOT' khi không có khung nào. */
  ma?: string;
}

export interface KhungTrongParams {
  locationId: string;
  hlvId?: string;
  tuNgay: string;
  denNgay: string;
  thoiLuong: number;
}

export interface DanhMucPt {
  clb: Clb[];
  hlv: Hlv[];
  quyen: Quyen;
  cauHinh: CauHinhPt;
}

export type TrangThaiBuoi = 'pending' | 'confirmed' | 'checked_in' | 'completed' | 'no_show' | 'cancelled';
export type ThaoTacBuoi = 'xac-nhan' | 'doi-lich' | 'huy' | 'check-in' | 'hoan-thanh' | 'vang' | 'override';

export interface BuoiPt {
  id: string;
  sessionId: string;
  hlvId?: string;
  hlvTen?: string;
  khachId: string;
  khachTen: string;
  soDienThoai?: string;
  maKhach?: string;
  membershipId?: string;
  maGoi?: string;
  entitlementId?: string;
  tenDichVu?: string;
  locationId: string;
  locationTen: string;
  batDau: string;
  ketThuc: string;
  trangThai: TrangThaiBuoi;
  /** Buổi tập thử PT F0 / FA (của lead hoặc hội viên) — thao tác ngay ở Lịch PT, không trừ buổi. */
  laTapThu: boolean;
  ghiChu?: string;
  daTruBuoi: boolean;
  /** Số buổi khả dụng của gói; undefined = không giới hạn / buổi thử. */
  conLai?: number;
  checkInLuc?: string;
  xongLuc?: string;
  thaoTac: ThaoTacBuoi[];
  /** Check-in muộn nhất (giờ bắt đầu + ân hạn); quá mốc này chỉ còn ghi Vắng. */
  hanCheckIn?: string;
  /** Sau mốc này không đổi lịch được nữa (trừ Quản lý). */
  hanDoiLich?: string;
  /** SRS v2.2 — loại hình tập luyện: buổi trong gói / buổi tặng / tập thử F0 / FA. */
  loaiBuoi?: LoaiBuoi;
  /** Buổi tập thử: lead theo dõi bán (hội viên: lead "Bán thêm" nhu cầu PT). */
  leadId?: string;
  /** Buổi tập thử của khách tiềm năng (lead) hay của hội viên. */
  doiTuongThu?: 'lead' | 'hoi-vien';
  /** Mã buổi tập thử TRY-0001. */
  maThu?: string;
  /** When the member confirmed the session in the A One app; only completed sessions can have it. */
  customerConfirmedAt?: string;
}

/** 31/10 — đặt F0 / FA: hội viên (khachId) hoặc khách tiềm năng (leadId). */
export interface DatTapThuInput {
  khachId?: string;
  leadId?: string;
  loai: 'f0' | 'fa';
  hlvId: string;
  batDau: string;
  thoiLuongPhut?: number;
  locationId?: string;
  ghiChu?: string;
}

export interface BuoiThuHoiVien {
  bookingId: string;
  trangThai: TrangThaiBuoi;
  batDau: string;
}

/** Hội viên và suất F0 / FA của chu kỳ 3 tháng hiện tại. `datDuoc` trống = đã đặt đủ F0 và FA. */
export interface HoiVienTapThu {
  khachId: string;
  khachTen: string;
  soDienThoai?: string;
  maKhach?: string;
  maHoiVien?: string;
  locationId: string;
  locationTen?: string;
  chuKy: number;
  chuKyTu: string;
  chuKyDen: string;
  conNgay: number;
  f0?: BuoiThuHoiVien;
  fa?: BuoiThuHoiVien;
  datDuoc?: 'f0' | 'fa';
  leadId?: string;
}

export interface HoiVienTapThuParams {
  locationId?: string;
  search?: string;
  chuaDung?: boolean;
}

export type LoaiBuoi = 'goi' | 'tang' | 'foc' | 'f0' | 'fa';

export interface Khoang {
  hlvId: string;
  loai: 'ca' | 'tu-van' | 'nghi' | 'lop' | 'chan';
  batDau: string;
  ketThuc: string;
  locationId?: string;
  ghiChu?: string;
}

/** Club opening hours of one day (S-13B); only clubs that declared hours. */
export interface OpeningHours {
  locationId: string;
  /** yyyy-MM-dd */
  date: string;
  opensAt?: string;
  closesAt?: string;
  closed: boolean;
}

export interface LichPt {
  buoi: BuoiPt[];
  ca: Khoang[];
  ban: Khoang[];
  openingHours?: OpeningHours[];
}

export interface LichParams {
  tuNgay: string;
  denNgay: string;
  locationId?: string;
  hlvId?: string;
}

export interface GoiPt {
  entitlementId: string;
  membershipId: string;
  maGoi: string;
  trangThaiGoi: string;
  khachId: string;
  khachTen: string;
  soDienThoai?: string;
  maKhach?: string;
  participantId: string;
  tenDichVu: string;
  khongGioiHan: boolean;
  tong?: number;
  daDung: number;
  dangGiu: number;
  conLai?: number;
  khaDung?: number;
  moiBuoiTru: number;
  hieuLucTu?: string;
  hetHan?: string;
  hlvPhuTrachId?: string;
  hlvPhuTrachTen?: string;
  locationId: string;
  locationTen: string;
  buoiSapToi: number;
  datDuoc: boolean;
  /** Buổi tặng của gói và số buổi tặng còn đặt được (SRS v2.2); không có = gói không có buổi tặng. */
  buoiTang?: number;
  buoiTangConLai?: number;
  /** Tên gói đã bán (vd. "PT 24 buổi") — phân biệt khi khách có nhiều gói PT. */
  tenGoi?: string;
}

export interface GoiParams {
  locationId?: string;
  search?: string;
  hlvId?: string;
  tatCa?: boolean;
}

export interface DongSoCai {
  id: string;
  loai: 'grant' | 'bonus' | 'consume' | 'reversal' | 'adjustment';
  soBuoi: number;
  luc: string;
  lyDo?: string;
  nguoiThucHien?: string;
  bookingId?: string;
}

export interface LichSuGoi {
  goi: GoiPt;
  soCai: DongSoCai[];
  buoi: BuoiPt[];
}

export interface DatLichInput {
  entitlementId: string;
  participantId?: string;
  hlvId: string;
  /** ISO hoặc giờ địa phương 'YYYY-MM-DDTHH:mm' (backend hiểu theo giờ CLB). */
  batDau: string;
  thoiLuongPhut: number;
  locationId?: string;
  ghiChu?: string;
}

export interface DoiLichInput {
  batDau: string;
  thoiLuongPhut?: number;
  hlvId?: string;
  lyDo: string;
}

/** Face ID check-in options for one booking (sổ lỗi #8). */
export interface FaceCheckInOptions {
  /** Member face devices of the club; empty = the club has no device, camera only. */
  devices: { id: string; name: string }[];
  /** Camera face service is on. */
  camera: boolean;
  /** The customer has a registered face profile (needed for the camera). */
  hasProfile: boolean;
  /** Server time to wait from for a device scan. */
  since: string;
}

export interface FaceDeviceWait {
  done: boolean;
  booking?: BuoiPt;
}

export interface OverrideInput {
  trangThai: Exclude<TrangThaiBuoi, 'pending'>;
  /** giu: không đụng sổ; tru: trừ một buổi; hoan: hoàn buổi đã trừ. */
  buoi: 'giu' | 'tru' | 'hoan';
  lyDo: string;
}

/** Coach card while booking (S-26, GET /lich-pt/coaches/{id}/card): Pro Skill profile without pay data. */
export interface CoachCard {
  id: string;
  code?: string;
  fullName: string;
  nickname?: string;
  photoUrl?: string;
  title?: string;
  rank?: string;
  /** Display names. */
  coachTypes: string[];
  specialties: string[];
  certificates: { name: string; issuer?: string; year?: string }[];
  yearsOfExperience?: string;
  experience: { place?: string; role?: string; fromYear?: string; toYear?: string }[];
  philosophy?: string;
  languages?: string;
  achievements: string[];
  /** false = the coach has no Pro Skill profile yet. */
  hasProfile: boolean;
}

/* Member confirmations and ratings of PT sessions (GET /lich-pt/ratings). */

export interface RatingsParams {
  locationId?: string;
  coachId?: string;
  /** YYYY-MM-DD, by session date; empty = the last 30 days. */
  from?: string;
  to?: string;
  page: number;
  pageSize: number;
}

export interface CoachRatingSummary {
  coachId: string;
  coachName: string;
  confirmed: number;
  /** Null when nobody gave that rating. */
  averageSessionRating: number | null;
  averageCoachRating: number | null;
}

export interface SessionReview {
  bookingId: string;
  startsAt: string;
  coachName: string;
  customerName: string;
  locationName: string;
  sessionRating: number | null;
  coachRating: number | null;
  comment: string | null;
  confirmedAt: string;
}

export interface RatingsReport {
  /** False = a coach seeing only their own averages; `reviews` is then empty. */
  canReadReviews: boolean;
  coaches: CoachRatingSummary[];
  reviews: Paged<SessionReview>;
}

/* FOC (V87): company-gifted PT package. Granting / adjusting needs PT_FOC_GRANT at the club. */
export interface FocGrant {
  id: string;
  membershipId: string;
  membershipNo: string;
  customerId: string;
  branchId: string;
  branchName: string;
  /** Current total sessions. */
  sessions: number;
  used: number;
  reserved: number;
  available: number;
  status: string;
  validUntil: string | null;
  reason: string;
  grantedByName: string | null;
  grantedAt: string;
  canManage: boolean;
}

export interface FocGrantInput {
  customerId: string;
  branchId: string;
  sessions: number;
  reason: string;
}

export interface FocAdjustInput {
  sessions: number;
  reason: string;
}
