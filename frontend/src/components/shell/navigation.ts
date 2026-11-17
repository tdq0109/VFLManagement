import type { Role } from '@/lib/auth/permissions';
import { hasMinRole } from '@/lib/auth/permissions';
import type { UserProfile } from '@/lib/auth/types';
import { manMacDinh, manMacDinhTrong } from '@/lib/manHinh';

/* Menu là dữ liệu, không phải JSX: thêm màn là thêm một dòng, quyền tự lọc.
   minRole là mức tối thiểu để thấy mục menu. */

export interface NavItem {
  /** Khoá i18n. */
  labelKey: string;
  href: string;
  minRole?: Role;
  /** Hiện mục khi có ít nhất một quyền thực ở tenant hoặc một CLB. */
  permissionAny?: readonly string[];
  /**
   * Như `permissionAny` nhưng CHỈ tính grant cấp tenant.
   *
   * Dành cho màn mà backend kiểm quyền với `resourceBranchId = null` — ở đó chỉ
   * vai trò cấp tenant được tính, nên một quyền chỉ có tại một CLB sẽ hiện mục
   * menu rồi 403 ở mọi lời gọi.
   */
  permissionTenantAny?: readonly string[];
  /** Có một trong các quyền này thì bỏ qua `minRole` (V55: LEAD_VIEW_ALL mở màn Lead cho người dưới Quản lý). */
  hoacQuyen?: readonly string[];
  /** Ẩn với vai trò từ mức này trở lên (mục chỉ dành cho cấp dưới). */
  anTuRole?: Role;
  /** Chỉ quản trị nền tảng (UserProfile.platformAdmin) mới thấy. */
  chiNenTang?: boolean;
  /** Mục con của một nhóm thả xuống trên menu (xem NHOM_NAV). Các mục cùng nhóm phải đứng liền nhau. */
  nhom?: NhomNav;
  /** Nhãn khi hiện như mục con trong nhóm; không có thì dùng `labelKey`. */
  labelConKey?: string;
}

/* Nhóm thả xuống trên menu: chỉ là cách HIỆN, không đổi quyền. Nhóm hiện khi thấy ít nhất một mục
   con; mục con vẫn lọc quyền riêng như mục thường. */
export type NhomNav = 'nhanSu' | 'checkIn';

export const NHOM_NAV: Readonly<Record<NhomNav, { labelKey: string }>> = {
  nhanSu: { labelKey: 'nav.nhom.nhanSu' },
  checkIn: { labelKey: 'nav.nhom.checkIn' },
};

/** Một dòng trên menu: mục lẻ, hoặc một nhóm thả xuống gom các mục con liền nhau. */
export type DongNav =
  | { loai: 'muc'; item: NavItem }
  | { loai: 'nhom'; nhom: NhomNav; labelKey: string; items: NavItem[] };

/** Gom các mục đã lọc quyền thành dòng menu, giữ nguyên thứ tự trong NAV. */
export function dongNav(items: readonly NavItem[]): DongNav[] {
  const ra: DongNav[] = [];
  for (const item of items) {
    const cuoi = ra[ra.length - 1];
    if (!item.nhom) ra.push({ loai: 'muc', item });
    else if (cuoi?.loai === 'nhom' && cuoi.nhom === item.nhom) cuoi.items.push(item);
    else ra.push({ loai: 'nhom', nhom: item.nhom, labelKey: NHOM_NAV[item.nhom].labelKey, items: [item] });
  }
  return ra;
}

