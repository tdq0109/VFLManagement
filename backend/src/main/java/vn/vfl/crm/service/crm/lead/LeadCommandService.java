package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.customer.HoSoKhachService;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.booking.Booking;
import vn.vfl.crm.entity.booking.BookingEvent;
import vn.vfl.crm.entity.booking.ConsultationAppointment;
import vn.vfl.crm.entity.booking.Session;
import vn.vfl.crm.entity.booking.SessionStaff;
import vn.vfl.crm.entity.booking.TrialOutcome;
import vn.vfl.crm.service.trial.TrialPassService;
import vn.vfl.crm.entity.customer.ClubVisit;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.CustomerBranch;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.customer.LeadActivity;
import vn.vfl.crm.entity.customer.LeadOwnerHistory;
import vn.vfl.crm.entity.customer.LeadSource;
import vn.vfl.crm.entity.customer.LeadStageHistory;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.customer.SourceDetail;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.sales.contract.ContractPaymentConfirmationService;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vn.vfl.crm.service.crm.lead.LeadFlow.AUTO_REASON;
import static vn.vfl.crm.service.crm.lead.LeadFlow.chuyenDuoc;
import static vn.vfl.crm.service.crm.lead.LeadFlow.dangMo;
import static vn.vfl.crm.service.crm.lead.LeadFlow.iso;
import static vn.vfl.crm.service.crm.lead.LeadFlow.now;
import static vn.vfl.crm.service.crm.lead.LeadFlow.trimToNull;

/**
 * Các lệnh ghi của màn Khách tiềm năng (POST/PUT /api/v1/lead/...).
 *
 * Mỗi lệnh chạy trong một transaction: đổi stage luôn đi kèm bằng chứng
 * (lịch hẹn, lượt đến, buổi tập thử, hợp đồng) và dòng lead_stage_history.
 * Hành vi và thông điệp lỗi bám theo bộ giả lập {@code features/lead/mockApi.ts}.
 *
 * Lead LUÔN thuộc một CLB. Phạm vi quyền của màn này là phạm vi CLB, nên một lead
 * không CLB sẽ không có câu trả lời cho "ai được thấy nó" — xem D-INT-02. Các bước
 * diễn ra tại CLB (hẹn tư vấn, đến CLB, tập thử) ghi CLB vào bản ghi bằng chứng;
 * chốt hợp đồng có thể chuyển lead sang CLB của hợp đồng.
 */
@Service
public class LeadCommandService {

    static final String WRITE = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('LEAD_CREATE')";
    static final String ASSIGN = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('LEAD_ASSIGN')";
    /** CRM-10 cần LEAD_WORK (SRS 8.2); giữ LEAD_CREATE như mọi lệnh ghi khác của màn trong lúc chuyển mã. */
    static final String CHUYEN_GIAI_DOAN = WRITE + " or hasAuthority('" + MaQuyenSrs.LEAD_WORK + "')";

    private static final Set<String> NHAN_VIEN_DANG_LAM = Set.of("active", "on_leave");
    private static final String MSG_SDT_SAI = "SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.";
    private static final String MSG_CAN_LIEN_HE = "Cần SĐT hoặc Facebook để liên hệ được.";
    private static final String MSG_KHONG_HOP_LE = "Thông tin chưa hợp lệ.";
    private static final int THOI_LUONG_TAP_THU_PHUT = 60;
    /** RV-Q26: lead của khách đang là hội viên. */
    static final String LOAI_BAN_THEM = "upsell";
    /** Lead mở trùng khách + CLB + loại nhu cầu (SRS 6.4). */
    static final String MA_LEAD_TRUNG = "DUPLICATE_OPEN_LEAD";

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;
    private final LeadQueryService query;
    private final LeadEventLog events;
    private final LeadDanhMucHoSo danhMucHoSo;
    private final LeadLichSu lichSu;
    private final LeadHoSoMoRong hoSoMoRong;
    private final ContractPaymentConfirmationService contractPaymentConfirmationService;
    private final HoSoKhachService hoSoKhach;
    private final TrialPassService trialPasses;

    /* Luật F0 / FA (khách tiềm năng theo lead, hội viên theo chu kỳ 3 tháng). Field injection để không đổi
       constructor đang dùng. */
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.lichpt.TapThuF0Fa f0Fa;

    @org.springframework.beans.factory.annotation.Autowired
    private ParqGate parqGate;

    /** S-27B: tells a Sale or PT that a lead was assigned to them. Field injection keeps the constructor stable. */
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.thongbao.ThongBaoGhi thongBao;

    public LeadCommandService(LeadActorResolver actors, LeadQueryService query, LeadEventLog events,
                              LeadDanhMucHoSo danhMucHoSo, LeadLichSu lichSu,
                              LeadHoSoMoRong hoSoMoRong,
                              ContractPaymentConfirmationService contractPaymentConfirmationService,
                              HoSoKhachService hoSoKhach,
                              TrialPassService trialPasses) {
        this.hoSoKhach = hoSoKhach;
        this.actors = actors;
        this.query = query;
        this.events = events;
        this.danhMucHoSo = danhMucHoSo;
        this.lichSu = lichSu;
        this.hoSoMoRong = hoSoMoRong;
        this.contractPaymentConfirmationService = contractPaymentConfirmationService;
        this.trialPasses = trialPasses;
    }

    /* ════════════════════════ Tạo lead & hồ sơ ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet create(LeadCommands.TaoLead in) {
        LeadActorResolver.Actor actor = actors.current();
        String hoTen = trimToNull(in.hoTen());
        String sdt = LeadFlow.chuanHoaSdt(in.soDienThoai());
        String fb = trimToNull(in.facebookUrl());
        String psid = trimToNull(in.facebookPsid());
        Long khachHangId = LeadFlow.parseIdOrNull(in.khachHangId());

        ProblemException.Errors errors = new ProblemException.Errors();
        if (hoTen == null && khachHangId == null) errors.add("hoTen", "Nhập họ tên khách.");
        if (!LeadFlow.sdtHopLe(sdt)) errors.add("soDienThoai", MSG_SDT_SAI);
        if (khachHangId == null && sdt == null && fb == null && psid == null) {
            errors.add("soDienThoai", MSG_CAN_LIEN_HE);
        }
        if (trimToNull(in.nguonId()) == null) errors.add("nguonId", "Chọn nguồn khách.");
        /* CLB là BẮT BUỘC, không chỉ với khách walk-in.

           `leads.branch_id` NOT NULL trong schema, và quan trọng hơn: phạm vi quyền của
           màn Lead là phạm vi CLB. Một lead không CLB không trả lời được câu "ai được
           thấy nó" — LeadActorResolver của nhánh tdq0109 trả lời bằng "cả tenant", tức là
           tự cấp một quyền chưa ai duyệt. Chặn ở đây cho tới khi có quyết định nghiệp vụ
           rõ ràng (xem D-INT-02 trong decision log). */
        if (trimToNull(in.locationId()) == null) {
            errors.add("locationId", "Chọn CLB phụ trách lead.");
        }
        if (hoTen != null && hoTen.length() > 150) errors.add("hoTen", "Họ tên tối đa 150 ký tự.");
        if (fb != null && fb.length() > 500) errors.add("facebookUrl", "Link Facebook quá dài.");
        if (psid != null && psid.length() > 100) errors.add("facebookPsid", "PSID quá dài.");
        String email = trimToNull(in.email()) == null ? null : in.email().trim().toLowerCase(Locale.ROOT);
        if (email != null && (email.length() > 254 || !EMAIL.matcher(email).matches())) {
            errors.add("email", "Email chưa đúng định dạng.");
        }
        if (in.nganSachThang() != null && (in.nganSachThang() < 0 || in.nganSachThang() > NGAN_SACH_TOI_DA)) {
            errors.add("nganSachThang", "Ngân sách không hợp lệ.");
        }
        errors.throwIfAny(MSG_KHONG_HOP_LE);
        // Quan tâm / Mục tiêu: mã phải có trong danh mục (lỗi gắn đúng ô) — kiểm trước khi ghi gì.
        List<String> quanTam = danhMucHoSo.kiemMa(in.quanTam(), danhMucHoSo.quanTam(actor.tenantId()), List.of(), "quanTam");
        List<String> mucTieu = danhMucHoSo.kiemMa(in.mucTieu(), danhMucHoSo.mucTieu(actor.tenantId()), List.of(), "mucTieu");
        Long nganSach = in.nganSachThang() == null || in.nganSachThang() == 0 ? null : in.nganSachThang();

        Branch branch = branch(actor, in.locationId());
        LeadSource source = source(actor, in.nguonId());
        SourceDetail detail = sourceDetail(actor, in.nguonChiTietId(), source);
        ServiceType dichVu = serviceType(actor, in.dichVuQuanTamId());
        Employee sale = trimToNull(in.saleId()) == null ? null
                : employee(actor, in.saleId(), "saleId", "Sale không hợp lệ.");

        /* Đặt cờ `app.skip_auto_lead` cho transaction này. Nhánh tdq0109 mô tả một trigger
           `customers_auto_lead` đọc cờ đó, nhưng KHÔNG có migration nào tạo trigger ấy —
           đã tìm trong toàn bộ db/migration. Giữ dòng set_config vì nó vô hại và là hợp
           đồng sẵn sàng nếu trigger được thêm sau; KHÔNG dựa vào nó để bảo đảm tính đúng. */
        em.createNativeQuery("select set_config('app.skip_auto_lead', 'on', true)").getSingleResult();

