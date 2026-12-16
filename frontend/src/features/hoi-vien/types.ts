import type { IsoDate } from '@/lib/api/types';

/* Kiểu + khoá i18n của nhãn nhóm Hội viên; đọc nhãn bằng
   t(HOI_VIEN_STATUS_KHOA[s]). Đây là khuôn cho các nhóm nghiệp vụ còn lại.

   Giữ hình Record<HoiVienStatus, string> thay vì ghép khoá lúc chạy, để thêm
   một trạng thái mà quên khai nhãn là lỗi biên dịch chứ không phải một ô trống
   trên màn. */

export type HoiVienProfileStatus = 'dang-hoat-dong' | 'bi-khoa' | 'luu-tru';
/* SRS v2.1 SYS-15 (V38): Tạm khoá / Hết hạn suy từ gói (trigger + JOB-18), không đặt tay —
   nên tách khỏi HoiVienProfileStatus (thứ nút đổi trạng thái gửi lên). */
export type HoiVienTrangThaiTheoGoi = 'tam-khoa' | 'het-han';
/** Trạng thái lọc được trên danh sách. */
export type HoiVienLocStatus = HoiVienProfileStatus | HoiVienTrangThaiTheoGoi;
export type HoiVienStatus = HoiVienLocStatus | 'khong-xac-dinh';

export const HOI_VIEN_STATUS_KHOA: Record<HoiVienStatus, string> = {
  'dang-hoat-dong': 'hoiVien.trangThai.dang-hoat-dong',
  'bi-khoa': 'hoiVien.trangThai.bi-khoa',
  'luu-tru': 'hoiVien.trangThai.luu-tru',
  'tam-khoa': 'hoiVien.trangThai.tam-khoa',
  'het-han': 'hoiVien.trangThai.het-han',
  'khong-xac-dinh': 'hoiVien.trangThai.khong-xac-dinh',
};

export const HOI_VIEN_STATUS_ORDER: HoiVienLocStatus[] = [
  'dang-hoat-dong',
  'tam-khoa',
  'het-han',
  'bi-khoa',
  'luu-tru',
];

export type GioiTinh = 'nam' | 'nu' | 'khac';

export const GIOI_TINH_KHOA: Record<GioiTinh, string> = {
  nam: 'hoiVien.gioiTinh.nam',
  nu: 'hoiVien.gioiTinh.nu',
  khac: 'hoiVien.gioiTinh.khac',
};

/* Thứ tự hiện trong ô chọn. Trước đây lấy từ Object.keys(GIOI_TINH_LABEL) —
   dựa vào thứ tự khoá của object là dựa vào thứ dễ đổi mà không ai để ý. */
export const GIOI_TINH_ORDER: GioiTinh[] = ['nam', 'nu', 'khac'];

export interface HoiVien {
  /** ID HỒ SƠ hội viên (member). KHÔNG phải customerId. */
  id: string;
  /**
   * ID KHÁCH HÀNG đứng sau hồ sơ này.
   *
   * Hợp đồng gắn vào KHÁCH HÀNG (`orders.customer_id`), không gắn vào hồ sơ hội viên. Gửi
   * nhầm `id` vào chỗ `customerId` là một lỗi dữ liệu im lặng: request vẫn 200 nếu hai bảng
   * tình cờ có cùng id, và hợp đồng gắn vào nhầm người.
   *
   * Optional vì dữ liệu cũ có thể chưa trả; chỗ nào cần thì phải kiểm trước khi dùng.
   */
  customerId?: string;
  maHoiVien: string;
  hoTen: string;
  soDienThoai: string;
  email?: string;
  gioiTinh?: GioiTinh;
  ngaySinh?: IsoDate;
  locationId: string;
  locationName?: string;
  trangThai: HoiVienStatus;
  ngayThamGia: IsoDate;
  ghiChu?: string;
  updatedAt?: string;
  contactMasked?: boolean;
  /** Trạng thái gói dẫn xuất từ BE; không phải trạng thái hồ sơ. */
  chuaCoGoi: boolean;
  /** Gói còn hạn (đang dùng / bảo lưu, chưa qua ngày hết hạn), hết hạn sớm trước. */
  goiConHan: GoiConHan[];
  /** Ngày hết hạn xa nhất trong các gói còn hạn. */
  ngayHetHan?: IsoDate;
  /** Sale / PT đang được giao chăm sóc gói của hội viên. */
  saleTakeCareTen?: string;
  ptTakeCareTen?: string;
  /** Lần take care gần nhất theo vai trò. */
  saleTakeCare?: LanTakeCareGanNhat;
  ptTakeCare?: LanTakeCareGanNhat;
  /** Chỉ có ở chi tiết: vai trò người đang xem được ghi take care. */
  takeCareDuocGhi: VaiTroTakeCare[];
  /** Chỉ có ở chi tiết: người đang xem là quản lý — sửa / xoá lần take care, đổi người take care. */
  takeCareQuanLy: boolean;
}

