import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  BulkExtension,
  BulkExtensionInput,
  BulkExtensionPreview,
  ChangeDecisionCommand,
  ChangeRequestSubmitCommand,
  ConfirmedOrderOption,
  CustomerOption,
  EffectiveGrantsResponse,
  EmployeeOption,
  FreezeSubmitCommand,
  GhiTakeCareInput,
  GiaoTakeCareInput,
  SuaTakeCareInput,
  GrantResult,
  HoiVien,
  HoiVienCreateInput,
  HoiVienInput,
  HoiVienListParams,
  HoiVienProfileStatus,
  HoiVienStatusCommand,
  MembershipChangeRequest,
  DonPhiYeuCau,
  LyDoGiaHan,
  MembershipChangeStatus,
  MembershipChangeType,
  MembershipEligibility,
  MembershipEntitlement,
  MembershipFreeze,
  MembershipGrantCommand,
  MembershipPackage,
  MembershipParticipant,
  MembershipStatus,
  ProductVersionOption,
  NangCapLuaChon,
  BaoPhiThayDoi,
  CaiDatGoi,
  ThamSoBaoPhi,
  RenewalResult,
  StaffAssignment,
  StaffAssignmentCommand,
  TakeCare,
  LanTakeCareGanNhat,
  VaiTroTakeCare,
  UsageAdjustmentCommand,
  UsageLedgerEntry,
  TrangThaiBaoLuu,
  HoanTheoHuyGoi,
} from './types';

const PROFILE_BASE = '/v1/memberships';
const PACKAGE_BASE = '/v1/membership-plans';
const CHANGE_BASE = '/v1/membership-change-requests';

interface ApiEnvelope<T> {
  success: boolean;
  data: T;
  message?: string | null;
}

interface SpringPageWire<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  last: boolean;
}

interface HoiVienWire {
  id: string | number;
  /** ID khách hàng đứng sau hồ sơ; backend bổ sung để màn hợp đồng không phải tra thêm. */
  customerId?: string | number | null;
  maHoiVien: string;
  hoTen: string;
  soDienThoai: string;
  email?: string | null;
  gioiTinh?: string | null;
  ngaySinh?: string | null;
  locationId: string | number;
  locationName?: string | null;
  trangThai?: string | null;
  ngayThamGia: string;
  ghiChu?: string | null;
  updatedAt?: string | null;
  contactMasked?: boolean | null;
  chuaCoGoi?: boolean | null;
  goiConHan?: { ten: string; hetHan: string }[] | null;
  ngayHetHan?: string | null;
  saleTakeCareTen?: string | null;
  ptTakeCareTen?: string | null;
  saleTakeCareLuc?: string | null;
  saleTakeCareGhiChu?: string | null;
  ptTakeCareLuc?: string | null;
  ptTakeCareGhiChu?: string | null;
  takeCareDuocGhi?: string[] | null;
  takeCareQuanLy?: boolean | null;
}

interface TakeCareWire {
  id: string;
  vaiTro: string;
  nhanVienId: string;
  nhanVienTen: string;
  thoiDiem: string;
  ghiChu: string;
  suaLuc?: string | null;
}

function lanTakeCare(luc?: string | null, ghiChu?: string | null): LanTakeCareGanNhat | undefined {
  return luc ? { luc, ghiChu: ghiChu ?? '' } : undefined;
}

function laVaiTroTakeCare(v: string): v is VaiTroTakeCare {
  return v === 'sale' || v === 'pt';
}

function mapTakeCare(wire: TakeCareWire): TakeCare {
  return {
    id: String(wire.id),
    vaiTro: wire.vaiTro === 'pt' ? 'pt' : 'sale',
    nhanVienId: String(wire.nhanVienId),
    nhanVienTen: wire.nhanVienTen,
    thoiDiem: wire.thoiDiem,
    ghiChu: wire.ghiChu,
    daSua: wire.suaLuc != null,
  };
}