export const NAV: readonly NavItem[] = [
  /* Tổng quan gom báo cáo RPT-01…05, RPT-07: mỗi khối cần một trong ba mã REPORT_* tại CLB
     (TongQuanService). Không mã nào thì mọi lời gọi 403 — ẩn mục để người đó không mở app
     vào thẳng một trang báo thiếu quyền. Mã cũ (REPORT_VIEW…) đã được backend mở rộng sang
     mã SRS trong tập quyền phiên (MaQuyenSrs). */
  {
    labelKey: 'nav.tongQuan',
    href: '/tong-quan',
    permissionAny: ['REPORT_FINANCE', 'REPORT_OPERATION', 'REPORT_SALES'],
  },
  /* Báo cáo chốt ngày (RPT-09, SRS v2.2): BaoCaoChotNgayService — cùng ba mã REPORT_* theo CLB. */
  {
    labelKey: 'nav.baoCaoNgay',
    href: '/bao-cao-ngay',
    permissionAny: ['REPORT_FINANCE', 'REPORT_OPERATION', 'REPORT_SALES'],
  },
  /* /lead là màn thống kê của Quản lý trở lên (có Hiệu suất bán hàng); Sale/PT làm việc ở
     /lead/cua-toi (LeadScreen tự chuyển họ sang đó). Cả ba mục vẫn gác bằng LEAD_VIEW (cả CLB)
     hoặc LEAD_VIEW_ASSIGNED (lead giao cho mình) — đúng hai mã LeadQueryService kiểm; không
     gác thì tài khoản chưa có quyền Lead thấy mục menu và vừa đăng nhập đã nhận 403. */
  {
    labelKey: 'nav.lead',
    href: '/lead',
    minRole: 'manager',
    hoacQuyen: ['LEAD_VIEW_ALL'],
    permissionAny: ['LEAD_VIEW', 'LEAD_VIEW_ASSIGNED', 'LEAD_VIEW_ALL'],
  },
  {
    labelKey: 'nav.hieuSuatCuaToi',
    href: '/lead/cua-toi',
    anTuRole: 'manager',
    permissionAny: ['LEAD_VIEW', 'LEAD_VIEW_ASSIGNED'],
  },
  {
    labelKey: 'nav.manLamViec',
    href: '/lead/cua-toi/lam-viec',
    anTuRole: 'manager',
    permissionAny: ['LEAD_VIEW', 'LEAD_VIEW_ASSIGNED'],
  },
  /* Vận hành CRM (LeadVanHanhController): MỘT mục menu, bốn tab bên trong — Lịch hẹn, Lễ tân,
     Tập thử, Cảnh báo SLA (/lead/van-hanh/*). Cùng hai mã quyền đọc lead với các mục trên; mỗi
     người chỉ thấy lead trong tầm của mình, chỉnh ngưỡng SLA chỉ Quản lý trở lên. */
  { labelKey: 'nav.vanHanhCrm', href: '/lead/van-hanh', permissionAny: ['LEAD_VIEW', 'LEAD_VIEW_ASSIGNED'] },
  /* Check-in tại quầy (CheckInQuayController /api/v1/check-in — CHK-01…07, CHK-10). Mã khớp
     `CheckInQuayService.QUYEN_VAO`, kiểm theo CLB; ACCESS_CHECKIN là mã cũ, backend tính là giữ
     CHECKIN_PERFORM (MaQuyenSrs). Cho vào ngoại lệ (CHECKIN_OVERRIDE) là nút trong màn. */
  /* Nhóm Check-in: quầy + máy khuôn mặt (cùng việc vào cửa; đăng ký khuôn mặt dùng chung — V62). */
  {
    labelKey: 'nav.checkIn',
    labelConKey: 'nav.nhom.checkIn.quay',
    href: '/check-in',
    permissionAny: ['CHECKIN_PERFORM', 'ACCESS_CHECKIN'],
    nhom: 'checkIn',
  },
  /* Máy chấm công khuôn mặt (V60, ThietBiKhuonMatController /api/v1/thiet-bi-khuon-mat): nhật ký chấm công
     nhân viên + vào cửa hội viên từ máy DAH1017, ghép người, khai báo máy. Backend kiểm theo CLB. */
  {
    labelKey: 'nav.khuonMat',
    href: '/thiet-bi-khuon-mat',
    permissionAny: ['FACE_DEVICE_MANAGE', 'FACE_PERSON_MAP'],
    nhom: 'checkIn',
    labelConKey: 'nav.nhom.checkIn.khuonMat',
  },
  { labelKey: 'nav.hoiVien', href: '/hoi-vien' },
  /* RPT-07 — gói sắp hết hạn & Lead tái tục (đợt F). Mã quyền khớp `GoiSapHetHanService.READ`
     (Quản lý trở lên luôn thấy — backend cho hasAnyRole ADMIN/DIRECTOR/MANAGER). */
  {
    labelKey: 'nav.taiTuc',
    href: '/tai-tuc',
    permissionAny: ['REPORT_SALES', 'LEAD_VIEW', 'LEAD_WORK', 'MEMBER_VIEW'],
  },
  {
    labelKey: 'nav.khachHang',
    href: '/khach-hang',
    // MEMBER_MANAGE vẫn thấy lối vào để nhận trạng thái thiếu CUSTOMER_* rõ ràng;
    // màn đích không fetch dữ liệu nếu chưa có quyền khách hàng.
    permissionAny: ['CUSTOMER_READ', 'CUSTOMER_WRITE', 'MEMBER_MANAGE'],
  },
  /* Nhóm "Nhân sự" trên menu: Nhân viên · Tài khoản · Vai trò & quyền. */
  {
    labelKey: 'nav.nhanVien',
    labelConKey: 'nav.nhom.nhanSu.nhanVien',
    href: '/nhan-vien',
    minRole: 'leader',
    nhom: 'nhanSu',
  },
  /* Màn Tài khoản: cấp lối vào hệ thống và gán vai trò.

     Điều kiện là GRANT THẬT, không phải tên vai trò. "Chỉ admin thấy được" đúng
     vì ba mã ACCOUNT_* chỉ được cấp cho vai trò quản trị (xem
     tools/demo_role_grants.sql) — chứ không vì mã nguồn có chỗ nào so chuỗi
     'ADMIN'. Đơn vị nào muốn giao việc mở tài khoản cho Giám đốc CLB thì cấp
     ACCOUNT_VIEW + ACCOUNT_MANAGE cho vai trò đó, không cần sửa dòng này. */
  {
    labelKey: 'nav.taiKhoan',
    href: '/tai-khoan',
    permissionTenantAny: ['ACCOUNT_VIEW', 'ACCOUNT_MANAGE'],
    nhom: 'nhanSu',
  },
  /* Vai trò & quyền (SYS-03): sửa vai trò nào giữ mã quyền nào. Mã riêng ROLE_PERMISSION_MANAGE (V45),
     cấp bằng tools/srs_vai_tro_quyen.sql; gán cấp công ty mới tính. */
  {
    labelKey: 'nav.vaiTroQuyen',
    href: '/vai-tro-quyen',
    permissionTenantAny: ['ROLE_PERMISSION_MANAGE'],
    nhom: 'nhanSu',
  },
  { labelKey: 'nav.sanPham', href: '/san-pham', minRole: 'leader' },
  /* Quản lý CLB (SYS-02, ClbController /api/v1/clb): danh mục CLB, giờ hoạt động, tài khoản nhận CK,
     gói khả dụng, phạm vi truy cập. Tác nhân SRS là Quản trị viên — khớp `ClbService.QUYEN`
     (ADMIN được cấp BRANCH_MANAGE). */
  { labelKey: 'nav.clb', href: '/clb', permissionAny: ['BRANCH_MANAGE'] },
  /* Lịch PT (LichPtController, /api/v1/lich-pt): một mục, ba tab — Buổi hôm nay, Lịch HLV, Gói PT.
     Thay mục "Đặt lịch" cũ (màn chạy dữ liệu mẫu /v1/schedules, chưa có backend); trang /dat-lich
     vẫn còn nhưng không nằm trên menu nữa. Gác bằng MEMBER_VIEW — đúng mã LichPtService kiểm để xem;
     đặt / đổi / huỷ cần thêm ACCESS_CHECKIN hoặc MEMBER_MANAGE, backend kiểm theo CLB. */
  { labelKey: 'nav.lichPt', href: '/lich-pt', permissionAny: ['MEMBER_VIEW'] },
  /* Lớp nhóm (CLS-01…03, SRS v2.2): LopNhomService — quản lý lớp CLASS_MANAGE, đăng ký CLASS_BOOK. */
  { labelKey: 'nav.lopNhom', href: '/lop-nhom', permissionAny: ['CLASS_MANAGE', 'CLASS_BOOK'] },
  /* Bán vé ngày tại quầy + ca thu ngân (PosController, /api/v1/pos — PAY-15). Gác bằng quyền
     thật, khớp CaThuNganService: SHIFT_OPEN_CLOSE làm ca, SHIFT_RECONCILE đối soát / chốt ngày.
     POS_OPERATE là mã cũ, backend tính là giữ SHIFT_OPEN_CLOSE (MaQuyenSrs). */
  {
    labelKey: 'nav.banHangQuay',
    href: '/ban-hang/quay',
    permissionAny: ['SHIFT_OPEN_CLOSE', 'SHIFT_RECONCILE', 'POS_OPERATE'],
  },
  /* Giám sát ca nhìn ca của người khác: người đối soát (SHIFT_RECONCILE) và người duyệt huỷ
     phiếu (PAYMENT_VOID_APPROVE). Thu ngân thấy ca của mình ở màn Bán vé ngày. Backend kiểm
     lại theo CLB. */
  {
    labelKey: 'nav.giamSatCa',
    href: '/ban-hang/giam-sat-ca',
    permissionAny: ['SHIFT_RECONCILE', 'PAYMENT_VOID_APPROVE'],
  },
  /* Phiếu thu BN- (PAY-22, SRS v2.2): lập (một / nhiều hợp đồng), xem, sửa, huỷ, in. Khớp
     PhieuThuService.QUYEN_XEM. */
  {
    labelKey: 'nav.phieuThu',
    href: '/ban-hang/phieu-thu',
    permissionAny: ['PAYMENT_COLLECT', 'PAYMENT_VOID_APPROVE', 'SHIFT_RECONCILE', 'REPORT_FINANCE', 'PAYMENT_RECONCILE_MONTH'],
  },
  /* Đối soát tháng của kế toán (PAY-23): PAYMENT_RECONCILE_MONTH đánh dấu / chốt; REPORT_FINANCE xem. */
  {
    labelKey: 'nav.doiSoatThang',
    href: '/ban-hang/doi-soat-thang',
    permissionAny: ['PAYMENT_RECONCILE_MONTH', 'REPORT_FINANCE'],
  },
  /* Duyệt giảm tay vượt hạn mức (ORD-01, DuyetGiamTayController /api/v1/duyet-giam). Người duyệt
     L1 (Quản lý CLB) / L2 (Ban điều hành); backend kiểm lại cấp + CLB + bốn mắt. Người lập xem / rút
     yêu cầu của mình ngay trên chi tiết hợp đồng, không cần mục menu. */
  {
    labelKey: 'dcGiam.nav',
    href: '/ban-hang/duyet-giam',
    permissionAny: ['DISCOUNT_APPROVE_L1', 'DISCOUNT_APPROVE_L2'],
  },
  /* Hàng chờ hoàn tiền (PAY-09, đợt C — TienController /api/v1/refund-requests): Quản lý CLB lập,
     Kế toán trưởng / Ban điều hành duyệt, Thu ngân / Kế toán chi. Backend kiểm lại theo CLB.
     FINANCE_WRITE là mã cũ tương đương REFUND_REQUEST + REFUND_PAY. */
  {
    labelKey: 'dcTien.nav.hoanTien',
    href: '/ban-hang/hoan-tien',
    permissionAny: ['REFUND_REQUEST', 'REFUND_APPROVE', 'REFUND_APPROVE_EXEC', 'REFUND_PAY', 'FINANCE_WRITE'],
  },
  /* Gác bằng QUYỀN THẬT, không bằng cấp bậc vai trò.
  
     `minRole: 'staff'` để lọt tài khoản KHÔNG có vai trò nào: `mapBackendUserInfo` lùi về
     'staff' khi không nhận ra mã vai trò nào, nên rank 20 ≥ 20 và mục menu hiện ra. Kiểm thử
     24/09: tài khoản trắng vẫn mở được màn và bấm được "Lập hợp đồng", rồi nhận 403 từ
     POST /contracts — backend an toàn, nhưng màn thì mời người dùng vào ngõ cụt.
  
     Hai mã dưới đây khớp `HopDongQueryService.QUYEN_DOC`, tức đúng điều kiện backend dùng để
     quyết định có cho đọc hợp đồng hay không. */
  {
    labelKey: 'nav.hopDong',
    href: '/ban-hang/hop-dong',
    /* Ba mã CONTRACT_* là mã chính (V14); ORDER_CREATE và SALES_WRITE là mã CŨ còn được
       backend chấp nhận trong giai đoạn chuyển đổi. Danh sách này khớp
       `HopDongQueryService.QUYEN_DOC`, tức đúng điều kiện backend dùng để cho đọc hợp đồng. */
    permissionAny: ['CONTRACT_VIEW', 'ORDER_CREATE', 'SALES_WRITE'],
  },
  /* Đơn phí dịch vụ (ORD-06): phí tạm khóa, chuyển nhượng… không qua hợp đồng. Mã quyền
     khớp `DonPhiDichVuService.READ`. */
  {
    labelKey: 'nav.donPhi',
    href: '/ban-hang/phi-dich-vu',
    permissionAny: ['ORDER_CREATE', 'SALES_WRITE', 'PAYMENT_COLLECT', 'PAYMENT_CONFIRM'],
  },
  /* Màn Đối soát vận hành: sáu tín hiệu, mỗi tín hiệu là một lỗi đã xảy ra thật.

     Quyền cấp ĐƠN VỊ, không cấp CLB — số liệu gộp tiền và hợp đồng của toàn đơn vị, nên một
     trưởng CLB xem được là xem được doanh thu CLB khác. Khớp `requirePermission(..., null)`
     ở DoiSoatService. */
  {
    labelKey: 'nav.doiSoat',
    href: '/doi-soat',
    permissionTenantAny: ['SETTINGS_MANAGE'],
  },
  /* Tạo / quản lý doanh nghiệp (tenant) dùng thử — chỉ quản trị nền tảng; backend kiểm lại. */
  { labelKey: 'nav.quanTriTenant', href: '/quan-tri/doanh-nghiep', chiNenTang: true },
];