export interface GoiConHan {
  ten: string;
  hetHan: IsoDate;
}

export type VaiTroTakeCare = 'sale' | 'pt';

export interface LanTakeCareGanNhat {
  /** Thời điểm (ISO có múi giờ). */
  luc: string;
  ghiChu: string;
}

/** Một lần take care trong lịch sử. */
export interface TakeCare {
  id: string;
  vaiTro: VaiTroTakeCare;
  nhanVienId: string;
  nhanVienTen: string;
  thoiDiem: string;
  ghiChu: string;
  /** Quản lý đã sửa lần này. */
  daSua: boolean;
}

export interface GhiTakeCareInput {
  vaiTro: VaiTroTakeCare;
  /** ISO có múi giờ; bỏ trống = bây giờ. */
  thoiDiem?: string;
  ghiChu: string;
}

export interface SuaTakeCareInput {
  /** ISO có múi giờ. */
  thoiDiem: string;
  ghiChu: string;
}

/** Đổi Sale / PT take care trên mọi gói còn hạn của hội viên. */
export interface GiaoTakeCareInput {
  vaiTro: VaiTroTakeCare;
  nhanVienId: string;
  lyDo: string;
}

/** Tham số truy vấn danh sách. `page` đếm từ 1. */
export interface HoiVienListParams {
  page: number;
  pageSize: number;
  search?: string;
  trangThai?: HoiVienLocStatus;
  locationId?: string;
  goi?: TinhTrangGoiLoc;
  loaiGoi?: LoaiGoiLoc;
  /** yyyy-mm-dd — ngày tham gia, hai đầu tính cả. */
  thamGiaTu?: string;
  thamGiaDen?: string;
}

/** Bộ lọc tình trạng gói (backend: `goi`). "Sắp hết hạn" = gói đang dùng hết hạn trong 30 ngày. */
export const TINH_TRANG_GOI_LOC = ['dang-dung', 'sap-het-han', 'cho-kich-hoat', 'bao-luu', 'het-buoi', 'chua-co-goi'] as const;
export type TinhTrangGoiLoc = (typeof TINH_TRANG_GOI_LOC)[number];

/** Bộ lọc loại gói (backend: `loaiGoi`). */
export const LOAI_GOI_LOC = ['hoi-vien', 'pt'] as const;
export type LoaiGoiLoc = (typeof LOAI_GOI_LOC)[number];

/** Dữ liệu form thêm / sửa. */
export interface HoiVienInput {
  hoTen: string;
  soDienThoai: string;
  email?: string;
  gioiTinh?: GioiTinh;
  ngaySinh?: string;
  locationId: string;
  ghiChu?: string;
  /** SYS-06 / SYS-15: bắt buộc khi đổi họ tên / SĐT / email / ngày sinh đang có. */
  lyDo?: string;
}