        Customer khach;
        boolean nguoiKhacDaXacNhan = false;
        if (khachHangId != null) {
            khach = em.find(Customer.class, khachHangId);
            if (khach == null || !khach.getTenant().getId().equals(actor.tenantId()) || khach.getArchivedAt() != null) {
                throw ProblemException.notFound("Không tìm thấy khách.");
            }
            /* "Đúng người này": chỉ còn kiểm PSID (unique). SĐT trùng hồ sơ khác không chặn —
               người tạo đã chọn chính hồ sơ này. */
            kiemTraTrungKhach(actor, null, psid, khach.getId());
            if (khach.getPhone() == null) khach.setPhone(sdt);
            if (khach.getFacebookUrl() == null) khach.setFacebookUrl(fb);
            if (khach.getFacebookPsid() == null) khach.setFacebookPsid(psid);
            // Như SĐT: khách cũ đã có email thì giữ (đổi email đang có phải qua Sửa hồ sơ, kèm lý do — SYS-06).
            if (khach.getEmail() == null) khach.setEmail(email);
        } else {
            /* SYS-01: SĐT trùng chỉ cảnh báo — người tạo chọn "người khác" kèm lý do thì tạo
               hồ sơ mới; chưa chọn → 409 DUPLICATE_PHONE_WARNING. PSID vẫn là khoá duy nhất. */
            nguoiKhacDaXacNhan = hoSoKhach.yeuCauXacNhanTrung(actor.tenantId(), sdt, null,
                    Boolean.TRUE.equals(in.nguoiKhac()), in.lyDoNguoiKhac(), "soDienThoai", "lyDoNguoiKhac");
            kiemTraTrungKhach(actor, null, psid, null);
            khach = Customer.builder()
                    .tenant(actor.tenant())
                    .fullName(hoTen)
                    .phone(sdt)
                    .facebookUrl(fb)
                    .facebookPsid(psid)
                    .email(email)
                    .source(source)
                    .sourceDetail(detail)
                    .build();
            em.persist(khach);
        }
        em.flush();

        /* SRS 6.4 / RV-Q19: được nhiều lead mở nếu khác CLB hoặc khác loại nhu cầu. */
        Lead dangMoCu = query.findOpenLead(actor.tenantId(), khach.getId(), branch.getId(),
                dichVu == null ? null : dichVu.getId());
        if (dangMoCu != null) {
            throw new ProblemException(409, "Khách " + khach.getCustomerCode() + " đang có lead mở cùng nhu cầu ("
                    + dangMoCu.getStage() + ") " + noiCua(dangMoCu) + ".", null, MA_LEAD_TRUNG);
        }
        ensureCustomerBranch(actor, khach, branch);

        Lead lead = Lead.builder()
                .tenant(actor.tenant())
                .customer(khach)
                .branch(branch)
                .source(source)
                .sourceDetail(detail)
                .interestedService(dichVu)
                .needNote(trimToNull(in.nhuCau()))
                .interests(danhMucHoSo.ghi(quanTam))
                .goals(danhMucHoSo.ghi(mucTieu))
                .monthlyBudget(nganSach == null ? null : java.math.BigDecimal.valueOf(nganSach))
                .stage("new")
                /* RV-Q26: khách đang là hội viên mua thêm → "Bán thêm". 'renewal' chỉ dành cho lead
                   gia hạn sinh từ gói (có source_membership_id, ck_v2_lead_source). */
                .opportunityType(laHoiVien(actor, khach.getId()) ? LOAI_BAN_THEM : "new_sale")
                .build();
        em.persist(lead);
        em.flush();
        ghiStage(actor, lead, null, "new", "Nguồn: " + source.getName(), null, null);
        // Hồ sơ mở rộng nhập ngay lúc tiếp nhận: cùng transaction, cùng kiểm tra với Sửa hồ sơ.
        if (in.hoSoMoRong() != null) apHoSoMoRong(khach, in.hoSoMoRong());
        if (nguoiKhacDaXacNhan) {
            events.write(actor, lead, "ho-so", "lead.sk.trungSdtNguoiKhac", null, in.lyDoNguoiKhac().trim());
        }

