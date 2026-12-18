import type { QueryClient } from '@tanstack/react-query';

/* Nơi duy nhất khai báo khoá cache. Rải chuỗi khắp nơi thì luôn sót một chỗ
   khi invalidate.

   keys là cây khoá phân cấp: keys.hoiVien.all khớp mọi truy vấn hội viên,
   keys.hoiVien.list(params, scope) là một trang cụ thể theo phiên/phạm vi.

   AFFECTED_BY gom những nhánh mà một sự kiện nghiệp vụ ảnh hưởng tới. Bán một
   hợp đồng đụng tới hội viên, công nợ và tổng quan cùng lúc, khai ở đây thì sửa
   một chỗ. */

export const keys = {
  session: ['session'] as const,

  khachHang: {
    all: ['khach-hang'] as const,
    list: (params: object, scope: object) => ['khach-hang', 'list', scope, params] as const,
    detail: (id: string, scope: object) => ['khach-hang', 'detail', scope, id] as const,
    packages: (id: string, scope: object) => ['khach-hang', 'packages', scope, id] as const,
    /** SRS v1.0: khoá tên, đồng ý, giám hộ, ngừng dùng. */
    hoSoSrs: (id: string, scope: object) => ['khach-hang', 'ho-so-srs', scope, id] as const,
    yeuCauDoiTen: (scope: object) => ['khach-hang', 'yeu-cau-doi-ten', scope] as const,
    traCuu: (q: string, scope: object) => ['khach-hang', 'tra-cuu', scope, q] as const,
  },

  hoiVien: {
    all: ['hoi-vien'] as const,
    /* Transfers / upgrades / freezes on Bán hàng › Đơn phí dịch vụ — under hoi-vien so package mutations refresh it. */
    packageServices: (params: object) => ['hoi-vien', 'package-services', params] as const,
    packageSearch: (search: string, scope: object) => ['hoi-vien', 'package-search', scope, search] as const,
    grants: (scope: object) => ['hoi-vien', 'grants', scope] as const,
    list: (params: object, scope: object) => ['hoi-vien', 'list', scope, params] as const,
    detail: (id: string, scope: object) => ['hoi-vien', 'detail', scope, id] as const,
    takeCare: (id: string, params: object, scope: object) => ['hoi-vien', 'take-care', scope, id, params] as const,
    packages: (memberId: string, params: object, scope: object) =>
      ['hoi-vien', 'packages', scope, memberId, params] as const,
    packageDetail: (id: string, scope: object) =>
      ['hoi-vien', 'package', scope, id] as const,
    participants: (id: string, scope: object) =>
      ['hoi-vien', 'package', scope, id, 'participants'] as const,
    entitlements: (id: string, scope: object) =>
      ['hoi-vien', 'package', scope, id, 'entitlements'] as const,
    branchAccess: (id: string, scope: object) =>
      ['hoi-vien', 'package', scope, id, 'branch-access'] as const,
    eligibility: (id: string, scope: object) =>
      ['hoi-vien', 'package', scope, id, 'eligibility'] as const,
    usage: (id: string, params: object, scope: object) =>
      ['hoi-vien', 'package', scope, id, 'usage', params] as const,
    freezes: (id: string, scope: object) =>
      ['hoi-vien', 'package', scope, id, 'freezes'] as const,
    changes: (params: object, scope: object) =>
      ['hoi-vien', 'changes', scope, params] as const,
    changeDetail: (id: string, scope: object) =>
      ['hoi-vien', 'change', scope, id] as const,
    assignments: (id: string, scope: object) =>
      ['hoi-vien', 'package', scope, id, 'assignments'] as const,
    management: (kind: string, params: object, scope: object) =>
      ['hoi-vien', 'management', scope, kind, params] as const,
    orders: (scope: object) => ['hoi-vien', 'options', scope, 'confirmed-orders'] as const,
    employees: (scope: object) => ['hoi-vien', 'options', scope, 'employees'] as const,
    customers: (search: string, scope: object) =>
      ['hoi-vien', 'options', scope, 'customers', search] as const,
  },
  nhanVien: {
    all: ['nhan-vien'] as const,
    list: (params: object) => ['nhan-vien', 'list', params] as const,
    detail: (id: string) => ['nhan-vien', 'detail', id] as const,
    danhMuc: ['nhan-vien-danh-muc'] as const,
    luong: (id: string) => ['nhan-vien', 'luong', id] as const,
    /* HR profile (S-04 / S-05): under the same prefix so employee changes refresh them too. */
    positions: (id: string) => ['nhan-vien', 'positions', id] as const,
    managerCandidates: (id: string) => ['nhan-vien', 'manager-candidates', id] as const,
    payTerms: (id: string) => ['nhan-vien', 'pay-terms', id] as const,
  },
  /* Màn Nhân sự ngoài danh bạ: nghỉ phép, công bù, bảng lương, phiếu lương,
     Pro Skill, cài đặt. Cùng tiền tố 'nhan-su' để một lần invalidate là đủ. */
  nhanSu: {
    all: ['nhan-su'] as const,
    caiDat: ['nhan-su', 'cai-dat'] as const,
    choDuyet: ['nhan-su', 'nghi', 'cho-duyet'] as const,
    donNghi: (params: object) => ['nhan-su', 'nghi', 'ds', params] as const,
    soDuNghi: (id: string) => ['nhan-su', 'nghi', 'so-du', id] as const,
    congBu: (locationId?: string) => ['nhan-su', 'cong-bu', locationId ?? 'all'] as const,
    soCongBu: (id: string) => ['nhan-su', 'cong-bu', 'so', id] as const,
    bhxh: (params: object) => ['nhan-su', 'luong', 'bhxh', params] as const,
    luongCoBan: (params: object) => ['nhan-su', 'luong', 'co-ban', params] as const,
    hoaHong: (params: object) => ['nhan-su', 'luong', 'hoa-hong', params] as const,
    luongLop: (params: object) => ['nhan-su', 'luong', 'lop', params] as const,
    phieu: (ky: string) => ['nhan-su', 'phieu', ky] as const,
    chiTietPhieu: (id: string) => ['nhan-su', 'phieu', 'ct', id] as const,
    proSkill: (locationId?: string) => ['nhan-su', 'pro-skill', locationId ?? 'all'] as const,
  },
  /* Quản trị doanh nghiệp (tenant) — chỉ quản trị nền tảng. */
  quanTriTenant: {
    all: ['quan-tri-tenant'] as const,
    list: (params: object) => ['quan-tri-tenant', 'list', params] as const,
    detail: (id: string) => ['quan-tri-tenant', 'detail', id] as const,
  },
  /* "Tài khoản của tôi" — tài khoản của chính người đăng nhập. */
  taiKhoanCuaToi: {
    all: ['tai-khoan-cua-toi'] as const,
  },
  /* Vai trò & quyền (SYS-03): một bảng duy nhất, lưu xong ghi đè bằng kết quả backend trả. */
  vaiTroQuyen: {
    all: ['vai-tro-quyen'] as const,
  },
  taiKhoan: {
    all: ['tai-khoan'] as const,
    list: (params: object) => ['tai-khoan', 'list', params] as const,
    detail: (id: string) => ['tai-khoan', 'detail', id] as const,
    /** V55 — quyền riêng của một tài khoản. */
    quyenRieng: (id: string) => ['tai-khoan', 'quyen-rieng', id] as const,
    /* Danh sách vai trò của đơn vị — ít đổi, nằm dưới cùng tiền tố nên `all`
       quét hết khi có ai đó sửa vai trò. */
    vaiTro: ['tai-khoan', 'vai-tro'] as const,
  },
  /* Đối soát vận hành. `all` nằm trên cả bảng và chi tiết, để một lượt chạy tay
     kích hoạt gói đã hẹn làm mới cả hai cùng lúc — con số và danh sách nói về
     cùng một sự việc, lệch nhau thì người dùng không biết tin cái nào. */
  doiSoat: {
    all: ['doi-soat'] as const,
    bang: ['doi-soat', 'bang'] as const,
    chiTiet: (ma: string) => ['doi-soat', 'chi-tiet', ma] as const,
  },
  sanPham: {
    all: ['san-pham'] as const,
    list: (params: object) => ['san-pham', 'list', params] as const,
    detail: (id: string) => ['san-pham', 'detail', id] as const,
    /* PRD-02: lịch sử phiên bản giá của một sản phẩm. */
    phienBan: (id: string) => ['san-pham', 'phien-ban', id] as const,
    /* Free transfer / upgrade / freeze uses of one product. */
    freeServiceUses: (id: string) => ['san-pham', 'free-service-uses', id] as const,
    bangGia: ['san-pham', 'bang-gia'] as const,
    /* Đếm trên toàn danh mục và doanh số theo sản phẩm — nằm dưới cùng tiền tố
       'san-pham' nên `all` quét hết khi giá hay trạng thái đổi. */
    tongQuan: (params: object) => ['san-pham', 'tong-quan', params] as const,
  },
  khuyenMai: {
    all: ['khuyen-mai'] as const,
  },
  voucher: {
    all: ['voucher'] as const,
    dot: (params: object) => ['voucher', 'dot', params] as const,
    ma: (params: object) => ['voucher', 'ma', params] as const,
  },
  datLich: {
    all: ['dat-lich'] as const,
    tuan: (params: object) => ['dat-lich', 'tuan', params] as const,
    buoi: (id: string) => ['dat-lich', 'buoi', id] as const,
    /* Lịch HLV để dò trùng — KHÔNG có locationId trong khoá vì phải nhìn mọi CLB. */
    hlv: (hlvId: string, tuNgay: string) => ['dat-lich', 'hlv', hlvId, tuNgay] as const,
    danhSachHlv: (locationId?: string) => ['dat-lich', 'ds-hlv', locationId ?? 'all'] as const,
  },
  banHangQuay: {
    all: ['ban-hang-quay'] as const,
    /* Ca đang mở của chính mình tại một CLB — mỗi CLB một ca riêng. */
    caDangMo: (locationId: string) => ['ban-hang-quay', 'ca-dang-mo', locationId] as const,
    hang: (locationId: string) => ['ban-hang-quay', 'hang', locationId] as const,
    /* Giám sát: danh sách ca của MỌI thu ngân theo bộ lọc, và một ca cụ thể. */
    danhSachCa: (params: object) => ['ban-hang-quay', 'ds-ca', params] as const,
    chiTietCa: (caId: string) => ['ban-hang-quay', 'ca', caId] as const,
    /* Ngày làm việc của quầy: mọi ca trong ngày + trạng thái chốt. */
    ngayLamViec: (ngay: string, locationId: string) =>
      ['ban-hang-quay', 'ngay', ngay, locationId] as const,
    /* Yêu cầu huỷ phiếu thu (PAY-13) theo CLB / trạng thái. */
    yeuCauHuy: (params: object) => ['ban-hang-quay', 'yeu-cau-huy', params] as const,
    /* V73: monthly cash summary saved by the system. */
    monthSummary: (locationId: string, month: string) =>
      ['ban-hang-quay', 'month-summary', locationId, month] as const,
  },
  /* RPT-07 — gói sắp hết hạn & tái tục. */
  taiTuc: {
    all: ['tai-tuc'] as const,
    list: (params: object) => ['tai-tuc', 'list', params] as const,
  },
  /* Check-in tại quầy (CHK-01…07, CHK-10) — hồ sơ vào cửa theo khách + CLB, lượt trong ngày. */
  checkIn: {
    all: ['check-in'] as const,
    hoSo: (khachId: string, locationId: string) => ['check-in', 'ho-so', locationId, khachId] as const,
    luot: (locationId: string, chi: string, trang = 1, soDong = 20) =>
      ['check-in', 'luot', locationId, chi, trang, soDong] as const,
    /** POC khuôn mặt: môi trường này có đặt FACE_URL không. */
    khuonMatBat: ['check-in', 'khuon-mat', 'bat'] as const,
  },
  /* HR parameters (UC-NS-05) and "Của tôi" (S-08). */
  hrParameters: (locationId: string) => ['nhan-su', 'hr-parameters', locationId] as const,
  my: {
    all: ['my-hr'] as const,
    leave: ['my-hr', 'leave'] as const,
    attendance: (date: string) => ['my-hr', 'attendance', date] as const,
  },
  /* Web Push of this account (V84). */
  push: {
    config: ['push', 'config'] as const,
  },
  /* Daily work log and daily plan (V83). */
  workLog: {
    all: ['work-log'] as const,
    day: (date: string) => ['work-log', 'day', date] as const,
    plan: ['work-log', 'plan'] as const,
    team: (branchId: string, date: string) => ['work-log', 'team', branchId, date] as const,
  },
  /* Attendance (V69): shift monitor and an employee's punches of a day. */
  attendance: {
    all: ['attendance'] as const,
    monitor: (locationId: string, date: string) => ['attendance', 'monitor', locationId, date] as const,
    punches: (locationId: string, employeeId: string, date: string) =>
      ['attendance', 'punches', locationId, employeeId, date] as const,
    log: (locationId: string, from: string, to: string, search: string, page: number, pageSize: number) =>
      ['attendance', 'log', locationId, from, to, search, page, pageSize] as const,
  },
  /* Máy chấm công khuôn mặt (V60) — máy, nhật ký sự kiện, người trên máy. */
  thietBiKhuonMat: {
    all: ['thiet-bi-khuon-mat'] as const,
    thietBi: (locationId: string) => ['thiet-bi-khuon-mat', 'may', locationId] as const,
    suKien: (params: object) => ['thiet-bi-khuon-mat', 'su-kien', params] as const,
    nguoi: (locationId: string, chiChuaGhep: boolean) => ['thiet-bi-khuon-mat', 'nguoi', locationId, chiChuaGhep] as const,
    ungVien: (q: string, locationId: string) => ['thiet-bi-khuon-mat', 'ung-vien', locationId, q] as const,
    dangKy: (locationId: string) => ['thiet-bi-khuon-mat', 'dang-ky', locationId] as const,
    hoSo: (params: object) => ['thiet-bi-khuon-mat', 'ho-so', params] as const,
    anhHoSo: (hoSoId: string) => ['thiet-bi-khuon-mat', 'ho-so-anh', hoSoId] as const,
  },
  /* SYS-05 — chuông thông báo / việc nội bộ. */
  thongBao: {
    all: ['thong-bao'] as const,
    hopThu: (caDaXuLy: boolean) => ['thong-bao', 'hop-thu', caDaXuLy] as const,
  },
  /* Đơn phí dịch vụ (ORD-06). */
  donPhi: {
    all: ['don-phi'] as const,
    list: (params: object) => ['don-phi', 'list', params] as const,
  },
  lead: {
    all: ['lead'] as const,
    list: (params: object) => ['lead', 'list', params] as const,
    pheu: (params: object) => ['lead', 'pheu', params] as const,
    /* Hiệu suất bán hàng — dưới tiền tố 'lead' để mọi thao tác trên lead
       (leadThayDoi, leadChot) tự làm mới số liệu. */
    hieuSuat: (params: object) => ['lead', 'hieu-suat', params] as const,
    hieuSuatCuaToi: (params: object) => ['lead', 'hieu-suat-cua-toi', params] as const,
    hieuSuatTheoNguon: (params: object) => ['lead', 'hieu-suat-theo-nguon', params] as const,
    /* Danh mục nguồn để quản lý (cả nguồn đang ẩn) — ngoài tiền tố 'lead' như danhMuc. */
    nguon: ['lead-nguon'] as const,
    detail: (id: string) => ['lead', 'detail', id] as const,
    parq: (id: string) => ['lead', 'parq', id] as const,
    /* Vé trải nghiệm (CRM-08) — dưới tiền tố 'lead' để leadThayDoi làm mới cùng lúc. */
    veTraiNghiem: (id: string) => ['lead', 've-trai-nghiem', id] as const,
    loaiVe: (params: object) => ['lead', 'loai-ve', params] as const,
    hopDongChoChot: (id: string) => ['lead', 'hop-dong-cho-chot', id] as const,
    /* Danh mục sản phẩm để lập hợp đồng — ít đổi, nằm NGOÀI tiền tố 'lead' để
       mỗi lần lead thay đổi không phải tải lại cả bảng giá. */
    sanPhamBan: () => ['lead-san-pham-ban'] as const,
    /* Danh mục (nguồn, sale, HLV…) ít đổi, không xoá khi lead đổi. */
    danhMuc: (locationId?: string) => ['lead-danh-muc', locationId ?? 'all'] as const,
    danhMucAll: ['lead-danh-muc'] as const,
    timKhach: (params: object) => ['lead', 'tim-khach', params] as const,
    /* Việc cần làm và lịch sử thay đổi — dưới tiền tố 'lead' nên mọi lệnh ghi
       trên lead (leadThayDoi) cũng làm mới chúng. */
    viec: (id: string) => ['lead', 'viec', id] as const,
    viecCuaToi: ['lead', 'viec-cua-toi'] as const,
    lichSu: (id: string) => ['lead', 'lich-su', id] as const,
    /* Màn vận hành CRM (lịch hẹn, lễ tân, tập thử, SLA) — dưới tiền tố 'lead' để mọi lệnh
       ghi trên lead làm mới luôn. */
    lich: (params: object) => ['lead', 'lich', params] as const,
    leTan: (params: object) => ['lead', 'le-tan', params] as const,
    tapThu: (params: object) => ['lead', 'tap-thu', params] as const,
    sla: (params: object) => ['lead', 'sla', params] as const,
  },
  /* Cụm Lịch PT — một tiền tố, mọi lệnh ghi (đặt, đổi, check-in, hoàn thành…) làm mới cả cụm. */
  /* Xếp ca làm việc + giờ hoạt động CLB (khu Xếp ca của Nhân sự). */
  xepCa: {
    all: ['xep-ca'] as const,
    bang: (params: object) => ['xep-ca', 'bang', params] as const,
  },
  /* Quản lý CLB (SYS-02): danh sách + chi tiết; lưu giờ hoạt động ở Xếp ca cũng làm mới nhóm này. */
  clb: {
    all: ['clb'] as const,
    ds: () => ['clb', 'ds'] as const,
    chiTiet: (id: string) => ['clb', 'chi-tiet', id] as const,
  },
  lichPt: {
    all: ['lich-pt'] as const,
    danhMuc: (locationId?: string) => ['lich-pt', 'danh-muc', locationId ?? 'all'] as const,
    coachCard: (coachId: string) => ['lich-pt', 'coach-card', coachId] as const,
    lich: (params: object) => ['lich-pt', 'lich', params] as const,
    goi: (params: object) => ['lich-pt', 'goi', params] as const,
    khungTrong: (params: object) => ['lich-pt', 'khung-trong', params] as const,
    lichSu: (entitlementId: string, participantId?: string) => ['lich-pt', 'lich-su', entitlementId, participantId ?? ''] as const,
    /* 31/10 — hội viên và suất F0 / FA chu kỳ 3 tháng (cảnh báo chưa dùng). */
    tapThu: (params: object) => ['lich-pt', 'tap-thu', params] as const,
    ratings: (params: object) => ['lich-pt', 'ratings', params] as const,
    foc: (customerId: string) => ['lich-pt', 'foc', customerId] as const,
  },
  /** Contract import history (V88). */
  contractImport: {
    batches: (locationId: string, page: number, pageSize: number) =>
      ['contract-import', 'batches', locationId, page, pageSize] as const,
    batch: (id: string) => ['contract-import', 'batch', id] as const,
  },
  /** V87: who is on duty on the club's shared desk account. */
  desk: {
    roster: ['desk', 'roster'] as const,
  },
  hopDong: {
    all: ['hop-dong'] as const,
    list: (params: object) => ['hop-dong', 'list', params] as const,
    detail: (id: string) => ['hop-dong', 'detail', id] as const,
    suggestedSeller: (customerId: string, locationId?: string) =>
      ['hop-dong', 'suggested-seller', customerId, locationId ?? ''] as const,
    /* Toàn bộ input nằm trong khoá: mỗi bộ input là một query riêng, nên đổi số lượng hay bỏ
       một dòng sẽ huỷ lượt đang bay và KHÔNG bao giờ hiện lại con số của bộ input trước.
       Giá hợp đồng không phải thứ được phép hiện sai một nhịp. */
    previewGia: (input: object) => ['hop-dong', 'preview-gia', input] as const,
    leadDangMo: (customerId: string, locationId: string) =>
      ['hop-dong', 'lead-dang-mo', customerId, locationId] as const,
    /* 31/10 — khuyến mãi áp được theo CLB + loại hợp đồng + sản phẩm đã chọn. */
    khuyenMaiApDung: (locationId: string, loaiHopDong: string, sanPhamIds: readonly string[]) =>
      ['hop-dong', 'khuyen-mai-ap-dung', locationId, loaiHopDong, sanPhamIds] as const,
  },
  /* Đợt C (c_donhang) — duyệt giảm tay vượt hạn mức (ORD-01). */
  discountLimits: ['discount-limits'] as const,
  contractStart: {
    all: ['contract-start'] as const,
    pending: (page: number, pageSize: number) => ['contract-start', 'pending', page, pageSize] as const,
  },
  duyetGiam: {
    all: ['duyet-giam'] as const,
    list: (params: object) => ['duyet-giam', 'list', params] as const,
    hopDong: (hopDongId: string) => ['duyet-giam', 'hop-dong', hopDongId] as const,
  },
  congNo: {
    all: ['cong-no'] as const,
  },
  /* Đợt C — nhóm Tiền (c_tien): biên nhận PAY-08, công nợ PAY-12, yêu cầu hoàn PAY-09.
     Công nợ nằm dưới tiền tố 'cong-no' để mọi chỗ đang quét keys.congNo.all (thu tiền hợp
     đồng, bán quầy) tự làm mới công nợ hợp đồng / khách. */
  tien: {
    all: ['tien'] as const,
    bienNhan: (phieuThuId: string) => ['tien', 'bien-nhan', phieuThuId] as const,
    congNoHopDong: (hopDongId: string) => ['cong-no', 'hop-dong', hopDongId] as const,
    congNoKhach: (khachHangId: string) => ['cong-no', 'khach-hang', khachHangId] as const,
    hoan: (params: object) => ['tien', 'hoan', params] as const,
    phieuThuGoc: (orderId: string) => ['tien', 'phieu-thu-goc', orderId] as const,
  },
  /* SRS v2.2 (sau demo 24/10) — phiếu thu BN- (PAY-22), đối soát tháng (PAY-23), lớp nhóm (CLS),
     báo cáo chốt ngày (RPT-09). */
  phieuThu: {
    all: ['phieu-thu'] as const,
    list: (params: object) => ['phieu-thu', 'list', params] as const,
    chiTiet: (id: string) => ['phieu-thu', 'chi-tiet', id] as const,
    conNo: (params: object) => ['phieu-thu', 'con-no', params] as const,
    soBienNhan: (params: object) => ['phieu-thu', 'so-bien-nhan', params] as const,
  },
  doiSoatThang: {
    all: ['doi-soat-thang'] as const,
    bang: (params: object) => ['doi-soat-thang', 'bang', params] as const,
  },
  lopNhom: {
    all: ['lop-nhom'] as const,
    danhMuc: ['lop-nhom', 'danh-muc'] as const,
    studio: (locationId: string) => ['lop-nhom', 'studio', locationId] as const,
    hlv: (locationId: string) => ['lop-nhom', 'hlv', locationId] as const,
    lop: (params: object) => ['lop-nhom', 'lop', params] as const,
    buoi: (params: object) => ['lop-nhom', 'buoi', params] as const,
    dangKy: (lopId: string) => ['lop-nhom', 'dang-ky', lopId] as const,
    dangKyBuoi: (buoiId: string) => ['lop-nhom', 'dang-ky-buoi', buoiId] as const,
    hoiVien: (params: object) => ['lop-nhom', 'hoi-vien', params] as const,
  },
  baoCaoNgay: {
    all: ['bao-cao-ngay'] as const,
    xem: (params: object) => ['bao-cao-ngay', 'xem', params] as const,
  },
  tongQuan: {
    /* Mọi sự kiện nghiệp vụ đều invalidate nhánh này → dashboard tự làm mới.
       Các khoá con nằm dưới cùng tiền tố nên `all` quét hết. */
    all: ['tong-quan'] as const,
    xem: (params: object) => ['tong-quan', 'xem', params] as const,
    /** Operations / Sales tabs (bug log rows 42/43). */
    roleReport: (kind: string, params: object) => ['tong-quan', 'role-report', kind, params] as const,
  },
} as const;