/** Tạo thủ công có thể dùng customer hiện hữu hoặc tạo customer mới cùng lúc. */
export interface HoiVienCreateInput {
  customerId?: string;
  hoTen?: string;
  soDienThoai?: string;
  email?: string;
  gioiTinh?: GioiTinh;
  ngaySinh?: string;
  locationId: string;
  ghiChu?: string;
}

export interface HoiVienStatusCommand {
  status: HoiVienProfileStatus;
  reason?: string;
  expectedUpdatedAt?: string;
}

export interface EffectiveGrantEntry {
  permission: string;
  scope: 'TENANT' | 'BRANCH' | 'ASSIGNED' | string;
  branchId?: string | null;
  role?: string | null;
}

export interface EffectiveGrantsResponse {
  grants: EffectiveGrantEntry[];
  branchPermissions: Record<string, string[]>;
}

export interface HoiVienPermissionState {
  canRead: boolean;
  canUpdate: (locationId?: string) => boolean;
  canChangeStatus: (locationId?: string) => boolean;
  canReadContact: (locationId?: string) => boolean;
  canManagePackage: (locationId?: string) => boolean;
  canReadUsage: (locationId?: string) => boolean;
  canAdjustUsage: (locationId?: string) => boolean;
  canReadFinance: (locationId?: string) => boolean;
  canApproveChange: (locationId?: string) => boolean;
  canApplyChange: (locationId?: string) => boolean;
  canReadCustomers: (locationId?: string) => boolean;
  canWriteCustomers: (locationId?: string) => boolean;
  canCreateCustomers: (locationId?: string) => boolean;
  canManageCatalog: (locationId?: string) => boolean;
  canReadCatalog: (locationId?: string) => boolean;
  cacheScope: string;
  source: 'grants' | 'session' | 'none';
}

export type MembershipStatus =
  | 'pending'
  /**
   * Gói đã chốt xong nhưng hiệu lực bắt đầu ở ngày sau — khách chưa vào cửa được hôm nay.
   *
   * KHÔNG gộp với `active`: mọi chỗ hỏi "gói này sống chưa" phải so với `active` một mình.
   * Một job backend đưa nó sang `active` khi tới ngày.
   */
  | 'scheduled'
  | 'active'
  | 'expired'
  /** PTP-08: gói PT dùng hết buổi (có lại buổi và còn hạn thì quay về `active`). */
  | 'exhausted'
  | 'frozen'
  | 'cancelled'
  | 'unknown';

export interface MembershipPackage {
  id: string;
  membershipNo: string;
  orderItemId?: string;
  productName: string;
  /** Product type of the package (membership | pt_package | ...); extension is offered only for pt_package. */
  productType?: string;
  status: MembershipStatus;
  activatedAt?: string;
  validFrom?: string;
  validUntil?: string;
  maxParticipants?: number;
  activationPaymentRatio?: string;
  instanceNo?: number;
  notes?: string;
  createdAt: string;
  /** Required by stale-safe commands, but BE-07 currently omits it. */
  updatedAt?: string;

  /**
   * Vì sao lần thử kích hoạt gần nhất không thành — mã ổn định, hoặc vắng khi không vướng.
   *
   * Rẽ nhánh theo mã này, không theo `activationBlockDetail`: câu tiếng Việt là để người đọc.
   */
  activationBlockCode?: string;
  /** Lý do đọc được của `activationBlockCode`. */
  activationBlockDetail?: string;
  /**
   * Lần thử kích hoạt gần nhất; vắng = chưa ai thử.
   *
   * Cần để phân biệt "chưa ai thử" với "đã thử và vẫn vướng" — hai tình huống cùng để gói ở
   * `pending`, nhưng màn phải nói hai câu khác nhau.
   */
  lastActivationAttemptAt?: string;
  /** Ngày gói `scheduled` bắt đầu có hiệu lực; vắng ở mọi trạng thái khác. */
  scheduledActivationAt?: string;
}

export interface MembershipParticipant {
  id: string;
  customerId?: string;
  customerName: string;
  isBearer: boolean;
  validFrom?: string;
  validUntil?: string;
  relationshipLabel?: string;
  contactMasked: boolean;
}