interface HoiVienPageWire {
  items: HoiVienWire[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
}

interface MembershipWire {
  id: string | number;
  membershipNo: string;
  orderItemId?: string | number | null;
  productName: string;
  productType?: string | null;
  status?: string | null;
  activatedAt?: string | null;
  validFrom?: string | null;
  validUntil?: string | null;
  maxParticipants?: number | null;
  activationPaymentRatio?: string | number | null;
  instanceNo?: number | null;
  notes?: string | null;
  createdAt: string;
  updatedAt?: string | null;
  activationBlockCode?: string | null;
  activationBlockDetail?: string | null;
  lastActivationAttemptAt?: string | null;
  scheduledActivationAt?: string | null;
}

interface ParticipantWire {
  id: string | number;
  customerId?: string | number | null;
  customerName?: string | null;
  isBearer?: boolean | null;
  validFrom?: string | null;
  validUntil?: string | null;
  relationshipLabel?: string | null;
  contactMasked?: boolean | null;
}

interface EntitlementWire {
  id: string | number;
  participantId?: string | number | null;
  serviceTypeName?: string | null;
  usageKind?: string | null;
  isUnlimited?: boolean | null;
  initialUnits?: number | null;
  usedUnits?: number | null;
  balanceUnits?: number | null;
  reservedUnits?: number | null;
  availableUnits?: number | null;
  unitsPerUse?: number | null;
  dailyLimit?: number | null;
  allowedWeekdays?: string | null;
  allowedStartTime?: string | null;
  allowedEndTime?: string | null;
}

interface UsageWire {
  id: string | number;
  entitlementId: string | number;
  entryType: string;
  deltaUnits: number;
  occurredAt: string;
  reason?: string | null;
  createdByName?: string | null;
  idempotencyKey: string;
  reversesEntryId?: string | number | null;
}

interface EligibilityWire {
  eligible: boolean;
  conditions?: Array<{
    code: string;
    met: boolean;
    detail?: string | null;
    policyBlocked?: boolean | null;
  }>;
  allowedActions?: Record<string, { allowed: boolean; reason?: string | null }> | null;
}

export interface FreezeWire {
  id: string | number;
  membershipId: string | number;
  startsAt: string;
  endsAt: string;
  status?: string | null;
  reason: string;
  requestedByName?: string | null;
  approvedByName?: string | null;
  approvedAt?: string | null;
  createdAt: string;
  updatedAt?: string | null;
  trangThaiBaoLuu?: string | null;
  soNgay?: number | null;
  theoBaoLuuId?: string | number | null;
  moLaiDuoc?: boolean | null;
  duyetDuoc?: boolean | null;
  feeOrderId?: string | number | null;
  feeOrderNo?: string | null;
  feeTotal?: string | number | null;
  feeOutstanding?: string | number | null;
}

/** ORD-06: bốn trường phí chung của yêu cầu đổi gói và tạm khoá. */
interface PhiWire {
  feeOrderId?: string | number | null;
  feeOrderNo?: string | null;
  feeTotal?: string | number | null;
  feeOutstanding?: string | number | null;
}

function mapPhi(wire: PhiWire): DonPhiYeuCau | undefined {
  if (wire.feeOrderId == null) return undefined;
  return {
    donId: String(wire.feeOrderId),
    soDon: wire.feeOrderNo ?? undefined,
    tong: Number(wire.feeTotal ?? 0),
    conPhaiThu: Number(wire.feeOutstanding ?? 0),
  };
}

const LY_DO_GIA_HAN = new Set<string>(['den-bu', 'cham-soc', 'mua-them', 'khac']);

export interface ChangeRequestWire {
  id: string | number;
  membershipId: string | number;
  requestType: string;
  status: string;
  reason: string;
  requestedByName?: string | null;
  requestedAt: string;
  effectiveAt?: string | null;
  proposedValidUntil?: string | null;
  newCustomerId?: string | number | null;
  oldParticipantId?: string | number | null;
  targetProductVersionId?: string | number | null;
  transferFeeAmount?: string | number | null;
  transferFeeReason?: string | null;
  decidedByName?: string | null;
  decidedAt?: string | null;
  decisionReason?: string | null;
  appliedAt?: string | null;
  updatedAt?: string | null;
  idempotencyKey: string;
  orderId?: string | number | null;
  locationId?: string | number | null;
  cancelInitiator?: string | null;
  extensionReason?: string | null;
  extensionDays?: number | null;
  feeOrderId?: string | number | null;
  feeOrderNo?: string | null;
  feeTotal?: string | number | null;
  feeOutstanding?: string | number | null;
  upgradeFeeOrderId?: string | number | null;
  upgradeFeeOrderNo?: string | null;
  upgradeFeeTotal?: string | number | null;
  upgradeFeeOutstanding?: string | number | null;
  freeServiceUse?: boolean | null;
  allowedActions?: Record<string, { allowed: boolean; reason?: string | null }> | null;
  preview?: {
    currentValidUntil?: string | null;
    proposedValidUntil?: string | null;
    currentParticipantName?: string | null;
    proposedParticipantName?: string | null;
    currentProductName?: string | null;
    proposedProductName?: string | null;
    remainingValue?: string | number | null;
    newPackagePrice?: string | number | null;
    priceDifference?: string | number | null;
    financeMasked?: boolean | null;
    impactPolicyBlocked?: boolean | null;
  } | null;
}

interface AssignmentWire {
  id: string | number;
  membershipId: string | number;
  employeeId: string | number;
  employeeName: string;
  assignmentRole: string;
  validFrom: string;
  validUntil?: string | null;
  current?: boolean | null;
}

interface EmployeeWire {
  id: string | number;
  employeeCode: string;
  fullName: string;
  displayName?: string | null;
  homeBranchId?: string | number | null;
  homeBranchName?: string | null;
  employmentStatus: string;
}

interface CustomerWire {
  id: string | number;
  customerCode: string;
  fullName: string;
  phone?: string | null;
  email?: string | null;
  dateOfBirth?: string | null;
  gender?: string | null;
  address?: string | null;
  notes?: string | null;
  sourceName?: string | null;
  sourceDetailName?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  duplicateWarnings?: Array<{
    customerId: string | number;
    customerCode: string;
    fullName: string;
    phone?: string | null;
    matchField: string;
  }> | null;
}

interface OrderWire {
  id: string | number;
  orderNo: string;
  branchId: string | number;
  branchName?: string | null;
  customerId: string | number;
  customerName: string;
  status: string;
  items?: Array<{
    id: string | number;
    descriptionSnapshot?: string | null;
    quantity?: number | null;
    productVersionId: string | number;
  }> | null;
}

interface ProductVersionWire {
  id: string | number;
  productId: string | number;
  productName: string;
  versionLabel: string;
  status: string;
  price?: string | number | null;
  taxRate?: string | number | null;
  durationDays?: number | null;
  maxParticipants?: number | null;
  bearerPolicy?: string | null;
  effectiveFrom?: string | null;
  createdAt?: string | null;
}

function unwrap<T>(wire: ApiEnvelope<T>): T {
  if (!wire.success) throw new Error(wire.message || 'API response was not successful');
  return wire.data;
}

function mapSpringPage<TWire, T>(wire: SpringPageWire<TWire>, map: (item: TWire) => T): Paged<T> {
  return {
    items: wire.content.map(map),
    page: wire.page + 1,
    pageSize: wire.size,
    total: wire.totalElements,
    totalPages: wire.totalPages,
  };
}

function mapStatus(status: string | null | undefined): HoiVien['trangThai'] {
  if (status === 'dang-hoat-dong' || status === 'bi-khoa' || status === 'luu-tru'
    || status === 'tam-khoa' || status === 'het-han') return status;
  return 'khong-xac-dinh';
}

function mapHoiVien(wire: HoiVienWire): HoiVien {
  return {
    id: String(wire.id),
    customerId: wire.customerId == null ? undefined : String(wire.customerId),
    maHoiVien: wire.maHoiVien,
    hoTen: wire.hoTen,
    soDienThoai: wire.soDienThoai,
    email: wire.email ?? undefined,
    gioiTinh:
      wire.gioiTinh === 'nam' || wire.gioiTinh === 'nu' || wire.gioiTinh === 'khac'
        ? wire.gioiTinh
        : undefined,
    ngaySinh: wire.ngaySinh ?? undefined,
    locationId: String(wire.locationId),
    locationName: wire.locationName ?? undefined,
    trangThai: mapStatus(wire.trangThai),
    ngayThamGia: wire.ngayThamGia,
    ghiChu: wire.ghiChu ?? undefined,
    updatedAt: wire.updatedAt ?? undefined,
    contactMasked: wire.contactMasked ?? false,
    chuaCoGoi: wire.chuaCoGoi ?? false,
    goiConHan: wire.goiConHan ?? [],
    ngayHetHan: wire.ngayHetHan ?? undefined,
    saleTakeCareTen: wire.saleTakeCareTen ?? undefined,
    ptTakeCareTen: wire.ptTakeCareTen ?? undefined,
    saleTakeCare: lanTakeCare(wire.saleTakeCareLuc, wire.saleTakeCareGhiChu),
    ptTakeCare: lanTakeCare(wire.ptTakeCareLuc, wire.ptTakeCareGhiChu),
    takeCareDuocGhi: (wire.takeCareDuocGhi ?? []).filter(laVaiTroTakeCare),
    takeCareQuanLy: wire.takeCareQuanLy === true,
  };
}

function mapProfilePage(wire: HoiVienPageWire): Paged<HoiVien> {
  return {
    items: wire.items.map(mapHoiVien),
    page: wire.page,
    pageSize: wire.pageSize,
    total: wire.total,
    totalPages: wire.totalPages,
  };
}

function mapPackageStatus(status: string | null | undefined): MembershipStatus {
  if (
    status === 'pending' ||
    status === 'scheduled' ||
    status === 'active' ||
    status === 'expired' ||
    status === 'exhausted' ||
    status === 'frozen' ||
    status === 'cancelled'
  ) return status;
  return 'unknown';
}

export function mapMembershipPackage(wire: MembershipWire): MembershipPackage {
  return {
    id: String(wire.id),
    membershipNo: wire.membershipNo,
    orderItemId: wire.orderItemId == null ? undefined : String(wire.orderItemId),
    productName: wire.productName,
    productType: wire.productType ?? undefined,
    status: mapPackageStatus(wire.status),
    activatedAt: wire.activatedAt ?? undefined,
    validFrom: wire.validFrom ?? undefined,
    validUntil: wire.validUntil ?? undefined,
    maxParticipants: wire.maxParticipants ?? undefined,
    activationPaymentRatio:
      wire.activationPaymentRatio == null ? undefined : String(wire.activationPaymentRatio),
    instanceNo: wire.instanceNo ?? undefined,
    notes: wire.notes ?? undefined,
    createdAt: wire.createdAt,
    updatedAt: wire.updatedAt ?? undefined,
    activationBlockCode: wire.activationBlockCode ?? undefined,
    activationBlockDetail: wire.activationBlockDetail ?? undefined,
    lastActivationAttemptAt: wire.lastActivationAttemptAt ?? undefined,
    scheduledActivationAt: wire.scheduledActivationAt ?? undefined,
  };
}

function mapParticipant(wire: ParticipantWire): MembershipParticipant {
  return {
    id: String(wire.id),
    customerId: wire.customerId == null ? undefined : String(wire.customerId),
    customerName: wire.customerName ?? '—',
    isBearer: wire.isBearer ?? false,
    validFrom: wire.validFrom ?? undefined,
    validUntil: wire.validUntil ?? undefined,
    relationshipLabel: wire.relationshipLabel ?? undefined,
    contactMasked: wire.contactMasked ?? false,
  };
}

function mapEntitlement(wire: EntitlementWire): MembershipEntitlement {
  return {
    id: String(wire.id),
    participantId: wire.participantId == null ? undefined : String(wire.participantId),
    serviceTypeName: wire.serviceTypeName ?? '—',
    usageKind: wire.usageKind ?? '—',
    isUnlimited: wire.isUnlimited ?? false,
    initialUnits: wire.initialUnits ?? undefined,
    usedUnits: wire.usedUnits ?? undefined,
    balanceUnits: wire.balanceUnits ?? undefined,
    reservedUnits: wire.reservedUnits ?? undefined,
    availableUnits: wire.availableUnits ?? undefined,
    unitsPerUse: wire.unitsPerUse ?? undefined,
    dailyLimit: wire.dailyLimit ?? undefined,
    allowedWeekdays: wire.allowedWeekdays ?? undefined,
    allowedStartTime: wire.allowedStartTime ?? undefined,
    allowedEndTime: wire.allowedEndTime ?? undefined,
  };
}

function mapUsage(wire: UsageWire): UsageLedgerEntry {
  return {
    id: String(wire.id),
    entitlementId: String(wire.entitlementId),
    entryType: wire.entryType,
    deltaUnits: wire.deltaUnits,
    occurredAt: wire.occurredAt,
    reason: wire.reason ?? undefined,
    createdByName: wire.createdByName ?? undefined,
    idempotencyKey: wire.idempotencyKey,
    reversesEntryId: wire.reversesEntryId == null ? undefined : String(wire.reversesEntryId),
  };
}

function mapEligibility(wire: EligibilityWire): MembershipEligibility {
  return {
    eligible: wire.eligible,
    conditions: (wire.conditions ?? []).map((condition) => ({
      code: condition.code,
      met: condition.met,
      detail: condition.detail ?? '',
      policyBlocked: condition.policyBlocked ?? false,
    })),
    allowedActions: Object.fromEntries(
      Object.entries(wire.allowedActions ?? {}).map(([key, value]) => [
        key,
        { allowed: value.allowed, reason: value.reason ?? undefined },
      ]),
    ),
  };
}

export function mapFreeze(wire: FreezeWire): MembershipFreeze {
  const status =
    wire.status === 'requested' || wire.status === 'approved' || wire.status === 'rejected' || wire.status === 'cancelled'
      ? wire.status
      : 'unknown';
  return {
    id: String(wire.id),
    membershipId: String(wire.membershipId),
    startsAt: wire.startsAt,
    endsAt: wire.endsAt,
    status,
    reason: wire.reason,
    requestedByName: wire.requestedByName ?? undefined,
    approvedByName: wire.approvedByName ?? undefined,
    approvedAt: wire.approvedAt ?? undefined,
    createdAt: wire.createdAt,
    updatedAt: wire.updatedAt ?? undefined,
    trangThaiBaoLuu: mapTrangThaiBaoLuu(wire.trangThaiBaoLuu),
    soNgay: wire.soNgay ?? undefined,
    theoBaoLuuId: wire.theoBaoLuuId == null ? undefined : String(wire.theoBaoLuuId),
    moLaiDuoc: wire.moLaiDuoc === true,
    duyetDuoc: wire.duyetDuoc === true,
    phi: mapPhi(wire),
  };
}

const TRANG_THAI_BAO_LUU: readonly TrangThaiBaoLuu[] = ['cho-duyet', 'cho-bat-dau', 'dang-khoa', 'da-mo-lai', 'tu-choi', 'da-huy'];

function mapTrangThaiBaoLuu(value?: string | null): TrangThaiBaoLuu | undefined {
  return TRANG_THAI_BAO_LUU.find((x) => x === value);
}

function mapChangeType(value: string): MembershipChangeType {
  if (value === 'extension' || value === 'transfer' || value === 'upgrade' || value === 'cancellation' || value === 'free_activation') return value;
  return 'cancellation';
}

function mapChangeStatus(value: string): MembershipChangeStatus {
  if (value === 'requested' || value === 'approved' || value === 'rejected' || value === 'cancelled' || value === 'applied') return value;
  return 'unknown';
}

export function mapChange(wire: ChangeRequestWire): MembershipChangeRequest {
  return {
    id: String(wire.id),
    membershipId: String(wire.membershipId),
    requestType: mapChangeType(wire.requestType),
    status: mapChangeStatus(wire.status),
    reason: wire.reason,
    requestedByName: wire.requestedByName ?? undefined,
    requestedAt: wire.requestedAt,
    effectiveAt: wire.effectiveAt ?? undefined,
    proposedValidUntil: wire.proposedValidUntil ?? undefined,
    newCustomerId: wire.newCustomerId == null ? undefined : String(wire.newCustomerId),
    oldParticipantId: wire.oldParticipantId == null ? undefined : String(wire.oldParticipantId),
    targetProductVersionId: wire.targetProductVersionId == null ? undefined : String(wire.targetProductVersionId),
    transferFeeAmount: wire.transferFeeAmount == null ? undefined : String(wire.transferFeeAmount),
    transferFeeReason: wire.transferFeeReason ?? undefined,
    decidedByName: wire.decidedByName ?? undefined,
    decidedAt: wire.decidedAt ?? undefined,
    decisionReason: wire.decisionReason ?? undefined,
    appliedAt: wire.appliedAt ?? undefined,
    updatedAt: wire.updatedAt ?? undefined,
    idempotencyKey: wire.idempotencyKey,
    orderId: wire.orderId == null ? undefined : String(wire.orderId),
    locationId: wire.locationId == null ? undefined : String(wire.locationId),
    cancelInitiator: wire.cancelInitiator === 'khach' || wire.cancelInitiator === 'clb' ? wire.cancelInitiator : undefined,
    lyDoGiaHan: wire.extensionReason && LY_DO_GIA_HAN.has(wire.extensionReason) ? (wire.extensionReason as LyDoGiaHan) : undefined,
    soNgayGiaHan: wire.extensionDays ?? undefined,
    phi: mapPhi(wire),
    phiNangCap: mapPhi({
      feeOrderId: wire.upgradeFeeOrderId,
      feeOrderNo: wire.upgradeFeeOrderNo,
      feeTotal: wire.upgradeFeeTotal,
      feeOutstanding: wire.upgradeFeeOutstanding,
    }),
    mienPhi: wire.freeServiceUse === true,
    allowedActions: Object.fromEntries(
      Object.entries(wire.allowedActions ?? {}).map(([key, value]) => [key, { allowed: value.allowed, reason: value.reason ?? undefined }]),
    ),
    preview: wire.preview
      ? {
          currentValidUntil: wire.preview.currentValidUntil ?? undefined,
          proposedValidUntil: wire.preview.proposedValidUntil ?? undefined,
          currentParticipantName: wire.preview.currentParticipantName ?? undefined,
          proposedParticipantName: wire.preview.proposedParticipantName ?? undefined,
          currentProductName: wire.preview.currentProductName ?? undefined,
          proposedProductName: wire.preview.proposedProductName ?? undefined,
          remainingValue: wire.preview.remainingValue == null ? undefined : String(wire.preview.remainingValue),
          newPackagePrice: wire.preview.newPackagePrice == null ? undefined : String(wire.preview.newPackagePrice),
          priceDifference: wire.preview.priceDifference == null ? undefined : String(wire.preview.priceDifference),
          financeMasked: wire.preview.financeMasked ?? false,
          impactPolicyBlocked: wire.preview.impactPolicyBlocked ?? false,
        }
      : undefined,
  };
}

function mapAssignment(wire: AssignmentWire): StaffAssignment {
  return {
    id: String(wire.id),
    membershipId: String(wire.membershipId),
    employeeId: String(wire.employeeId),
    employeeName: wire.employeeName,
    assignmentRole: wire.assignmentRole,
    validFrom: wire.validFrom,
    validUntil: wire.validUntil ?? undefined,
    current: wire.current ?? false,
  };
}

function commandHeaders(idempotencyKey?: string): Record<string, string> | undefined {
  return idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined;
}

export const hoiVienApi = {
  async list(params: HoiVienListParams): Promise<Paged<HoiVien>> {
    return mapProfilePage(await api.get<HoiVienPageWire>(PROFILE_BASE, {
      query: {
        page: params.page,
        pageSize: params.pageSize,
        search: params.search,
        status: params.trangThai,
        locationId: params.locationId,
        goi: params.goi,
        loaiGoi: params.loaiGoi,
        thamGiaTu: params.thamGiaTu,
        thamGiaDen: params.thamGiaDen,
      },
    }));
  },
  async detail(id: string): Promise<HoiVien> {
    return mapHoiVien(await api.get<HoiVienWire>(`${PROFILE_BASE}/${id}`));
  },
  /** Lịch sử take care, mới nhất trước. `id` là id hồ sơ hội viên. */
  async takeCare(id: string, page: number, pageSize: number): Promise<Paged<TakeCare>> {
    const wire = await api.get<Paged<TakeCareWire>>(`/v1/hoi-vien/${id}/take-care`, { query: { page, pageSize } });
    return { ...wire, items: wire.items.map(mapTakeCare) };
  },
  async ghiTakeCare(id: string, input: GhiTakeCareInput): Promise<TakeCare> {
    return mapTakeCare(await api.post<TakeCareWire>(`/v1/hoi-vien/${id}/take-care`, input));
  },
  async suaTakeCare(id: string, takeCareId: string, input: SuaTakeCareInput): Promise<TakeCare> {
    return mapTakeCare(await api.put<TakeCareWire>(`/v1/hoi-vien/${id}/take-care/${takeCareId}`, input));
  },
  async xoaTakeCare(id: string, takeCareId: string): Promise<void> {
    await api.delete<void>(`/v1/hoi-vien/${id}/take-care/${takeCareId}`);
  },
  /** Đổi Sale / PT take care trên mọi gói còn hạn; trả số gói đã bàn giao. */
  async giaoTakeCare(id: string, input: GiaoTakeCareInput): Promise<{ soGoi: number }> {
    return api.post<{ soGoi: number }>(`/v1/hoi-vien/${id}/take-care/giao`, input);
  },
  async create(input: HoiVienCreateInput): Promise<HoiVien> {
    return mapHoiVien(await api.post<HoiVienWire>(PROFILE_BASE, input));
  },
  async update(id: string, input: HoiVienInput): Promise<HoiVien> {
    return mapHoiVien(await api.put<HoiVienWire>(`${PROFILE_BASE}/${id}`, input));
  },
  async doiTrangThai(id: string, command: HoiVienStatusCommand): Promise<HoiVien> {
    return mapHoiVien(await api.patch<HoiVienWire>(`${PROFILE_BASE}/${id}/status`, command));
  },
  grants(): Promise<EffectiveGrantsResponse> {
    return api.get<EffectiveGrantsResponse>('/v1/auth/me/grants');
  },
  async packagesForMember(memberId: string, page: number, pageSize: number): Promise<Paged<MembershipPackage>> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<MembershipWire>>>(`${PROFILE_BASE}/${memberId}/plans`, { query: { page: page - 1, size: pageSize } }));
    return mapSpringPage(wire, mapMembershipPackage);
  },
  async packageDetail(id: string): Promise<MembershipPackage> {
    return mapMembershipPackage(unwrap(await api.get<ApiEnvelope<MembershipWire>>(`${PACKAGE_BASE}/${id}`)));
  },
  async participants(id: string): Promise<MembershipParticipant[]> {
    return unwrap(await api.get<ApiEnvelope<ParticipantWire[]>>(`${PACKAGE_BASE}/${id}/participants`)).map(mapParticipant);
  },
  async entitlements(id: string): Promise<MembershipEntitlement[]> {
    return unwrap(await api.get<ApiEnvelope<EntitlementWire[]>>(`${PACKAGE_BASE}/${id}/entitlements`)).map(mapEntitlement);
  },
  async branchAccess(id: string): Promise<string[]> {
    return unwrap(await api.get<ApiEnvelope<Array<string | number>>>(`${PACKAGE_BASE}/${id}/branch-access`)).map(String);
  },
  async usage(id: string, page: number, pageSize: number): Promise<Paged<UsageLedgerEntry>> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<UsageWire>>>(`${PACKAGE_BASE}/${id}/usage`, { query: { page: page - 1, size: pageSize } }));
    return mapSpringPage(wire, mapUsage);
  },
  async eligibility(id: string): Promise<MembershipEligibility> {
    return mapEligibility(unwrap(await api.get<ApiEnvelope<EligibilityWire>>(`${PACKAGE_BASE}/${id}/eligibility`)));
  },
  async activate(id: string, command: { expectedVersion?: string; idempotencyKey: string }): Promise<MembershipPackage> {
    const wire = unwrap(await api.post<ApiEnvelope<MembershipWire>>(`${PACKAGE_BASE}/${id}/activate`, command, { headers: commandHeaders(command.idempotencyKey) }));
    return mapMembershipPackage(wire);
  },
  /**
   * Thử kích hoạt lại một gói đã mắc.
   *
   * KHÔNG bỏ qua điều kiện nào — chạy lại đúng bộ kiểm mà `activate` dùng. Trả 200 kể cả khi
   * vẫn vướng: "vẫn chưa được" là câu trả lời hợp lệ cho "thử lại xem sao", và gói trả về đã
   * mang `activationBlockCode` / `lastActivationAttemptAt` của chính lượt thử vừa rồi. Chỗ gọi
   * phải đọc kết quả để biết thành hay không, chứ không suy từ việc lệnh không ném lỗi.
   *
   * Không gửi `Idempotency-Key`: thử lại là việc CỐ Ý lặp, và lượt sau phải thật sự chạy lại.
   *
   * Quyền `MEMBERSHIP_ACTIVATION_RETRY` — chưa cấp cho vai trò nào, nên mặc định trả 403.
   */
  async retryActivation(id: string): Promise<MembershipPackage> {
    const wire = unwrap(
      await api.post<ApiEnvelope<MembershipWire>>(`${PACKAGE_BASE}/${id}/retry-activation`, undefined),
    );
    return mapMembershipPackage(wire);
  },
  async adjustUsage(id: string, command: UsageAdjustmentCommand): Promise<UsageLedgerEntry> {
    return mapUsage(unwrap(await api.post<ApiEnvelope<UsageWire>>(`${PACKAGE_BASE}/${id}/usage-adjustments`, command, { headers: commandHeaders(command.idempotencyKey) })));
  },
  async freezes(id: string): Promise<MembershipFreeze[]> {
    return unwrap(await api.get<ApiEnvelope<FreezeWire[]>>(`${PACKAGE_BASE}/${id}/freezes`)).map(mapFreeze);
  },
  async submitFreeze(id: string, command: FreezeSubmitCommand): Promise<MembershipFreeze> {
    return mapFreeze(unwrap(await api.post<ApiEnvelope<FreezeWire>>(`${PACKAGE_BASE}/${id}/freezes`, command, { headers: commandHeaders(command.idempotencyKey) })));
  },
  async cancelFreeze(freezeId: string, reason?: string): Promise<MembershipFreeze> {
    return mapFreeze(unwrap(await api.post<ApiEnvelope<FreezeWire>>(`/v1/membership-freezes/${freezeId}/cancel`, { reason })));
  },
  /** Đợt C: duyệt / từ chối bảo lưu (PACKAGE_CHANGE_APPROVE) và mở lại sớm (PACKAGE_RESUME — MEM-06). */
  async decideFreeze(freezeId: string, action: 'approve' | 'reject' | 'resume', reason?: string): Promise<MembershipFreeze> {
    return mapFreeze(unwrap(await api.post<ApiEnvelope<FreezeWire>>(`/v1/membership-freezes/${freezeId}/${action}`, { reason })));
  },
  /**
   * Yêu cầu hoàn gắn một yêu cầu huỷ gói (API của nhóm Tiền — PAY-09). Chỉ đọc vài trường để hiện
   * trạng thái trên màn huỷ gói; chấp nhận cả mảng lẫn trang.
   */
  async refundsOfChange(changeRequestId: string): Promise<HoanTheoHuyGoi[]> {
    const raw = (await api.get<unknown>('/v1/refund-requests', { query: { changeRequestId } })) as unknown;
    const body = raw && typeof raw === 'object' && 'data' in raw ? (raw as { data: unknown }).data : raw;
    const list = Array.isArray(body)
      ? body
      : body && typeof body === 'object' && Array.isArray((body as { content?: unknown }).content)
        ? (body as { content: unknown[] }).content
        : [];
    return list.map((x) => {
      const r = x as { id?: string | number; soTien?: string | number; trangThai?: string; phieuChi?: { so?: string } | null };
      return { id: String(r.id ?? ''), soTien: Number(r.soTien ?? 0), trangThai: r.trangThai ?? '', soPhieuChi: r.phieuChi?.so ?? undefined };
    });
  },
  async changeRequests(params: { page: number; pageSize: number; status?: string; membershipId?: string }): Promise<Paged<MembershipChangeRequest>> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<ChangeRequestWire>>>(CHANGE_BASE, {
      query: { page: params.page - 1, size: params.pageSize, status: params.status, membershipId: params.membershipId },
    }));
    return mapSpringPage(wire, mapChange);
  },
  async changeRequest(id: string): Promise<MembershipChangeRequest> {
    return mapChange(unwrap(await api.get<ApiEnvelope<ChangeRequestWire>>(`${CHANGE_BASE}/${id}`)));
  },
  async upgradeOptions(membershipId: string): Promise<NangCapLuaChon> {
    return unwrap(await api.get<ApiEnvelope<NangCapLuaChon>>(`${CHANGE_BASE}/upgrade-options`, { query: { membershipId } }));
  },
  async feeQuote(params: ThamSoBaoPhi): Promise<BaoPhiThayDoi> {
    return unwrap(await api.get<ApiEnvelope<BaoPhiThayDoi>>('/v1/membership-settings/fee-quote', { query: { ...params } }));
  },
  async packageSettings(): Promise<CaiDatGoi> {
    return unwrap(await api.get<ApiEnvelope<CaiDatGoi>>('/v1/membership-settings'));
  },
  async savePackageSettings(input: CaiDatGoi): Promise<CaiDatGoi> {
    return unwrap(await api.put<ApiEnvelope<CaiDatGoi>>('/v1/membership-settings', input));
  },
  async submitChange(command: ChangeRequestSubmitCommand): Promise<MembershipChangeRequest> {
    return mapChange(unwrap(await api.post<ApiEnvelope<ChangeRequestWire>>(CHANGE_BASE, command, { headers: commandHeaders(command.idempotencyKey) })));
  },
  async decideChange(id: string, action: 'approve' | 'reject' | 'cancel', command: ChangeDecisionCommand): Promise<MembershipChangeRequest> {
    return mapChange(unwrap(await api.post<ApiEnvelope<ChangeRequestWire>>(`${CHANGE_BASE}/${id}/${action}`, command)));
  },
  async applyChange(id: string): Promise<MembershipChangeRequest> {
    return mapChange(unwrap(await api.post<ApiEnvelope<ChangeRequestWire>>(`${CHANGE_BASE}/${id}/apply`)));
  },
  async assignments(id: string): Promise<StaffAssignment[]> {
    return unwrap(await api.get<ApiEnvelope<AssignmentWire[]>>(`${PACKAGE_BASE}/${id}/staff-assignments`)).map(mapAssignment);
  },
  async assign(id: string, command: StaffAssignmentCommand): Promise<StaffAssignment> {
    return mapAssignment(unwrap(await api.post<ApiEnvelope<AssignmentWire>>(`${PACKAGE_BASE}/${id}/staff-assignments`, command)));
  },
  async employees(pageSize = 100): Promise<EmployeeOption[]> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<EmployeeWire>>>('/v1/employees', { query: { page: 0, size: pageSize } }));
    return wire.content.map((employee) => ({
      id: String(employee.id), employeeCode: employee.employeeCode, fullName: employee.fullName,
      displayName: employee.displayName ?? undefined,
      homeBranchId: employee.homeBranchId == null ? undefined : String(employee.homeBranchId),
      homeBranchName: employee.homeBranchName ?? undefined, employmentStatus: employee.employmentStatus,
    }));
  },
  async customers(search: string, pageSize = 20): Promise<CustomerOption[]> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<CustomerWire>>>('/v1/customers', { query: { q: search, page: 0, size: pageSize } }));
    return wire.content.map((customer) => ({ id: String(customer.id), customerCode: customer.customerCode, fullName: customer.fullName, phone: customer.phone ?? undefined }));
  },
  async confirmedOrders(pageSize = 50): Promise<ConfirmedOrderOption[]> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<OrderWire>>>('/v1/orders', { query: { status: 'confirmed', page: 0, size: pageSize } }));
    return wire.content.filter((order) => order.status === 'confirmed').map((order) => ({
      id: String(order.id), orderNo: order.orderNo, branchId: String(order.branchId), branchName: order.branchName ?? undefined,
      customerId: String(order.customerId), customerName: order.customerName,
      items: (order.items ?? []).map((item) => ({ id: String(item.id), description: item.descriptionSnapshot ?? String(item.productVersionId), quantity: item.quantity ?? 1, productVersionId: String(item.productVersionId) })),
    }));
  },
  async grant(command: MembershipGrantCommand): Promise<GrantResult> {
    const wire = unwrap(await api.post<ApiEnvelope<{ memberships: MembershipWire[]; instanceCount: number; idempotentReplay: boolean }>>(`${PACKAGE_BASE}/grant`, command, { headers: commandHeaders(command.idempotencyKey) }));
    return { memberships: wire.memberships.map(mapMembershipPackage), instanceCount: wire.instanceCount, idempotentReplay: wire.idempotentReplay };
  },
  async productVersions(productId: string, pageSize = 100): Promise<ProductVersionOption[]> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<ProductVersionWire>>>(`/v1/catalog/products/${productId}/versions`, { query: { page: 0, size: pageSize } }));
    return wire.content.map((version) => ({ id: String(version.id), productId: String(version.productId), productName: version.productName, versionLabel: version.versionLabel, status: version.status }));
  },
  async renew(id: string, productVersionId: string, quantity = 1): Promise<RenewalResult> {
    const wire = unwrap(await api.post<ApiEnvelope<{ sourceMembershipId: string | number; sourceMembershipNo: string; leadId: string | number; orderId: string | number; orderStatus: string; projectedStartAt?: string | null; startRule: string; reusedExistingDraft: boolean; nextStep: string }>>(`${PACKAGE_BASE}/${id}/renewals`, { productVersionId, quantity }));
    return { sourceMembershipId: String(wire.sourceMembershipId), sourceMembershipNo: wire.sourceMembershipNo, leadId: String(wire.leadId), orderId: String(wire.orderId), orderStatus: wire.orderStatus, projectedStartAt: wire.projectedStartAt ?? undefined, startRule: wire.startRule, reusedExistingDraft: wire.reusedExistingDraft, nextStep: wire.nextStep };
  },
  async unassigned(role: 'care_sale' | 'trainer', page: number, pageSize: number): Promise<Paged<MembershipPackage>> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<MembershipWire>>>(`${PACKAGE_BASE}/unassigned`, { query: { role, page: page - 1, size: pageSize } }));
    return mapSpringPage(wire, mapMembershipPackage);
  },
  async expiringSoon(withinDays: number, page: number, pageSize: number): Promise<Paged<MembershipPackage>> {
    const wire = unwrap(await api.get<ApiEnvelope<SpringPageWire<MembershipWire>>>(`${PACKAGE_BASE}/expiring-soon`, { query: { withinDays, page: page - 1, size: pageSize } }));
    return mapSpringPage(wire, mapMembershipPackage);
  },
  /* Bulk extension (bug log #40), admin only. */
  bulkExtensionPreview(input: BulkExtensionInput): Promise<BulkExtensionPreview> {
    return api.post<BulkExtensionPreview>(`${BULK_EXTENSION_BASE}/preview`, input);
  },
  runBulkExtension(input: BulkExtensionInput): Promise<BulkExtension> {
    return api.post<BulkExtension>(BULK_EXTENSION_BASE, input);
  },
  bulkExtensions(page: number, pageSize: number): Promise<Paged<BulkExtension>> {
    return api.get<Paged<BulkExtension>>(BULK_EXTENSION_BASE, { query: { page, pageSize } });
  },
  revertBulkExtension(id: string, reason: string): Promise<BulkExtension> {
    return api.post<BulkExtension>(`${BULK_EXTENSION_BASE}/${id}/revert`, { reason });
  },
};

const BULK_EXTENSION_BASE = '/v1/bulk-extensions';

export function isHoiVienProfileStatus(status: HoiVien['trangThai']): status is HoiVienProfileStatus {
  return status === 'dang-hoat-dong' || status === 'bi-khoa' || status === 'luu-tru';
}