/** href của mọi màn trong menu. */
export const NAV_HREFS: readonly string[] = NAV.map((item) => item.href);

/** Màn mở khi vào `/` — màn đã nối API thật, xem lib/manHinh.ts. Không theo người dùng;
    trang gốc dùng `trangMacDinhCua` khi đã biết ai đang đăng nhập. */
export const TRANG_MAC_DINH = manMacDinh(NAV_HREFS);

/** Màn mở khi vào `/` cho ĐÚNG người này: màn đã nối API đầu tiên mà họ thấy trong menu.
    Không màn nào thì rơi về mặc định chung — màn đích tự hiện trạng thái thiếu quyền. */
export function trangMacDinhCua(user: NguoiXemMenu): string {
  const thay = visibleNav(user).map((item) => item.href);
  return thay.length > 0 ? manMacDinhTrong(thay) ?? TRANG_MAC_DINH : TRANG_MAC_DINH;
}

/* Lọc theo quyền THẬT, không chỉ theo vai trò: nhánh tdq0109 bỏ phần lọc quyền
   để mọi màn đều hiện khi còn chạy dữ liệu mẫu. Sau tích hợp, các màn hội viên
   và khách hàng gọi API thật nên phải giữ điều kiện quyền — ẩn mục menu không
   phải cơ chế bảo vệ, nhưng hiện một mục mà mọi lời gọi đều 403 cũng không phải
   trải nghiệm đúng. Backend vẫn là nơi quyết định mọi mutation. */