export interface MembershipEntitlement {
  id: string;
  participantId?: string;
  serviceTypeName: string;
  usageKind: string;
  isUnlimited: boolean;
  initialUnits?: number;
  usedUnits?: number;
  balanceUnits?: number;
  reservedUnits?: number;
  availableUnits?: number;
  unitsPerUse?: number;
  dailyLimit?: number;
  allowedWeekdays?: string;
  allowedStartTime?: string;
  allowedEndTime?: string;
}

export interface UsageLedgerEntry {
  id: string;
  entitlementId: string;
  entryType: string;
  deltaUnits: number;
  occurredAt: string;
  reason?: string;
  createdByName?: string;
  idempotencyKey: string;
  reversesEntryId?: string;
}

export interface ActionAvailability {
  allowed: boolean;
  reason?: string;
}

export interface MembershipEligibilityCondition {
  code: string;
  met: boolean;
  detail: string;
  policyBlocked: boolean;
}

export interface MembershipEligibility {
  eligible: boolean;
  conditions: MembershipEligibilityCondition[];
  allowedActions: Record<string, ActionAvailability>;
}

export interface MembershipFreeze {
  id: string;
  membershipId: string;
  startsAt: string;
  endsAt: string;
  status: 'requested' | 'approved' | 'rejected' | 'cancelled' | 'unknown';
  reason: string;
  requestedByName?: string;
  approvedByName?: string;
  approvedAt?: string;
  createdAt: string;
  /** BE-08 response does not expose this yet. */
  updatedAt?: string;
  /** Đợt C (MEM-05/06): trạng thái suy ra — xem `TrangThaiBaoLuu`. */
  trangThaiBaoLuu?: TrangThaiBaoLuu;
  /** Số ngày của khoảng khoá; đã mở lại = số ngày THỰC khoá (số ngày được cộng). */
  soNgay?: number;
  /** Gói PT khoá THEO gói hội viên: id bảo lưu gốc. */
  theoBaoLuuId?: string;
  moLaiDuoc?: boolean;
  duyetDuoc?: boolean;
  phi?: DonPhiYeuCau;
}

export type TrangThaiBaoLuu = 'cho-duyet' | 'cho-bat-dau' | 'dang-khoa' | 'da-mo-lai' | 'tu-choi' | 'da-huy';

/** Bên khởi xướng huỷ gói (MEM-10). */
export type BenKhoiXuongHuy = 'khach' | 'clb';

/** Một yêu cầu hoàn gắn với yêu cầu huỷ gói (đọc từ API nhóm Tiền). */
export interface HoanTheoHuyGoi {
  id: string;
  soTien: number;
  /** cho-duyet | cho-bdh-duyet | da-duyet | da-chi | tu-choi | da-huy */
  trangThai: string;
  soPhieuChi?: string;
}

export type MembershipChangeType =
  | 'extension'
  | 'transfer'
  | 'upgrade'
  | 'cancellation'
  | 'free_activation';

export type MembershipChangeStatus =
  | 'requested'
  | 'approved'
  | 'rejected'
  | 'cancelled'
  | 'applied'
  | 'unknown';

export interface MembershipChangePreview {
  currentValidUntil?: string;
  proposedValidUntil?: string;
  currentParticipantName?: string;
  proposedParticipantName?: string;
  currentProductName?: string;
  proposedProductName?: string;
  /** Nâng cấp (MEM-08): giá trị còn lại của gói cũ. */
  remainingValue?: string;
  /** Nâng cấp: giá gói mới, đã gồm VAT. */
  newPackagePrice?: string;
  /** Nâng cấp: khách trả thêm = giá gói mới − giá trị còn lại. */
  priceDifference?: string;
  financeMasked: boolean;
  impactPolicyBlocked: boolean;
}