        /* Người chỉ thấy lead của mình (LEAD_VIEW_ASSIGNED) mà tạo lead không giao cho ai thì
           lead tự giao cho chính họ — nếu không, họ tạo xong là mất dấu lead vừa tạo. */
        if (sale == null && actor.employee() != null && !actor.xemCaClb(branch.getId())) {
            sale = actor.employee();
        }
        if (sale != null) {
            giaoCho(actor, lead, sale, null);
        }
        if (Boolean.TRUE.equals(in.walkIn())) {
            ClubVisit visit = ClubVisit.builder()
                    .tenant(actor.tenant())
                    .customer(khach)
                    .branch(branch)
                    .lead(lead)
                    .source(source)
                    .sourceDetail(detail)
                    .arrivedAt(now())
                    .receptionEmployee(actor.employee())
                    .saleEmployee(sale)
                    .createdBy(actor.user())
                    .build();
            em.persist(visit);
            events.write(actor, lead, "den-clb", "lead.sk.walkIn", null, null);
        }
        // SRS 6.4: giao sale là Mới → Đã giao; khách tự đến thì tiếp tới Đã đến CLB.
        if (sale != null) doiStage(actor, lead, LeadFlow.ASSIGNED, null);
        if (Boolean.TRUE.equals(in.walkIn())) tienToi(actor, lead, LeadFlow.VISITED);
        return xong(actor, lead);
    }

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet capNhatHoSo(String id, LeadCommands.HoSo in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        Customer khach = lead.getCustomer();

        String hoTen = trimToNull(in.hoTen());
        String sdt = LeadFlow.chuanHoaSdt(in.soDienThoai());
        String fb = trimToNull(in.facebookUrl());
        String email = trimToNull(in.email()) == null ? null : in.email().trim().toLowerCase(Locale.ROOT);

        ProblemException.Errors errors = new ProblemException.Errors();
        if (hoTen == null) errors.add("hoTen", "Nhập họ tên khách.");
        if (hoTen != null && hoTen.length() > 150) errors.add("hoTen", "Họ tên tối đa 150 ký tự.");
        if (!LeadFlow.sdtHopLe(sdt)) {
            errors.add("soDienThoai", MSG_SDT_SAI);
        } else if (sdt == null && fb == null && khach.getFacebookPsid() == null) {
            errors.add("soDienThoai", MSG_CAN_LIEN_HE);
        }
        if (fb != null && fb.length() > 500) errors.add("facebookUrl", "Link Facebook quá dài.");
        if (email != null && (email.length() > 254 || !EMAIL.matcher(email).matches())) {
            errors.add("email", "Email chưa đúng định dạng.");
        }
        /* Address: null = keep (older clients do not send it), blank = clear. */
        String diaChi = in.diaChi() == null ? khach.getAddress() : trimToNull(in.diaChi());
        if (diaChi != null && diaChi.length() > 500) errors.add("diaChi", "Địa chỉ tối đa 500 ký tự.");
        if (in.nganSachThang() != null && (in.nganSachThang() < 0 || in.nganSachThang() > NGAN_SACH_TOI_DA)) {
            errors.add("nganSachThang", "Ngân sách không hợp lệ.");
        }
        errors.throwIfAny(MSG_KHONG_HOP_LE);
        kiemTraTrungKhach(actor, sdt, null, khach.getId());
        /* SYS-06: đổi SĐT / email đang có cần lý do; họ tên khoá sau hợp đồng ký. */
        Map<String, Object[]> dinhDanh = new LinkedHashMap<>();
        dinhDanh.put("SĐT", new Object[]{khach.getPhone(), sdt});
        dinhDanh.put("email", new Object[]{khach.getEmail() == null ? null : khach.getEmail().toLowerCase(Locale.ROOT), email});
        dinhDanh.put("địa chỉ", new Object[]{khach.getAddress(), diaChi});
        HoSoKhachService.kiemTraLyDo(dinhDanh, in.lyDoSua(), "lyDoSua");
        String tenCu = khach.getFullName();
        HoSoKhachService.DoiTen doiTen = hoSoKhach.doiHoTen(khach, hoTen, in.lyDoSua(), "lyDoSua");

        // Quan tâm / Mục tiêu: null = giữ nguyên; mã phải có trong danh mục.
        List<LeadViews.MucDanhMuc> dmQuanTam = danhMucHoSo.quanTam(actor.tenantId());
        List<LeadViews.MucDanhMuc> dmMucTieu = danhMucHoSo.mucTieu(actor.tenantId());
        List<String> quanTamCu = danhMucHoSo.doc(lead.getInterests());
        List<String> mucTieuCu = danhMucHoSo.doc(lead.getGoals());
        List<String> quanTam = danhMucHoSo.kiemMa(in.quanTam(), dmQuanTam, quanTamCu, "quanTam");
        List<String> mucTieu = danhMucHoSo.kiemMa(in.mucTieu(), dmMucTieu, mucTieuCu, "mucTieu");
        Long nganSach = in.nganSachThang() == null || in.nganSachThang() == 0 ? null : in.nganSachThang();

        LeadSource nguon = trimToNull(in.nguonId()) != null ? source(actor, in.nguonId()) : lead.getSource();
        SourceDetail nguonChiTiet = sourceDetail(actor, in.nguonChiTietId(), nguon);
        ServiceType dichVu = serviceType(actor, in.dichVuQuanTamId());
        // CLB chỉ đổi khi lead chưa chốt — sau khi chốt, CLB là CLB của hợp đồng.
        boolean doiClb = !"won".equals(lead.getStage());
        Branch clb = !doiClb ? lead.getBranch()
                : trimToNull(in.locationId()) == null ? null : branch(actor, in.locationId());
        String ghiChuKhach = trimToNull(in.ghiChuKhach());

        // Lịch sử: so giá trị đọc được trước khi ghi.
        Map<String, String[]> doi = new LinkedHashMap<>();
        LeadLichSu.so(doi, "hoTen", tenCu, khach.getFullName());
        LeadLichSu.so(doi, "soDienThoai", khach.getPhone(), sdt);
        LeadLichSu.so(doi, "email", khach.getEmail(), email);
        LeadLichSu.so(doi, "facebookUrl", khach.getFacebookUrl(), fb);
        LeadLichSu.so(doi, "diaChi", khach.getAddress(), diaChi);
        String[] doiCccd = hoSoKhach.ganCccd(khach, in.cccd(), in.lyDoSua(), "cccd", "lyDoSua");
        if (doiCccd != null) doi.put("cccd", doiCccd);
        String[] doiNgayCap = hoSoKhach.ganNgayCapCccd(khach, in.ngayCapCccd(), "ngayCapCccd");
        if (doiNgayCap != null) doi.put("ngayCapCccd", doiNgayCap);
        LeadLichSu.so(doi, "clb", tenClbHoacNull(lead.getBranch()), tenClbHoacNull(clb));
        LeadLichSu.so(doi, "quanTam", danhMucHoSo.tenCua(quanTamCu, dmQuanTam), danhMucHoSo.tenCua(quanTam, dmQuanTam));
        LeadLichSu.so(doi, "mucTieu", danhMucHoSo.tenCua(mucTieuCu, dmMucTieu), danhMucHoSo.tenCua(mucTieu, dmMucTieu));
        LeadLichSu.so(doi, "nganSachThang", tien(lead.getMonthlyBudget()), tien(nganSach == null ? null : java.math.BigDecimal.valueOf(nganSach)));
        LeadLichSu.so(doi, "nhuCau", lead.getNeedNote(), trimToNull(in.nhuCau()));
        if (ghiChuKhach != null) LeadLichSu.so(doi, "ghiChuKhach", khach.getNotes(), ghiChuKhach);
        LeadLichSu.so(doi, "dichVuQuanTam",
                lead.getInterestedService() == null ? null : lead.getInterestedService().getName(),
                dichVu == null ? null : dichVu.getName());
        LeadLichSu.so(doi, "nguon", lead.getSource() == null ? null : lead.getSource().getName(),
                nguon == null ? null : nguon.getName());
        LeadLichSu.so(doi, "nguonChiTiet", lead.getSourceDetail() == null ? null : lead.getSourceDetail().getName(),
                nguonChiTiet == null ? null : nguonChiTiet.getName());

        boolean coSoTruoc = khach.getPhone() != null && !khach.getPhone().isBlank();
        // Họ tên đã được doiHoTen ghi (hoặc gửi đi chờ duyệt) ở trên.
        khach.setPhone(sdt);
        khach.setEmail(email);
        khach.setFacebookUrl(fb);
        khach.setAddress(diaChi);
        // Ghi chú khách: bỏ trống = giữ nguyên. Ghi chú này còn do nguồn khác
        // ghi (tool đổ khách, màn Khách hàng) nên form Lead không xoá nó.
        if (ghiChuKhach != null) khach.setNotes(ghiChuKhach);

        lead.setNeedNote(trimToNull(in.nhuCau()));
        lead.setInterestedService(dichVu);
        lead.setSource(nguon);
        lead.setSourceDetail(nguonChiTiet);
        lead.setInterests(danhMucHoSo.ghi(quanTam));
        lead.setGoals(danhMucHoSo.ghi(mucTieu));
        lead.setMonthlyBudget(nganSach == null ? null : java.math.BigDecimal.valueOf(nganSach));
        if (doiClb && !Objects.equals(idCua(lead.getBranch()), idCua(clb))) {
            lead.setBranch(clb);
            if (clb != null) ensureCustomerBranch(actor, khach, clb);
        }
        // Hồ sơ mở rộng lưu cùng lần bấm "Lưu hồ sơ": chung transaction, chung một
        // dòng lịch sử. Lỗi ô nào (400) gắn đúng khoá ô đó.
        if (in.hoSoMoRong() != null) doi.putAll(apHoSoMoRong(khach, in.hoSoMoRong()));
        if (doiTen == HoSoKhachService.DoiTen.CHO_DUYET) {
            events.write(actor, lead, "ho-so", "lead.sk.yeuCauDoiTen",
                    Map.<String, Object>of("ten", trimToNull(in.hoTen())), in.lyDoSua().trim());
        }
        lead.setUpdatedAt(now());

        if (!doi.isEmpty()) {
            lichSu.ghi(actor, lead, "lead.hoSo", doi);
            events.write(actor, lead, "ho-so",
                    !coSoTruoc && sdt != null ? "lead.sk.boSungSo" : "lead.sk.suaHoSo", null, null);
        }
        return xong(actor, lead);
    }

    /**
     * Ghi hồ sơ mở rộng (chỉ ô gửi lên) — dùng chung cho Tạo lead và Sửa hồ sơ. Lỗi ô nào (400) gắn
     * đúng khoá ô đó. Trả các ô đổi (cho lịch sử).
     */
    private Map<String, String[]> apHoSoMoRong(Customer khach, LeadCommands.HoSoMoRong hs) {
        Map<String, String[]> doi = hoSoMoRong.ap(khach, hs.giaTri(), hs.khongApDung());
        hoSoKhach.closeGuardianReminders(khach);
        /* SYS-07: ô "Đồng ý xử lý dữ liệu" của hồ sơ mở rộng cũng là một lần ghi nhận đồng ý. */
        Map<String, Object> giaTri = hs.giaTri();
        if (giaTri != null && giaTri.containsKey("dongYDuLieu")) {
            Object v = giaTri.get("dongYDuLieu");
            boolean co = Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v));
            hoSoKhach.ghiDongY(khach, vn.vfl.crm.entity.customer.CustomerConsent.DU_LIEU, co,
                    "Lưu và dùng thông tin để tư vấn, chăm sóc", null, "lead");
        }
        return doi;
    }

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    /** Chặn số vô lý (lỗi gõ), không phải luật nghiệp vụ: 100 tỷ / tháng. */
    private static final long NGAN_SACH_TOI_DA = 100_000_000_000L;

    private static String tenClbHoacNull(Branch b) {
        return b == null ? null : b.getName();
    }

    private static Long idCua(Branch b) {
        return b == null ? null : b.getId();
    }

    private static String tien(java.math.BigDecimal v) {
        return v == null ? null : String.format(Locale.forLanguageTag("vi-VN"), "%,d đ", v.longValue());
    }

    /* ════════════════════════ Giao sale & hoạt động ════════════════════════ */

    @Transactional
    @PreAuthorize(ASSIGN)
    public void giaoSale(LeadCommands.GiaoSale in) {
        LeadActorResolver.Actor actor = actors.current();
        Employee sale = employee(actor, in.saleId(), "saleId", "Chọn sale.");
        if (in.leadIds() == null || in.leadIds().isEmpty()) {
            throw ProblemException.badRequest("Chưa chọn lead nào.");
        }
        String lyDo = trimToNull(in.lyDo());
        for (String leadId : in.leadIds()) {
            Lead lead = khoaLead(actor, leadId);
            if (!dangMo(lead.getStage())) continue;
            if (!giaoCho(actor, lead, sale, lyDo)) continue;
            // Giao lần đầu: Mới → Đã giao. Giao lại giữ nguyên giai đoạn (CRM-02).
            if (LeadFlow.NEW.equals(lead.getStage())) doiStage(actor, lead, LeadFlow.ASSIGNED, null);
            lead.setUpdatedAt(now());
        }
        em.flush();
    }

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet ghiHoatDong(String id, LeadCommands.HoatDong in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);

        String loai = trimToNull(in.loai());
        String ketQua = trimToNull(in.ketQua());
        String ghiChu = trimToNull(in.ghiChu());
        if (loai == null || !LeadFlow.LOAI_HOAT_DONG.contains(loai)) {
            throw ProblemException.field(400, "Loại hoạt động không hợp lệ.", "loai", "Chọn loại hoạt động.");
        }
        if (ketQua != null && !LeadFlow.KET_QUA_HOAT_DONG.contains(ketQua)) {
            throw ProblemException.field(400, "Kết quả không hợp lệ.", "ketQua", "Kết quả không hợp lệ.");
        }
        if (ghiChu == null) {
            throw ProblemException.field(400, "Nhập nội dung.", "ghiChu", "Nhập nội dung trao đổi.");
        }
        OffsetDateTime henLai = LeadFlow.parseTime(in.henLaiLuc(), "henLaiLuc", LeadFlow.zone(lead.getBranch()));
        OffsetDateTime luc = now();
        if (henLai != null && !henLai.isAfter(luc)) {
            throw ProblemException.field(400, "Giờ hẹn gọi lại đã qua.", "henLaiLuc", "Chọn thời điểm trong tương lai.");
        }

        /* CRM-04 / BR-40 (RV-T02): Lead chưa đóng thì sau mỗi lần liên hệ phải có việc tiếp theo (hẹn gọi
           lại có hạn) hoặc lịch hẹn tư vấn chưa diễn ra. Ghi chú nội bộ không phải lần liên hệ. "Sai số" và
           "Từ chối" dẫn tới đóng Lead nên không đòi việc tiếp theo. */
        boolean lienHe = !"note".equals(loai);
        boolean dongLead = "wrong_number".equals(ketQua) || "rejected".equals(ketQua);
        if (lienHe && !dongLead && henLai == null && !"won".equals(lead.getStage()) && !"lost".equals(lead.getStage())) {
            Long lichHen = em.createQuery("select count(a) from ConsultationAppointment a where a.lead.id = :l "
                            + "and a.status = 'scheduled' and a.startsAt > :now", Long.class)
                    .setParameter("l", lead.getId()).setParameter("now", luc).getSingleResult();
            if (lichHen == 0) {
                throw new ProblemException(400, "Ghi việc tiếp theo: hẹn gọi lại hoặc đặt lịch hẹn tư vấn.",
                        java.util.Map.of("henLaiLuc", java.util.List.of("Chọn thời điểm liên hệ lại.")),
                        "NEXT_ACTION_REQUIRED");
            }
        }

        LeadActivity act = LeadActivity.builder()
                .tenant(actor.tenant())
                .lead(lead)
                .customer(lead.getCustomer())
                .branch(lead.getBranch())
                .employee(actor.employee())
                .activityType(loai)
                .outcome(ketQua)
                .notes(ghiChu)
                .status("completed")
                .completedAt(luc)
                .build();
        em.persist(act);

        if (henLai != null) lead.setNextFollowUpAt(henLai);
        if ("wrong_number".equals(ketQua)) lead.setNextFollowUpAt(null);

        // CRM-04: ghi nhận liên hệ đưa Mới / Đã giao sang Đang liên hệ. Ghi chú nội bộ không tính.
        if (!"note".equals(loai) && LeadFlow.laSau(lead.getStage(), LeadFlow.CONTACTED)) {
            if (lead.getAssignedSale() == null && actor.employee() != null) {
                giaoCho(actor, lead, actor.employee(), null);
            }
            doiStage(actor, lead, LeadFlow.CONTACTED, null);
        }
        lead.setUpdatedAt(luc);
        return xong(actor, lead);
    }

    /* ════════════════════════ Lịch hẹn tư vấn ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet datLichHen(String id, LeadCommands.LichHen in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);

        Branch clb = clbThaoTac(actor, lead, in.locationId());
        OffsetDateTime batDau = LeadFlow.parseTime(in.batDau(), "batDau", LeadFlow.zone(clb));
        int thoiLuong = in.thoiLuongPhut() == null ? 60 : in.thoiLuongPhut();
        ProblemException.Errors errors = new ProblemException.Errors();
        if (batDau == null) errors.add("batDau", "Chọn giờ hẹn.");
        else if (batDau.isBefore(now().minusMinutes(5))) errors.add("batDau", "Giờ hẹn đã qua.");
        if (thoiLuong < 5 || thoiLuong > 480) errors.add("thoiLuongPhut", "Thời lượng từ 5 đến 480 phút.");
        Employee nv = null;
        try {
            nv = employee(actor, in.nhanVienId(), "nhanVienId", "Chọn nhân viên tư vấn.");
        } catch (ProblemException e) {
            errors.add("nhanVienId", "Chọn nhân viên tư vấn.");
        }
        errors.throwIfAny("Lịch hẹn chưa hợp lệ.");

        // Lịch cũ còn chờ thì huỷ, giữ làm lịch sử.
        for (ConsultationAppointment cu : em.createQuery("select a from ConsultationAppointment a "
                        + "where a.lead.id = :l and a.status = 'scheduled'", ConsultationAppointment.class)
                .setParameter("l", lead.getId()).getResultList()) {
            cu.setStatus("cancelled");
            cu.setCancellationReason("Đặt lịch hẹn mới");
        }

        String ghiChu = trimToNull(in.ghiChu());
        ConsultationAppointment appt = ConsultationAppointment.builder()
                .tenant(actor.tenant())
                .customer(lead.getCustomer())
                .branch(clb)
                .employee(nv)
                .lead(lead)
                .startsAt(batDau)
                .endsAt(batDau.plusMinutes(thoiLuong))
                .status("scheduled")
                .outcome(ghiChu)
                .createdBy(actor.user())
                .idempotencyKey(UUID.randomUUID().toString())
                .build();
        em.persist(appt);

        lead.setNextFollowUpAt(batDau);
        if (lead.getAssignedSale() == null) {
            giaoCho(actor, lead, nv, null);
        }
        events.write(actor, lead, "lich-hen", "lead.sk.datHen", Map.<String, Object>of("luc", iso(batDau), "clb", clb.getName()), ghiChu);
        // Lead đã qua Đã hẹn (vd. đang Trải nghiệm) đặt thêm lịch thì giữ giai đoạn (BR-41: chỉ tiến).
        tienToi(actor, lead, LeadFlow.APPOINTMENT);
        lead.setUpdatedAt(now());
        return xong(actor, lead);
    }

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet capNhatLichHen(String id, String lichHenId, LeadCommands.CapNhatLichHen in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);

        ConsultationAppointment h = lichHenMoiNhat(lead);
        if (h == null || !Objects.equals(h.getId(), LeadFlow.parseIdOrNull(lichHenId))) {
            throw ProblemException.notFound("Không tìm thấy lịch hẹn.");
        }
        String ketQua = trimToNull(in.ketQua());
        String ghiChu = trimToNull(in.ghiChu());
        if (ketQua == null || !Set.of("no_show", "cancelled", "reschedule").contains(ketQua)) {
            throw ProblemException.field(400, "Kết quả lịch hẹn không hợp lệ.", "ketQua", "Chọn kết quả.");
        }

        if ("reschedule".equals(ketQua)) {
            OffsetDateTime moi = LeadFlow.parseTime(in.batDauMoi(), "batDauMoi", LeadFlow.zone(h.getBranch()));
            if (moi == null) throw ProblemException.field(400, "Chọn giờ mới.", "batDauMoi", "Chọn giờ mới.");
            Duration dai = Duration.between(h.getStartsAt(), h.getEndsAt());
            h.setStartsAt(moi);
            h.setEndsAt(moi.plus(dai));
            h.setStatus("scheduled");
            h.setCancellationReason(null);
            lead.setNextFollowUpAt(moi);
            events.write(actor, lead, "lich-hen", "lead.sk.doiHen", Map.<String, Object>of("luc", iso(moi)), ghiChu);
            lead.setUpdatedAt(now());
            return xong(actor, lead);
        }

        h.setStatus(ketQua);
        h.setCancellationReason(ghiChu);
        events.write(actor, lead, "lich-hen",
                "no_show".equals(ketQua) ? "lead.sk.vangHen" : "lead.sk.huyHen", null, ghiChu);
        // BR-41: hẹn bị huỷ / khách không đến → Đã hẹn quay về Đang liên hệ; lịch cũ giữ làm lịch sử.
        if (LeadFlow.APPOINTMENT.equals(lead.getStage())) doiStage(actor, lead, LeadFlow.CONTACTED, ghiChu);
        lead.setNextFollowUpAt(now().plusHours(24));
        lead.setUpdatedAt(now());
        return xong(actor, lead);
    }

    /* ════════════════════════ Lên CLB & tập thử ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet ghiNhanDen(String id, LeadCommands.DenClb in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);
        Branch clb = clbThaoTac(actor, lead, in.locationId());
        OffsetDateTime denLuc = LeadFlow.parseTime(in.denLuc(), "denLuc", LeadFlow.zone(clb));
        Employee sale = trimToNull(in.saleId()) == null ? null
                : employee(actor, in.saleId(), "saleId", "Sale không hợp lệ.");
        Employee pt = trimToNull(in.ptId()) == null ? null
                : employee(actor, in.ptId(), "ptId", "HLV không hợp lệ.");
        String ghiChu = trimToNull(in.ghiChu());

        ClubVisit visit = ClubVisit.builder()
                .tenant(actor.tenant())
                .customer(lead.getCustomer())
                .branch(clb)
                .lead(lead)
                .source(lead.getSource())
                .sourceDetail(lead.getSourceDetail())
                .arrivedAt(denLuc != null ? denLuc : now())
                .receptionEmployee(actor.employee())
                .saleEmployee(sale != null ? sale : lead.getAssignedSale())
                .ptEmployee(pt)
                .notes(ghiChu)
                .createdBy(actor.user())
                .build();
        em.persist(visit);

        ConsultationAppointment h = lichHenMoiNhat(lead);
        boolean theoHen = h != null && "scheduled".equals(h.getStatus());
        if (theoHen) h.setStatus("arrived");
        if (sale != null && lead.getAssignedSale() == null) giaoCho(actor, lead, sale, null);

        events.write(actor, lead, "den-clb",
                theoHen ? "lead.sk.denTheoHen" : "lead.sk.walkIn",
                Map.<String, Object>of("clb", clb.getName()), ghiChu);
        // CRM-07: mọi giai đoạn chưa đóng phía trước đều sang Đã đến CLB; đã qua thì chỉ ghi lượt đến.
        tienToi(actor, lead, LeadFlow.VISITED);
        lead.setNextFollowUpAt(now().plusHours(24));
        lead.setUpdatedAt(now());
        return xong(actor, lead);
    }

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet datTapThu(String id, LeadCommands.TapThu in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);
        parqGate.requireValid(actor.tenantId(), lead.getCustomer().getId());

        String loai = trimToNull(in.loai());
        if (!"club".equals(loai) && !"pt".equals(loai)) {
            throw ProblemException.field(400, "Loại tập thử không hợp lệ.", "loai", "Chọn Club hoặc PT.");
        }
        Branch clb = clbThaoTac(actor, lead, in.locationId());
        OffsetDateTime batDau = LeadFlow.parseTime(in.batDau(), "batDau", LeadFlow.zone(clb));
        if (batDau == null) throw ProblemException.field(400, "Chọn giờ tập thử.", "batDau", "Chọn giờ tập thử.");
        if ("pt".equals(loai) && trimToNull(in.hlvId()) == null) {
            throw ProblemException.field(400, "Buổi PT cần HLV.", "hlvId", "Chọn HLV cho buổi PT.");
        }
        Employee hlv = trimToNull(in.hlvId()) == null ? null
                : employee(actor, in.hlvId(), "hlvId", "HLV không hợp lệ.");
        /* CRM-08: buổi thử có lịch đặt bằng vé PT / lớp. Kiểm ngay lúc đặt; trừ buổi khi ghi
           kết quả "Đã tập". */
        Long veId = LeadFlow.parseIdOrNull(in.veTraiNghiemId());
        if (trimToNull(in.veTraiNghiemId()) != null && veId == null) {
            throw ProblemException.field(400, "Vé không hợp lệ.", "veTraiNghiemId", "Vé không hợp lệ.");
        }
        if (veId != null) trialPasses.kiemVeChoBuoiThu(veId, lead.getCustomer().getId(), loai, clb.getId());

        Session session = Session.builder()
                .tenant(actor.tenant())
                .branch(clb)
                .serviceType(dichVuTapThu(actor, loai))
                /* ck_sessions_1 chỉ nhận pt | group_class | trial: buổi thử Club ghi 'trial'
                   (bản trước ghi 'club' nên mọi lần đặt tập thử Club đều vỡ CHECK). Màn đọc lại
                   coi mọi giá trị khác 'pt' là Club. */
                .sessionKind("pt".equals(loai) ? "pt" : "trial")
                .name(catNgan("Tập thử " + ("pt".equals(loai) ? "PT" : "Club") + " · "
                        + lead.getCustomer().getFullName(), 150))
                .startsAt(batDau)
                .endsAt(batDau.plusMinutes(THOI_LUONG_TAP_THU_PHUT))
                .capacity(1)
                .status("scheduled")
                .createdBy(actor.user())
                .build();
        em.persist(session);
        if (hlv != null) {
            em.persist(SessionStaff.builder()
                    .tenant(actor.tenant())
                    .session(session)
                    .employee(hlv)
                    .staffRole("instructor")
                    .build());
        }

        /* SRS v2.2: loại hình F0 / FA. Khách tiềm năng: buổi thử thứ nhất / thứ hai của lead (chọn sai thứ tự
           thì báo rõ thay vì gắn nhãn sai). 31/10: buổi PT của khách ĐANG LÀ HỘI VIÊN tính theo chu kỳ 3 tháng
           của khách (TapThuF0Fa) — mặc định F0, đã có F0 thì FA. */
        String lanThu = trimToNull(in.lanThu());
        Short soBuoi;
        String loaiKhach = null;
        OffsetDateTime mocHv = "pt".equals(loai) ? f0Fa.mocHoiVien(actor.tenantId(), lead.getCustomer().getId()) : null;
        if (mocHv != null) {
            String muon = lanThu;
            if (muon == null) {
                var ck = vn.vfl.crm.service.lichpt.TapThuF0Fa.chuKy(mocHv, batDau, LeadFlow.zone(clb));
                boolean coF0 = f0Fa.buoiTrongKhoang(actor.tenantId(), lead.getCustomer().getId(), ck.tu(), ck.den(), 0L)
                        .stream().anyMatch(x -> x.soBuoi() == 1);
                muon = coF0 ? "fa" : "f0";
            }
            var kq = f0Fa.kiemHoiVien(actor.tenantId(), lead.getCustomer().getId(), mocHv, muon, batDau,
                    LeadFlow.zone(clb), 0L);
            soBuoi = kq.soBuoi();
            loaiKhach = kq.loaiKhach();
        } else {
            soBuoi = f0Fa.kiemLead(actor.tenantId(), lead.getId(), lanThu, 0L);
        }

        Booking booking = Booking.builder()
                .tenant(actor.tenant())
                .session(session)
                .customer(lead.getCustomer())
                .lead(lead)
                .isTrial(true)
                .trialSessionNo(soBuoi)
                .trialCustomerType(loaiKhach)
                .trialPassId(veId)
                .status("confirmed")
                .reservedUnits(0)
                .consumptionCycle(1)
                .bookedAt(now())
                .createdBy(actor.user())
                .build();
        em.persist(booking);
        em.flush();
        String ma = String.format("TRY-%04d", booking.getId());
        booking.setTrialCode(ma);
        em.persist(BookingEvent.builder()
                .tenant(actor.tenant())
                .booking(booking)
                .toStatus("confirmed")
                .actorUser(actor.user())
                .reason("Đặt buổi tập thử cho lead")
                .build());

        lead.setNextFollowUpAt(batDau);
        events.write(actor, lead, "tap-thu", "lead.sk.datTapThu", Map.<String, Object>of("ma", ma, "clb", clb.getName()), null);
        // CRM-08: → Trải nghiệm (Club hay PT đọc từ buổi tập). Đã Đang tư vấn thì giữ.
        tienToi(actor, lead, LeadFlow.TRIAL);
        lead.setUpdatedAt(now());
        return xong(actor, lead);
    }

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet ketQuaTapThu(String id, String tapThuId, LeadCommands.KetQuaTapThu in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);

        Booking b = tapThuMoiNhat(lead);
        if (b == null || !Objects.equals(b.getId(), LeadFlow.parseIdOrNull(tapThuId))) {
            throw ProblemException.notFound("Không tìm thấy buổi tập thử.");
        }
        String trangThai = trimToNull(in.trangThai());
        if (!"completed".equals(trangThai) && !"no_show".equals(trangThai)) {
            throw ProblemException.field(400, "Trạng thái không hợp lệ.", "trangThai", "Chọn kết quả buổi tập.");
        }
        // Sessions booked before the PAR-Q rule: attendance cannot be recorded without a form.
        if ("completed".equals(trangThai)) parqGate.requireValid(actor.tenantId(), lead.getCustomer().getId());
        String ketQua = trimToNull(in.ketQua());
        if (ketQua != null && !LeadFlow.KET_QUA_TAP_THU.contains(ketQua)) {
            throw ProblemException.field(400, "Kết quả tập thử không hợp lệ.", "ketQua", "Kết quả không hợp lệ.");
        }

        String tu = b.getStatus();
        OffsetDateTime luc = now();
        b.setStatus(trangThai);
        if ("completed".equals(trangThai)) {
            b.setCompletedAt(luc);
            b.setTrialOutcome(ketQua == null ? null : trialOutcome(actor, ketQua));
            trialPasses.dungChoBuoiThu(b, b.getSession().getBranch().getId());
        } else {
            b.setTrialOutcome(null);
        }
        em.persist(BookingEvent.builder()
                .tenant(actor.tenant())
                .booking(b)
                .fromStatus(tu)
                .toStatus(trangThai)
                .actorUser(actor.user())
                .build());

        events.write(actor, lead, "tap-thu",
                "completed".equals(trangThai) ? "lead.sk.ketQuaTapThu" : "lead.sk.vangTapThu", null, null);
        lead.setNextFollowUpAt(luc.plusHours(4));
        lead.setUpdatedAt(luc);
        return xong(actor, lead);
    }

    /* ════════════════════════ Vé trải nghiệm (CRM-08) ════════════════════════ */

    /**
     * Cấp vé trải nghiệm cho khách của lead. Vé 0đ dùng được ngay; vé có phí sinh đơn chờ thu.
     * Lead tiến tới giai đoạn Trải nghiệm (SRS 6.4, CRM-08: "Lead → Trải nghiệm").
     */
    @Transactional
    @PreAuthorize("hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('TRIAL_CREATE')")
    public LeadViews.LeadChiTiet capVeTraiNghiem(String id, LeadCommands.CapVeTraiNghiem in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);
        parqGate.requireValid(actor.tenantId(), lead.getCustomer().getId());
        Long sanPhamId = LeadFlow.parseIdOrNull(in == null ? null : in.sanPhamId());
        if (sanPhamId == null) {
            throw ProblemException.field(400, "Chọn loại vé.", "sanPhamId", "Chọn loại vé trải nghiệm.");
        }
        Branch clb = clbThaoTac(actor, lead, in.locationId());
        var ve = trialPasses.capVe(lead, lead.getCustomer().getId(), clb.getId(), sanPhamId);

        events.write(actor, lead, "tap-thu", "pending_payment".equals(ve.getStatus())
                        ? "lead.sk.banVeTraiNghiem" : "lead.sk.capVeTraiNghiem",
                Map.<String, Object>of("ma", ve.getCode(), "clb", clb.getName()), null);
        /* Lead 9 giai đoạn (V31): một bước "Trải nghiệm" chung cho Club / PT. Cùng đường với đặt
           buổi tập thử — mọi giai đoạn chưa đóng phía trước đều tiến tới Trải nghiệm. */
        tienToi(actor, lead, LeadFlow.TRIAL);
        lead.setNextFollowUpAt(now().plusHours(24));
        lead.setUpdatedAt(now());
        return xong(actor, lead);
    }

    /** Vé trải nghiệm của khách gắn với lead, mới nhất trước. */
    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public java.util.List<vn.vfl.crm.dto.trial.VeTraiNghiemDtos.Ve> veTraiNghiem(String id) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = query.loadLead(actor, id);
        return trialPasses.cuaKhach(lead.getCustomer().getId());
    }

    /* ════════════════════════ Kết thúc lead ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet chotDangKy(String id, LeadCommands.ChotDangKy in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);
        parqGate.requireValid(actor.tenantId(), lead.getCustomer().getId());
        // SRS 6.4: Thành công từ mọi giai đoạn chưa đóng, khi khoản thu đầu tiên đã xác nhận (kiểm bên dưới).

        Long orderId = LeadFlow.parseIdOrNull(in.hopDongId());
        Order order = orderId == null ? null : em.createQuery("select o from Order o join fetch o.branch "
                        + "left join fetch o.customer left join fetch o.lead "
                        + "where o.id = :id and o.tenant.id = :t", Order.class)
                .setParameter("id", orderId)
                .setParameter("t", actor.tenantId())
                .getResultStream().findFirst().orElse(null);
        if (order == null || order.getCustomer() == null
                || !order.getCustomer().getId().equals(lead.getCustomer().getId())) {
            throw ProblemException.field(400, "Hợp đồng không thuộc khách này.",
                    "hopDongId", "Hợp đồng không thuộc khách này.");
        }
        Contract contract = em.createQuery("select c from Contract c where c.order.id = :o "
                        + "and c.tenant.id = :t order by c.id", Contract.class)
                .setParameter("o", order.getId())
                .setParameter("t", actor.tenantId())
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
        if (contract == null) {
            throw ProblemException.conflict("Đơn hàng chưa có hợp đồng để chốt.");
        }
        String maHopDong = contract.getContractNo();
        if ("cancelled".equals(order.getStatus())) {
            throw ProblemException.conflict("Hợp đồng " + maHopDong + " đã huỷ.");
        }
        if (order.getLead() != null && !order.getLead().getId().equals(lead.getId())) {
            throw ProblemException.conflict("Hợp đồng đã gắn với lead khác.");
        }
        Payment phieu = em.createQuery("select p from Payment p where p.order.id = :o and p.status = 'confirmed' "
                        + "and p.direction = 'receipt' and p.amount > 0 order by p.paidAt, p.id", Payment.class)
                .setParameter("o", order.getId())
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
        if (phieu == null) {
            throw ProblemException.conflict("Hợp đồng chưa có phiếu thu.");
        }

        // Chốt ở CLB nào thì lead thuộc CLB đó.
        lead.setBranch(order.getBranch());
        ensureCustomerBranch(actor, lead.getCustomer(), order.getBranch());

        order.setLead(lead);
        lead.setWonOrder(order);
        lead.setWonPayment(phieu);
        lead.setWonAt(now());
        events.write(actor, lead, "hop-dong", "lead.sk.ganHopDong",
                Map.<String, Object>of("ma", maHopDong, "phieu", phieu.getReceiptNo() == null ? "" : phieu.getReceiptNo(),
                        "clb", order.getBranch().getName()), null);
        doiStage(actor, lead, "won", null, order, phieu);

        /* Chốt Lead phải hoàn tất CÙNG một aggregate với màn Hợp đồng. Bản cũ chỉ đổi Lead
           sang won và tạo hồ sơ Member, để contract ở draft/awaiting_payment và không cấp
           Membership nào dù UI báo "tự tạo hội viên và gói". Orchestrator này xử lý tiền, phát
           hành và cấp gói (chờ); thu đủ thì hợp đồng Đã phát hành, khách ký ở màn Hợp đồng rồi gói
           mới kích hoạt (TC-18). */
        em.flush();
        contractPaymentConfirmationService.xacNhanDaThanhToan(
                contract.getId(), "lead-chot:" + lead.getId() + ":" + contract.getId());

        // Ghi mốc Đổ về MBS sau khi orchestrator đã tạo/dùng lại hồ sơ hội viên.
        veMbs(actor, lead);
        return xong(actor, lead);
    }

    /**
     * CRM-10 — Sale chuyển giai đoạn: tới bất kỳ giai đoạn chưa đóng phía sau, không cần đi lần
     * lượt; kèm giá trị dự kiến và ngày dự kiến chốt. Thành công chỉ do hệ thống đặt; Không thành
     * công đi qua {@link #dongLead} vì cần lý do.
     */
    @Transactional
    @PreAuthorize(CHUYEN_GIAI_DOAN)
    public LeadViews.LeadChiTiet chuyenGiaiDoan(String id, LeadCommands.ChuyenGiaiDoan in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);

        String den = trimToNull(in.giaiDoan());
        if (den == null || !LeadFlow.STAGES.contains(den)) {
            throw ProblemException.field(400, "Giai đoạn không hợp lệ.", "giaiDoan", "Chọn giai đoạn.");
        }
        if (LeadFlow.LOST.equals(den)) {
            throw ProblemException.field(400, "Đóng lead cần lý do.", "giaiDoan",
                    "Dùng thao tác Không thành công để nhập lý do.");
        }
        String loi = LeadFlow.loiChuyenTay(lead.getStage(), den);
        if (LeadFlow.LOI_WON.equals(loi)) {
            throw new ProblemException(409,
                    "Thành công chỉ do hệ thống đặt khi khoản thu đầu tiên của đơn được xác nhận.", null, loi);
        }
        if (loi != null) {
            throw new ProblemException(409, "Chỉ chuyển được tới giai đoạn phía sau.", null, loi);
        }
        if (LeadFlow.requiresParq(den)) parqGate.requireValid(actor.tenantId(), lead.getCustomer().getId());

        ProblemException.Errors errors = new ProblemException.Errors();
        Long giaTri = in.giaTriDuKien();
        if (giaTri != null && giaTri < 0) errors.add("giaTriDuKien", "Giá trị dự kiến không âm.");
        java.time.LocalDate ngay = null;
        String ngayChuoi = trimToNull(in.ngayDuKienChot());
        if (ngayChuoi != null) {
            try {
                ngay = java.time.LocalDate.parse(ngayChuoi);
            } catch (java.time.format.DateTimeParseException e) {
                errors.add("ngayDuKienChot", "Ngày không hợp lệ.");
            }
        }
        errors.throwIfAny(MSG_KHONG_HOP_LE);
        if (giaTri != null) lead.setExpectedValue(giaTri == 0 ? null : java.math.BigDecimal.valueOf(giaTri));
        if (ngay != null) lead.setExpectedCloseDate(ngay);

        doiStage(actor, lead, den, trimToNull(in.lyDo()));
        return xong(actor, lead);
    }

    /**
     * S-30B — go back one step with a required reason. Blocked once the lead has a confirmed receipt or an
     * issued contract. The history row records who, when and which step to which step.
     */
    @Transactional
    @PreAuthorize(CHUYEN_GIAI_DOAN)
    public LeadViews.LeadChiTiet quayLai(String id, LeadCommands.QuayLai in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);
        String lyDo = trimToNull(in.lyDo());
        if (lyDo == null) {
            throw ProblemException.field(400, "Cần lý do quay lại.", "lyDo", "Nhập lý do quay lại bước trước.");
        }
        String tu = lead.getStage();
        String den = LeadFlow.buocTruoc(tu);
        if (den == null) {
            throw new ProblemException(409, "Lead đang ở bước đầu, không quay lại được.", null, LeadFlow.LOI_QUAY_LAI);
        }
        Number daThu = (Number) em.createNativeQuery("""
                        select (select count(*) from payments p join orders o on o.id = p.order_id
                                 where o.tenant_id = :t and o.lead_id = :l
                                   and p.direction = 'receipt' and p.status = 'confirmed')
                             + (select count(*) from contracts k join orders o on o.id = k.order_id
                                 where o.tenant_id = :t and o.lead_id = :l
                                   and k.workflow_status not in ('draft', 'awaiting_payment', 'void'))""")
                .setParameter("t", actor.tenantId()).setParameter("l", lead.getId()).getSingleResult();
        if (daThu.longValue() > 0) {
            throw new ProblemException(409,
                    "Lead đã có phiếu thu xác nhận hoặc hợp đồng đã phát hành, không quay lại bước trước được.",
                    null, LeadFlow.LOI_QUAY_LAI_DA_THU);
        }
        OffsetDateTime luc = now();
        lead.setStage(den);
        lead.setUpdatedAt(luc);
        em.persist(LeadStageHistory.builder()
                .tenant(actor.tenant())
                .lead(lead)
                .fromStage(tu)
                .toStage(den)
                .changedBy(actor.user())
                .changedAt(luc)
                .reason(lyDo)
                .isMigrationSnapshot(false)
                .idempotencyKey(LeadFlow.KHOA_QUAY_LAI + UUID.randomUUID())
                .build());
        return xong(actor, lead);
    }

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet dongLead(String id, LeadCommands.DongLead in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        yeuCauDangMo(lead);
        String lyDo = trimToNull(in.lyDo());
        if (lyDo == null) {
            throw ProblemException.field(400, "Cần lý do.", "lyDo", "Chọn hoặc nhập lý do không đăng ký.");
        }
        lead.setLostReason(lyDo);

        ConsultationAppointment h = lichHenMoiNhat(lead);
        if (h != null && "scheduled".equals(h.getStatus())) {
            h.setStatus("cancelled");
            h.setCancellationReason(lyDo);
        }
        Booking b = tapThuMoiNhat(lead);
        if (b != null && "booked".equals(LeadQueryService.trangThaiTapThu(b.getStatus()))) {
            String tu = b.getStatus();
            b.setStatus("cancelled");
            b.setCancelledAt(now());
            b.setCancelReason(lyDo);
            em.persist(BookingEvent.builder()
                    .tenant(actor.tenant())
                    .booking(b)
                    .fromStatus(tu)
                    .toStatus("cancelled")
                    .actorUser(actor.user())
                    .reason(lyDo)
                    .build());
        }
        doiStage(actor, lead, "lost", lyDo);
        return xong(actor, lead);
    }

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet doVeMbs(String id) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, id);
        if (!"won".equals(lead.getStage())) {
            throw ProblemException.conflict("Chỉ lead đã chốt mới đổ về MBS.");
        }
        if (!laHoiVien(actor, lead.getCustomer().getId())) {
            veMbs(actor, lead);
        }
        return xong(actor, lead);
    }

    @Transactional
    @PreAuthorize(WRITE)
    public LeadViews.LeadChiTiet moCoHoiMoi(String id) {
        LeadActorResolver.Actor actor = actors.current();
        Lead cu = khoaLead(actor, id);
        if (dangMo(cu.getStage())) {
            throw ProblemException.conflict("Lead này vẫn đang mở.");
        }
        Lead mo = query.findOpenLead(actor.tenantId(), cu.getCustomer().getId(),
                cu.getBranch() == null ? null : cu.getBranch().getId(),
                cu.getInterestedService() == null ? null : cu.getInterestedService().getId());
        if (mo != null) {
            throw new ProblemException(409, "Khách đã có lead mở cùng nhu cầu " + noiCua(mo) + ".", null, MA_LEAD_TRUNG);
        }

        Lead lead = Lead.builder()
                .tenant(actor.tenant())
                .customer(cu.getCustomer())
                .branch(cu.getBranch())
                .source(cu.getSource())
                .sourceDetail(cu.getSourceDetail())
                .interestedService(cu.getInterestedService())
                .needNote(cu.getNeedNote())
                .stage("new")
                .opportunityType("won".equals(cu.getStage()) || laHoiVien(actor, cu.getCustomer().getId())
                        ? LOAI_BAN_THEM : "new_sale")
                .build();
        em.persist(lead);
        em.flush();
        ghiStage(actor, lead, null, "new", AUTO_REASON, null, null);
        events.write(actor, lead, "stage", "lead.sk.coHoiMoi", Map.<String, Object>of("id", String.valueOf(cu.getId())), null);
        if (cu.getAssignedSale() != null) {
            giaoCho(actor, lead, cu.getAssignedSale(), null);
            doiStage(actor, lead, LeadFlow.ASSIGNED, null);
        }
        return xong(actor, lead);
    }

    /* ════════════════════════ Lịch PT gọi (F0 / FA) ════════════════════════
       Các hàm dưới đây KHÔNG tự kiểm quyền Lead: bên gọi (LichPtService) đã kiểm quyền đặt / điều phối
       buổi PT tại CLB. Không gọi xong() — em.clear() sẽ xoá ngữ cảnh của giao dịch Lịch PT đang chạy. */

    /**
     * 31/10 — đặt F0 / FA cho hội viên thì theo dõi bán PT qua Lead: lấy lead đang mở nhu cầu PT của khách
     * tại CLB; chưa có thì mở lead "Bán thêm" nhu cầu PT. Sale phụ trách: sale của lead gần nhất của khách
     * (ưu tiên cùng CLB), không có thì người đang chăm sóc khách tại CLB, không có nữa thì HLV của buổi (PT cũng
     * là người bán được — quy ước 30/10).
     * Nguồn: nguồn của lead gần nhất, không có thì nguồn của khách, không có nữa thì "TỰ KIẾM" / nguồn đầu tiên.
     */
    @Transactional
    public Lead leadPtChoHoiVien(long customerId, long branchId, Long hlvEmployeeId) {
        LeadActorResolver.Actor actor = actors.current();
        ServiceType pt = dichVuTapThu(actor, "pt");
        Lead mo = query.findOpenLead(actor.tenantId(), customerId, branchId, pt.getId());
        if (mo != null) return mo;

        Customer khach = em.find(Customer.class, customerId);
        Branch clb = em.find(Branch.class, branchId);
        if (khach == null || !khach.getTenant().getId().equals(actor.tenantId())) {
            throw ProblemException.notFound("Không tìm thấy khách.");
        }
        Lead truoc = em.createQuery("select l from Lead l left join l.branch br where l.tenant.id = :t "
                        + "and l.customer.id = :c order by case when br.id = :b then 0 else 1 end, l.id desc", Lead.class)
                .setParameter("t", actor.tenantId()).setParameter("c", customerId).setParameter("b", branchId)
                .setMaxResults(1).getResultStream().findFirst().orElse(null);
        LeadSource nguon = truoc != null ? truoc.getSource() : khach.getSource();
        SourceDetail chiTiet = truoc != null ? truoc.getSourceDetail() : khach.getSourceDetail();
        if (nguon == null) {
            List<LeadSource> ds = em.createQuery("select s from LeadSource s where s.tenant.id = :t "
                            + "and (s.isActive is null or s.isActive = true) order by case when upper(s.code) = 'TU_KIEM' then 0 else 1 end, s.id", LeadSource.class)
                    .setParameter("t", actor.tenantId()).setMaxResults(1).getResultList();
            if (ds.isEmpty()) throw ProblemException.conflict("Chưa khai báo nguồn khách để mở lead PT cho hội viên.");
            nguon = ds.getFirst();
            chiTiet = null;
        }
        ensureCustomerBranch(actor, khach, clb);
        Lead lead = Lead.builder()
                .tenant(actor.tenant())
                .customer(khach)
                .branch(clb)
                .source(nguon)
                .sourceDetail(chiTiet)
                .interestedService(pt)
                .needNote("Hội viên tập thử PT (F0 / FA) — mở từ Lịch PT")
                .stage("new")
                .opportunityType(LOAI_BAN_THEM)
                .build();
        em.persist(lead);
        em.flush();
        ghiStage(actor, lead, null, "new", AUTO_REASON, null, null);
        events.write(actor, lead, "stage", "lead.sk.moTuTapThuHoiVien", null, null);
        Employee sale = truoc != null && truoc.getAssignedSale() != null ? truoc.getAssignedSale() : null;
        if (sale == null) {
            // Người đang chăm sóc khách tại CLB (sale của hội viên), không có thì HLV của buổi.
            sale = em.createQuery("select a.employee from CustomerCareAssignment a where a.tenant.id = :t "
                            + "and a.customerBranch.customer.id = :c and a.customerBranch.branch.id = :b "
                            + "and (a.validUntil is null or a.validUntil > :luc) order by a.validFrom desc", Employee.class)
                    .setParameter("t", actor.tenantId()).setParameter("c", customerId).setParameter("b", branchId)
                    .setParameter("luc", now()).setMaxResults(1).getResultStream().findFirst().orElse(null);
        }
        if (sale == null && hlvEmployeeId != null) sale = em.find(Employee.class, hlvEmployeeId);
        if (sale != null) {
            giaoCho(actor, lead, sale, null);
            doiStage(actor, lead, LeadFlow.ASSIGNED, null);
        }
        em.flush();
        return lead;
    }

    /** Lịch PT vừa đặt buổi thử {@code ma} cho lead: ghi sự kiện, hẹn theo dõi lúc tập, đẩy lead tới Trải nghiệm. */
    @Transactional
    public void daDatTapThuTuLichPt(long leadId, String ma, String clbTen, OffsetDateTime batDau) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = em.find(Lead.class, leadId, LockModeType.PESSIMISTIC_WRITE);
        if (lead == null || !dangMo(lead.getStage())) return;
        lead.setNextFollowUpAt(batDau);
        events.write(actor, lead, "tap-thu", "lead.sk.datTapThu",
                Map.<String, Object>of("ma", ma == null ? "" : ma, "clb", clbTen == null ? "" : clbTen), null);
        tienToi(actor, lead, LeadFlow.TRIAL);
        lead.setUpdatedAt(now());
        em.flush();
    }

    /**
     * Lịch PT vừa đổi trạng thái buổi thử: {@code completed} trừ vé trải nghiệm (nếu đặt bằng vé) và hẹn
     * theo dõi sau 4 giờ; {@code no_show} / {@code cancelled} / {@code reschedule} ghi sự kiện lên lead.
     */
    @Transactional
    public void tapThuDoiTuLichPt(long bookingId, String suKien) {
        LeadActorResolver.Actor actor = actors.current();
        em.flush();
        Booking b = em.find(Booking.class, bookingId);
        if (b == null || !Boolean.TRUE.equals(b.getIsTrial())) return;
        em.refresh(b);
        if ("completed".equals(suKien)) {
            trialPasses.dungChoBuoiThu(b, b.getSession().getBranch().getId());
        }
        Lead lead = b.getLead();
        if (lead == null || !dangMo(lead.getStage())) return;
        String khoa = switch (suKien) {
            case "completed" -> "lead.sk.ketQuaTapThu";
            case "no_show" -> "lead.sk.vangTapThu";
            case "cancelled" -> "lead.sk.huyTapThu";
            case "reschedule" -> "lead.sk.doiLichTapThu";
            default -> null;
        };
        if (khoa == null) return;
        events.write(actor, lead, "tap-thu", khoa,
                Map.<String, Object>of("ma", b.getTrialCode() == null ? "" : b.getTrialCode()), null);
        if ("completed".equals(suKien) || "no_show".equals(suKien)) lead.setNextFollowUpAt(now().plusHours(4));
        lead.setUpdatedAt(now());
        em.flush();
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    private Lead khoaLead(LeadActorResolver.Actor actor, String id) {
        Lead lead = query.loadLead(actor, id);
        em.lock(lead, LockModeType.PESSIMISTIC_WRITE);
        return lead;
    }

    private LeadViews.LeadChiTiet xong(LeadActorResolver.Actor actor, Lead lead) {
        Long leadId = lead.getId();
        em.flush();
        em.clear();
        return query.chiTiet(actor, leadId);
    }

    private static void yeuCauDangMo(Lead lead) {
        if (!dangMo(lead.getStage())) {
            throw ProblemException.conflict("Lead đã đóng, không thao tác được nữa.");
        }
    }

    private void doiStage(LeadActorResolver.Actor actor, Lead lead, String den, String lyDo) {
        doiStage(actor, lead, den, lyDo, null, null);
    }

    /**
     * Sự kiện (hẹn, đến CLB, trải nghiệm) đẩy lead tới {@code den} khi giai đoạn đó nằm PHÍA SAU;
     * lead đã qua thì giữ nguyên giai đoạn, sự kiện vẫn được ghi (BR-41: chỉ tiến).
     */
    private void tienToi(LeadActorResolver.Actor actor, Lead lead, String den) {
        if (LeadFlow.laSau(lead.getStage(), den)) doiStage(actor, lead, den, null);
    }

    /** Đổi stage + ghi lead_stage_history trong cùng transaction. */
    private void doiStage(LeadActorResolver.Actor actor, Lead lead, String den, String lyDo,
                          Order order, Payment payment) {
        String tu = lead.getStage();
        if (Objects.equals(tu, den)) return;
        if (!chuyenDuoc(tu, den)) {
            throw new ProblemException(409, "Không chuyển được từ \"" + tu + "\" sang \"" + den + "\".",
                    null, LeadFlow.LOI_CHUYEN);
        }
        OffsetDateTime luc = now();
        lead.setStage(den);
        lead.setUpdatedAt(luc);
        if (!dangMo(den)) {
            lead.setClosedAt(luc);
            lead.setNextFollowUpAt(null);
        } else {
            lead.setClosedAt(null);
        }
        ghiStage(actor, lead, tu, den, lyDo, order, payment);
    }

    private void ghiStage(LeadActorResolver.Actor actor, Lead lead, String tu, String den, String lyDo,
                          Order order, Payment payment) {
        em.persist(LeadStageHistory.builder()
                .tenant(actor.tenant())
                .lead(lead)
                .fromStage(tu)
                .toStage(den)
                .changedBy(actor.user())
                .changedAt(now())
                .reason(lyDo != null ? lyDo : AUTO_REASON)
                .order(order)
                .payment(payment)
                .isMigrationSnapshot(false)
                .idempotencyKey(UUID.randomUUID().toString())
                .build());
    }

    /** Giao lead cho nhân viên + ghi lead_owner_history. Trả false nếu đã đúng người. */
    private boolean giaoCho(LeadActorResolver.Actor actor, Lead lead, Employee sale, String lyDo) {
        if (lead.getAssignedSale() != null && lead.getAssignedSale().getId().equals(sale.getId())) {
            return false;
        }
        OffsetDateTime luc = now();
        for (LeadOwnerHistory cu : em.createQuery("select o from LeadOwnerHistory o "
                        + "where o.lead.id = :l and o.validUntil is null", LeadOwnerHistory.class)
                .setParameter("l", lead.getId()).getResultList()) {
            cu.setValidUntil(luc);
        }
        em.persist(LeadOwnerHistory.builder()
                .tenant(actor.tenant())
                .lead(lead)
                .employee(sale)
                .validFrom(luc)
                .assignedBy(actor.user())
                .reason(lyDo != null ? lyDo : AUTO_REASON)
                .isMigrationSnapshot(false)
                .build());
        lead.setAssignedSale(sale);
        ganPhuTrachKhach(actor, lead, sale);
        notifyOwner(actor, lead, sale);
        return true;
    }

    /**
     * Notifies the new owner (Sale or PT coach) through their user account. Skipped when people assign
     * a lead to themselves, when the employee has no active account, or when the lead has no club.
     */
    private void notifyOwner(LeadActorResolver.Actor actor, Lead lead, Employee owner) {
        if (lead.getId() == null || lead.getBranch() == null) return;
        if (actor.employee() != null && actor.employee().getId().equals(owner.getId())) return;
        @SuppressWarnings("unchecked")
        List<Number> userIds = em.createNativeQuery("select id from users where tenant_id = :t "
                        + "and employee_id = :e and is_active = true")
                .setParameter("t", actor.tenantId()).setParameter("e", owner.getId()).getResultList();
        if (userIds.isEmpty()) return;
        String khach = lead.getCustomer() == null ? "" : lead.getCustomer().getFullName();
        thongBao.gui(actor.tenantId(), userIds.stream().map(Number::longValue).toList(),
                new vn.vfl.crm.service.thongbao.ThongBaoGhi.Viec("lead.duoc_giao", "lead", lead.getId(),
                        lead.getBranch().getId(), "info", "Lead mới được giao cho bạn: " + khach,
                        "Lead " + noiCua(lead) + ". Mở màn Lead để liên hệ khách.", now()));
    }

    /**
     * Sale phụ trách lead thì phụ trách luôn KHÁCH của lead tại CLB đó.
     *
     * <p>Phạm vi của sale ở màn Khách hàng là "khách được phân công" (CUSTOMER_READ_ASSIGNED).
     * Thiếu bước này, sale thấy lead ở màn Lead nhưng không thấy chính khách đó ở màn Khách
     * hàng. Chỉ THÊM phân công, không kết thúc phân công của người khác: một khách có thể có
     * nhiều người chăm sóc (lễ tân, HLV), và gỡ họ ra là quyết định của người điều phối.
     */
    private void ganPhuTrachKhach(LeadActorResolver.Actor actor, Lead lead, Employee sale) {
        if (sale == null || lead.getBranch() == null || lead.getCustomer() == null) return;
        CustomerBranch cb = em.createQuery("select cb from CustomerBranch cb where cb.tenant.id = :t "
                        + "and cb.customer.id = :c and cb.branch.id = :b", CustomerBranch.class)
                .setParameter("t", actor.tenantId())
                .setParameter("c", lead.getCustomer().getId())
                .setParameter("b", lead.getBranch().getId())
                .getResultStream().findFirst().orElse(null);
        if (cb == null) return;
        OffsetDateTime luc = now();
        /* ex_customer_care_period: một khách tại một CLB chỉ có MỘT phân công chăm sóc tại một thời điểm. Đang có
           người phụ trách (kể cả người khác) thì giữ nguyên — thêm nữa là vỡ ràng buộc và hỏng cả lệnh giao lead. */
        long dangCo = em.createQuery("select count(a) from CustomerCareAssignment a where a.tenant.id = :t "
                        + "and a.customerBranch.id = :cb "
                        + "and (a.validUntil is null or a.validUntil > :luc)", Long.class)
                .setParameter("t", actor.tenantId())
                .setParameter("cb", cb.getId())
                .setParameter("luc", luc)
                .getSingleResult();
        if (dangCo > 0) return;
        em.persist(vn.vfl.crm.entity.customer.CustomerCareAssignment.builder()
                .tenant(actor.tenant())
                .customerBranch(cb)
                .employee(sale)
                .validFrom(luc)
                .assignedBy(actor.user())
                .reason("Tự động: phụ trách lead")
                .build());
    }

    private void veMbs(LeadActorResolver.Actor actor, Lead lead) {
        Member member = em.createQuery("select m from Member m where m.tenant.id = :t and m.customer.id = :c",
                        Member.class)
                .setParameter("t", actor.tenantId())
                .setParameter("c", lead.getCustomer().getId())
                .getResultStream().findFirst().orElse(null);
        if (member == null) {
            member = Member.builder()
                    .tenant(actor.tenant())
                    .customer(lead.getCustomer())
                    .memberCode(maHoiVienMoi(actor))
                    .homeBranch(lead.getBranch())
                    .joinedAt(now())
                    .status("active")
                    .build();
            em.persist(member);
        }
        events.write(actor, lead, "hoi-vien", "lead.sk.daVeMbs", Map.<String, Object>of("ma", member.getMemberCode()), null);
        lead.setUpdatedAt(now());
    }

    private static final Pattern SO_CUOI = Pattern.compile("(\\d+)$");

    /** HV-0001, HV-0002… theo số lớn nhất đang có của tenant. */
    private String maHoiVienMoi(LeadActorResolver.Actor actor) {
        List<String> codes = em.createQuery("select m.memberCode from Member m where m.tenant.id = :t", String.class)
                .setParameter("t", actor.tenantId())
                .getResultList();
        long max = 0;
        for (String c : codes) {
            Matcher m = SO_CUOI.matcher(c == null ? "" : c);
            if (m.find()) {
                try {
                    max = Math.max(max, Long.parseLong(m.group(1)));
                } catch (NumberFormatException ignored) {
                    // bỏ qua mã không theo mẫu
                }
            }
        }
        return String.format("HV-%04d", max + 1);
    }

    private boolean laHoiVien(LeadActorResolver.Actor actor, Long customerId) {
        return em.createQuery("select count(m) from Member m where m.tenant.id = :t and m.customer.id = :c",
                        Long.class)
                .setParameter("t", actor.tenantId())
                .setParameter("c", customerId)
                .getSingleResult() > 0;
    }

    private void kiemTraTrungKhach(LeadActorResolver.Actor actor, String sdt, String psid, Long boQuaId) {
        if (sdt != null) {
            Customer trung = query.findCustomer(actor.tenantId(), sdt, null, boQuaId);
            if (trung != null) {
                throw ProblemException.field(409, "Số điện thoại đã thuộc khách khác.", "soDienThoai",
                        "Số này đã thuộc khách " + trung.getCustomerCode() + " · " + trung.getFullName() + ".");
            }
        }
        if (psid != null) {
            Customer trung = query.findCustomer(actor.tenantId(), null, psid, boQuaId);
            if (trung != null) {
                throw ProblemException.field(409, "Facebook đã thuộc khách khác.", "facebookPsid",
                        "PSID này đã thuộc khách " + trung.getCustomerCode() + " · " + trung.getFullName() + ".");
            }
        }
    }

    private void ensureCustomerBranch(LeadActorResolver.Actor actor, Customer khach, Branch branch) {
        long co = em.createQuery("select count(cb) from CustomerBranch cb where cb.tenant.id = :t "
                        + "and cb.customer.id = :c and cb.branch.id = :b", Long.class)
                .setParameter("t", actor.tenantId())
                .setParameter("c", khach.getId())
                .setParameter("b", branch.getId())
                .getSingleResult();
        if (co == 0) {
            em.persist(CustomerBranch.builder()
                    .tenant(actor.tenant())
                    .customer(khach)
                    .branch(branch)
                    .status("active")
                    .build());
        }
    }

    private ConsultationAppointment lichHenMoiNhat(Lead lead) {
        return em.createQuery("select a from ConsultationAppointment a where a.lead.id = :l order by a.id desc",
                        ConsultationAppointment.class)
                .setParameter("l", lead.getId())
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
    }

    private Booking tapThuMoiNhat(Lead lead) {
        return em.createQuery("select b from Booking b join fetch b.session where b.lead.id = :l "
                        + "and b.isTrial = true order by b.id desc", Booking.class)
                .setParameter("l", lead.getId())
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
    }

    private String maHopDong(Order order) {
        return em.createQuery("select k.contractNo from Contract k where k.order.id = :o "
                        + "and k.status <> 'cancelled' order by k.id", String.class)
                .setParameter("o", order.getId())
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(order.getOrderNo());
    }

    private TrialOutcome trialOutcome(LeadActorResolver.Actor actor, String code) {
        TrialOutcome o = em.createQuery("select o from TrialOutcome o where o.tenant.id = :t and o.code = :c",
                        TrialOutcome.class)
                .setParameter("t", actor.tenantId())
                .setParameter("c", code)
                .getResultStream().findFirst().orElse(null);
        if (o == null) {
            // Danh mục kết quả tập thử chưa khai báo → tạo theo mã FE dùng.
            o = TrialOutcome.builder()
                    .tenant(actor.tenant())
                    .code(code)
                    .name(LeadFlow.TEN_KET_QUA_TAP_THU.getOrDefault(code, code))
                    .build();
            em.persist(o);
        }
        return o;
    }

    private ServiceType dichVuTapThu(LeadActorResolver.Actor actor, String loai) {
        List<ServiceType> all = em.createQuery("select st from ServiceType st where st.tenant.id = :t "
                        + "and st.isActive = true order by st.id", ServiceType.class)
                .setParameter("t", actor.tenantId())
                .getResultList();
        String ma = "pt".equals(loai) ? "PT" : "GYM";
        return all.stream().filter(st -> ma.equalsIgnoreCase(st.getCode())).findFirst()
                .or(() -> all.stream().findFirst())
                .orElseThrow(() -> ProblemException.conflict("Chưa khai báo loại dịch vụ để xếp buổi tập thử."));
    }

    private Branch branch(LeadActorResolver.Actor actor, String id) {
        Long bid = LeadFlow.parseIdOrNull(id);
        Branch b = bid == null ? null : em.find(Branch.class, bid);
        if (b == null || !b.getTenant().getId().equals(actor.tenantId()) || !actor.canSee(b.getId())) {
            throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "Chọn CLB.");
        }
        return b;
    }

    private LeadSource source(LeadActorResolver.Actor actor, String id) {
        Long sid = LeadFlow.parseIdOrNull(id);
        LeadSource s = sid == null ? null : em.find(LeadSource.class, sid);
        if (s == null || !s.getTenant().getId().equals(actor.tenantId())) {
            throw ProblemException.field(400, "Nguồn không hợp lệ.", "nguonId", "Chọn nguồn khách.");
        }
        return s;
    }

    /** Nguồn chi tiết (tuỳ chọn) phải thuộc tenant và, nếu có nguồn cha, khớp nguồn đã chọn. */
    private SourceDetail sourceDetail(LeadActorResolver.Actor actor, String id, LeadSource source) {
        if (trimToNull(id) == null) return null;
        Long did = LeadFlow.parseIdOrNull(id);
        SourceDetail d = did == null ? null : em.find(SourceDetail.class, did);
        if (d == null || !d.getTenant().getId().equals(actor.tenantId())
                || (d.getSource() != null && source != null && !d.getSource().getId().equals(source.getId()))) {
            throw ProblemException.field(400, "Nguồn chi tiết không hợp lệ.", "nguonChiTietId",
                    "Nguồn chi tiết không thuộc nguồn đã chọn.");
        }
        return d;
    }

    private ServiceType serviceType(LeadActorResolver.Actor actor, String id) {
        if (trimToNull(id) == null) return null;
        Long sid = LeadFlow.parseIdOrNull(id);
        ServiceType st = sid == null ? null : em.find(ServiceType.class, sid);
        if (st == null || !st.getTenant().getId().equals(actor.tenantId())) {
            throw ProblemException.field(400, "Dịch vụ không hợp lệ.", "dichVuQuanTamId", "Chọn dịch vụ.");
        }
        return st;
    }

    private Employee employee(LeadActorResolver.Actor actor, String id, String field, String message) {
        Long eid = LeadFlow.parseIdOrNull(id);
        Employee e = eid == null ? null : em.find(Employee.class, eid);
        if (e == null || !e.getTenant().getId().equals(actor.tenantId())
                || !NHAN_VIEN_DANG_LAM.contains(e.getEmploymentStatus())) {
            throw ProblemException.field(400, message, field, message);
        }
        return e;
    }

    private static String catNgan(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String noiCua(Lead lead) {
        return lead.getBranch() == null ? "(chưa gắn CLB)" : "tại " + lead.getBranch().getName();
    }

    /**
     * CLB diễn ra bước hẹn / đến / tập thử: CLB người dùng chọn; không chọn thì CLB
     * của lead, rồi CLB của lượt đến / lịch hẹn / buổi tập thử gần nhất, rồi CLB duy
     * nhất người dùng phụ trách.
     */
    private Branch clbThaoTac(LeadActorResolver.Actor actor, Lead lead, String locationId) {
        if (trimToNull(locationId) != null) return branch(actor, locationId);
        if (lead.getBranch() != null) return lead.getBranch();
        Long ganNhat = query.clbGanNhat(lead.getId());
        if (ganNhat != null) return em.find(Branch.class, ganNhat);
        if (!actor.allLocations() && actor.branchIds().size() == 1) {
            return em.find(Branch.class, actor.branchIds().iterator().next());
        }
        throw ProblemException.field(400, "Chọn CLB.", "locationId", "Chọn CLB.");
    }
}