export function visibleNav(user: NguoiXemMenu): NavItem[] {
  const quyenTenant = new Set(user.permissions ?? []);
  const permissions = new Set([
    ...quyenTenant,
    ...Object.values(user.branchPermissions ?? {}).flat(),
  ]);
  /* V54 — màn Admin tắt cho vai trò của người này (màn Vai trò & quyền), gộp sẵn ở backend. */
  const an = new Set(user.anManHinh ?? []);
  const thay = NAV.filter(
    (item) =>
      !an.has(item.href) &&
      (!item.chiNenTang || Boolean(user.platformAdmin)) &&
      (item.minRole === undefined ||
        hasMinRole(user, item.minRole) ||
        (item.hoacQuyen?.some((code) => permissions.has(code)) ?? false)) &&
      (item.anTuRole === undefined || !hasMinRole(user, item.anTuRole)) &&
      (item.permissionAny === undefined || item.permissionAny.some((code) => permissions.has(code))) &&
      (item.permissionTenantAny === undefined ||
        item.permissionTenantAny.some((code) => quyenTenant.has(code))),
  );
  /* V54 — màn mở đầu của vai trò đứng đầu menu; đó cũng là màn mở ra khi vào `/` (trangMacDinhCua). */
  const dau = thay.find((item) => item.href === user.manMoDau);
  return dau ? [dau, ...thay.filter((item) => item !== dau)] : thay;
}