/** MEM-09 (QĐ11): lý do gia hạn — RV-T39. "mua-them" là gia hạn có phí. */
export type LyDoGiaHan = 'den-bu' | 'cham-soc' | 'mua-them' | 'khac';
export const LY_DO_GIA_HAN_ORDER: LyDoGiaHan[] = ['den-bu', 'cham-soc', 'mua-them', 'khac'];

/** ORD-06: đơn phí gắn với yêu cầu / tạm khoá. Thay đổi chỉ áp dụng khi `conPhaiThu` = 0. */
export interface DonPhiYeuCau {
  donId: string;
  soDon?: string;
  tong: number;
  conPhaiThu: number;
}

export interface MembershipChangeRequest {
  id: string;
  membershipId: string;
  requestType: MembershipChangeType;
  status: MembershipChangeStatus;
  reason: string;
  requestedByName?: string;
  requestedAt: string;
  effectiveAt?: string;
  proposedValidUntil?: string;
  newCustomerId?: string;
  oldParticipantId?: string;
  targetProductVersionId?: string;
  transferFeeAmount?: string;
  transferFeeReason?: string;
  decidedByName?: string;
  decidedAt?: string;
  decisionReason?: string;
  appliedAt?: string;
  updatedAt?: string;
  idempotencyKey: string;
  allowedActions: Record<string, ActionAvailability>;
  preview?: MembershipChangePreview;
  /** Đợt C: đơn sinh ra gói + CLB bán — truyền cho `YeuCauHoanForm` sau khi huỷ gói. */
  orderId?: string;
  locationId?: string;
  cancelInitiator?: BenKhoiXuongHuy;
  lyDoGiaHan?: LyDoGiaHan;
  soNgayGiaHan?: number;
  phi?: DonPhiYeuCau;
  /** Upgrade: its own fee order, next to the top-up order in `phi`. */
  phiNangCap?: DonPhiYeuCau;
  /** This transfer / upgrade was one of the package's free uses. */
  mienPhi?: boolean;
}

export interface StaffAssignment {
  id: string;
  membershipId: string;
  employeeId: string;
  employeeName: string;
  assignmentRole: 'care_sale' | 'trainer' | string;
  validFrom: string;
  validUntil?: string;
  current: boolean;
}

export interface EmployeeOption {
  id: string;
  employeeCode: string;
  fullName: string;
  displayName?: string;
  homeBranchId?: string;
  homeBranchName?: string;
  employmentStatus: string;
}

export interface CustomerOption {
  id: string;
  customerCode: string;
  fullName: string;
  phone?: string;
}

export interface OrderItemOption {
  id: string;
  description: string;
  quantity: number;
  productVersionId: string;
}

export interface ConfirmedOrderOption {
  id: string;
  orderNo: string;
  branchId: string;
  branchName?: string;
  customerId: string;
  customerName: string;
  items: OrderItemOption[];
}

export interface ProductVersionOption {
  id: string;
  productId: string;
  productName: string;
  versionLabel: string;
  status: string;
}

export interface UsageAdjustmentCommand {
  entitlementId: string;
  deltaUnits: number;
  reason: string;
  idempotencyKey: string;
  source?: string;
  expectedVersion?: string;
  reversesEntryId?: string;
}

export interface FreezeSubmitCommand {
  freezeFrom: string;
  freezeTo: string;
  reason: string;
  idempotencyKey: string;
}

/** MEM-08: gói đích chọn được khi nâng cấp. Tiền gồm VAT; `lyDoKhongDuoc` = gói không nâng cấp được. */
export interface NangCapLuaChon {
  lyDoKhongDuoc?: string | null;
  giaTriConLai?: number | null;
  buoiConLai?: number | null;
  goi: { versionId: string; ten: string; gia: number; tienBu: number }[];
}