/** Nhánh khoá cần invalidate khi mỗi sự kiện nghiệp vụ xảy ra. Mở rộng khi dựng
    từng màn. */
export const AFFECTED_BY = {
  // Sửa khách hàng đụng tới hội viên: hồ sơ hội viên hiển thị tên/SĐT của khách.
  khachHangThayDoi: [keys.khachHang.all, keys.hoiVien.all, keys.tongQuan.all],
  hoiVienThayDoi: [keys.hoiVien.all, keys.khachHang.all, keys.tongQuan.all],
  /* Đổi chức vụ / vị trí đổi luôn danh sách Sale/HLV của màn Lead. */
  nhanVienThayDoi: [keys.nhanVien.all, keys.nhanSu.all, keys.tongQuan.all, keys.lead.danhMucAll, keys.lead.all],
  /* Đổi tài khoản KHÔNG đụng dữ liệu nghiệp vụ nào — không quét tongQuan. Nhưng
     có đụng nhánh Nhân viên: bảng nhân viên hiện ai đã có lối vào, và một tài
     khoản vừa cấp làm câu trả lời đó đổi. */
  taiKhoanThayDoi: [keys.taiKhoan.all, keys.nhanVien.all],
  /* Bộ phận đổi: ô chọn bộ phận (danh mục) + nhãn bộ phận trên danh bạ. */
  boPhanThayDoi: [keys.nhanVien.danhMuc, keys.nhanVien.all],
  /* Đơn nghỉ, công bù, lương, phiếu lương, Pro Skill, cài đặt HR. */
  nhanSuThayDoi: [keys.nhanSu.all, keys.nhanVien.all, keys.my.all],
  // Đổi giá đụng tới cả khuyến mãi: cảnh báo "phá giá sàn" tính từ giá sản phẩm
  sanPhamThayDoi: [keys.sanPham.all, keys.khuyenMai.all, keys.tongQuan.all],
  khuyenMaiThayDoi: [keys.khuyenMai.all, keys.tongQuan.all],
  /* Voucher không đụng giá niêm yết nên không quét nhánh sản phẩm; tiêu một mã
     chỉ đổi số lượt của chính nhánh voucher. */
  voucherThayDoi: [keys.voucher.all],
  datLichThayDoi: [keys.datLich.all, keys.tongQuan.all],
  /* Bán hàng đụng tới nhánh sản phẩm: cột doanh số 30 ngày và thẻ "chưa bán
     được cái nào" của màn Sản phẩm tính từ chính hợp đồng và giao dịch quầy. */
  banHopDong: [keys.hopDong.all, keys.hoiVien.all, keys.congNo.all, keys.sanPham.all, keys.tongQuan.all, keys.duyetGiam.all,
    keys.phieuThu.all, keys.baoCaoNgay.all],
  leadThayDoi: [keys.lead.all, keys.tongQuan.all],
  /* Thu đủ đơn phí mở khoá thay đổi gói (tạm khoá tự bắt đầu, yêu cầu áp dụng được — ORD-06). */
  donPhiThayDoi: [keys.donPhi.all, keys.congNo.all, keys.hoiVien.all, keys.tongQuan.all],
  /* Quét tái tục tạo Lead / việc nhắc. */
  taiTucQuet: [keys.taiTuc.all, keys.lead.all, keys.thongBao.all],
  thongBaoThayDoi: [keys.thongBao.all],
  /* Vào cửa / từ chối / ngoại lệ: hồ sơ vào cửa, lượt hôm nay, khối "vào cửa" của Tổng quan; vé
     trải nghiệm bị trừ buổi (màn Lead) và lịch PT chuyển "Khách đã vào" (màn Lịch PT). */
  vaoCua: [keys.checkIn.all, keys.tongQuan.all, keys.lead.all, keys.lichPt.all],
  /* Máy khuôn mặt: ghép người / xử lý lại tạo lượt vào (Check-in, Tổng quan) và phiên chấm công. */
  khuonMatThayDoi: [keys.thietBiKhuonMat.all, keys.checkIn.all, keys.tongQuan.all, keys.thongBao.all],
  /* A punch changes the shift monitor and the punch list. */
  attendancePunched: [keys.attendance.all, keys.my.all],
  /* Saving / submitting the log or changing a task refreshes the log, the plan and the Mobile home. */
  workLogChanged: [keys.workLog.all],
  /* Đặt chỉ tiêu chỉ đổi số hiệu suất (nằm dưới tiền tố 'lead'). */
  chiTieuThayDoi: [keys.lead.all],
  /* Sửa danh mục nguồn đổi cả ô chọn nguồn của form thêm lead ('lead-danh-muc')
     và nhãn nguồn trên danh sách / báo cáo. */
  nguonThayDoi: [keys.lead.nguon, keys.lead.danhMucAll, keys.lead.all],
  /* Chốt lead gắn hợp đồng và sinh hội viên (đổ về MBS). */
  leadChot: [keys.lead.all, keys.hoiVien.all, keys.hopDong.all, keys.tongQuan.all],
  /* Tạo / sửa / tạm ngưng / xoá doanh nghiệp. */
  tenantThayDoi: [keys.quanTriTenant.all],
  banVeQuay: [keys.banHangQuay.all, keys.congNo.all, keys.sanPham.all, keys.tongQuan.all],
  /* Yêu cầu hoàn đổi trạng thái / được chi: phiếu chi vào ca (tiền mặt kỳ vọng), công nợ
     (hoàn thu nhầm làm tăng còn phải trả) và danh sách phiếu trên hợp đồng. */
  hoanTienThayDoi: [keys.tien.all, keys.congNo.all, keys.banHangQuay.all, keys.hopDong.all, keys.tongQuan.all, keys.thongBao.all],
  /* Lập / sửa / huỷ / in phiếu thu: hợp đồng (đã thu, trạng thái), công nợ, ca thu ngân (tiền mặt kỳ vọng),
     đối soát tháng, báo cáo ngày; in lại / huỷ sinh cảnh báo cho Quản lý CLB. */
  phieuThuThayDoi: [keys.phieuThu.all, keys.doiSoatThang.all, keys.hopDong.all, keys.congNo.all, keys.tien.all,
    keys.banHangQuay.all, keys.hoiVien.all, keys.baoCaoNgay.all, keys.tongQuan.all, keys.thongBao.all, keys.lead.all],
  doiSoatThangThayDoi: [keys.doiSoatThang.all, keys.phieuThu.all, keys.thongBao.all],
  lopNhomThayDoi: [keys.lopNhom.all, keys.baoCaoNgay.all],
} as const;

export type DomainEvent = keyof typeof AFFECTED_BY;

/** Invalidate mọi nhánh mà sự kiện `event` ảnh hưởng. Gọi trong `onSuccess` của
    hook mutation. */
export function invalidateAffected(qc: QueryClient, event: DomainEvent): Promise<unknown> {
  return Promise.all(
    AFFECTED_BY[event].map((queryKey) => qc.invalidateQueries({ queryKey })),
  );
}