/** Những gì của người dùng mà việc lọc menu cần. */
export type NguoiXemMenu = Pick<
  UserProfile,
  'role' | 'permissions' | 'branchPermissions' | 'platformAdmin' | 'anManHinh' | 'manMoDau'
>;

/** Mục menu ứng với một đường dẫn: mục có href khớp DÀI NHẤT (/lead/cua-toi/lam-viec không thuộc /lead/cua-toi). */
export function mucCuaDuongDan(pathname: string): NavItem | undefined {
  return NAV.filter((item) => pathname === item.href || pathname.startsWith(`${item.href}/`))
    .sort((a, b) => b.href.length - a.href.length)[0];
}

/**
 * V54 — đường dẫn đang mở thuộc một màn Admin đã TẮT cho vai trò của người này. Gõ thẳng URL hay bấm link cũ
 * cũng không vào được — AppShell hiện thông báo thay cho màn. Lớp hiển thị; quyền thật vẫn ở backend.
 */
export function manDaTat(user: Pick<UserProfile, 'anManHinh'>, pathname: string): boolean {
  const muc = mucCuaDuongDan(pathname);
  return !!muc && (user.anManHinh ?? []).includes(muc.href);
}

/** Danh mục màn Admin bật / tắt được ở màn Vai trò & quyền (mọi mục menu, trừ mục riêng của nền tảng). */
export const MAN_CAU_HINH: readonly NavItem[] = NAV.filter((item) => !item.chiNenTang);