/** Cài đặt chuyển nhượng và gia hạn gói đã hết hạn (chỉ Quản trị sửa được). */
export interface CaiDatGoi {
  chuyenNhuong: { bat: boolean; coPhi: boolean; nguoiNhanCungClb: boolean; lichDaDat: 'BLOCK_TRANSFER' | 'LEAVE_WITH_OUTGOING' };
  giaHan: { choGiaHanHetHan: boolean; hetHanTrongNgay: number };
  duocSua: boolean;
  /** Free uses of each service per membership / PT package (company setting; a product may override). */
  freeServiceUses?: FreeServiceUses;
  /** Fixed fee (VND) paid to the coach per FOC session taught (V87). Omitted when sent = keep. */
  focTeachingFee?: number;
}

export interface FreeServiceUses {
  transfer: number;
  upgrade: number;
  freeze: number;
}

/** Xem trước hạn mới và phí (gồm VAT) của yêu cầu gia hạn / chuyển nhượng. */
export interface BaoPhiThayDoi {
  lyDoKhongDuoc?: string | null;
  hanCu?: string | null;
  hanMoi?: string | null;
  phi?: number | null;
  thieuSanPhamPhi: boolean;
  /** One of the package's free uses: no fee will be raised. */
  free?: boolean;
}

export interface ThamSoBaoPhi {
  membershipId: string;
  type: 'extension' | 'transfer' | 'upgrade' | 'freeze';
  /** Extension: days added. Freeze: days frozen (the fee is per started month). */
  days?: number;
  reason?: string;
  amount?: string;
}

export interface ChangeRequestSubmitCommand {
  /** Gia hạn: số ngày thêm; máy chủ tính ngày hết hạn mới. */
  extensionDays?: number;
  requestType: MembershipChangeType;
  membershipId: string;
  reason: string;
  expectedVersion: string;
  idempotencyKey: string;
  effectiveAt?: string;
  proposedValidUntil?: string;
  newCustomerId?: string;
  /** Người nhận chuyển nhượng CHƯA có hồ sơ — gửi thay cho `newCustomerId`; backend tạo hồ sơ. */
  newRecipient?: { fullName: string; phone?: string; dateOfBirth?: string; gender?: string };
  oldParticipantId?: string;
  targetProductVersionId?: string;
  transferFeeAmount?: string;
  transferFeeReason?: string;
  /** Huỷ gói: bắt buộc. */
  cancelInitiator?: BenKhoiXuongHuy;
  /** Gia hạn: bắt buộc (REASON_REQUIRED). */
  extensionReason?: LyDoGiaHan;
}

export interface ChangeDecisionCommand {
  reason?: string;
  expectedVersion?: string;
}

export interface StaffAssignmentCommand {
  employeeId: string;
  assignmentRole: 'care_sale' | 'trainer';
  validFrom: string;
  validUntil?: string;
  reason: string;
}

export interface MembershipGrantCommand {
  orderItemId: string;
  idempotencyKey: string;
  participants?: Array<{
    customerId?: string;
    isBearer?: boolean;
    relationshipLabel?: string;
  }>;
}

export interface GrantResult {
  memberships: MembershipPackage[];
  instanceCount: number;
  idempotentReplay: boolean;
}

export interface RenewalResult {
  sourceMembershipId: string;
  sourceMembershipNo: string;
  leadId: string;
  orderId: string;
  orderStatus: string;
  projectedStartAt?: string;
  startRule: string;
  reusedExistingDraft: boolean;
  nextStep: string;
}


/* Bulk extension (bug log #40): add days to every running package of the chosen clubs. */
export type BulkExtensionKind = 'membership' | 'pt_package' | 'all';

export interface BulkExtensionInput {
  packageKind: BulkExtensionKind;
  /** Empty = every club. */
  branchIds: string[];
  days: number;
  reason: string;
}

export interface BulkExtensionPreview {
  membershipCount: number;
  ptPackageCount: number;
  total: number;
}

export interface BulkExtension {
  id: string;
  packageKind: BulkExtensionKind;
  branchIds: string[];
  branchNames: string[];
  days: number;
  reason: string;
  status: 'applied' | 'reverted';
  affectedCount: number;
  appliedBy?: string;
  appliedAt: string;
  revertedBy?: string;
  revertedAt?: string;
  revertReason?: string;
  revertedCount?: number;
}
