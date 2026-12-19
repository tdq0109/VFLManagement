package vn.vfl.crm.service.customer;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.customer.HoSoKhachViews;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.CustomerChangeRequest;
import vn.vfl.crm.entity.customer.CustomerConsent;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Luật hồ sơ khách hàng theo SRS v1.0 — dùng chung cho màn Khách hàng, màn Lead và lập đơn.
 *
 * <ul>
 *   <li><b>SYS-01</b> Trùng SĐT chỉ cảnh báo: người tạo chọn "đúng người này" (dùng hồ sơ cũ) hoặc
 *       "người khác" kèm lý do. Gửi tạo mà chưa xác nhận → 409 {@value #MA_TRUNG}.</li>
 *   <li><b>SYS-06</b> Họ tên khoá sau khi khách có hợp đồng đã ký (là người trả tiền hoặc người
 *       dùng): đổi tên tạo yêu cầu, Quản lý CLB duyệt. SĐT, ngày sinh, email, địa chỉ đang có giá
 *       trị mà bị đổi thì bắt buộc lý do ({@value #MA_LY_DO}); điền ô đang trống thì không cần.</li>
 *   <li><b>SYS-07</b> Đồng ý dữ liệu / tiếp thị: mỗi lần đổi một dòng, không sửa.</li>
 *   <li><b>SYS-08</b> Dưới 18 tuổi cần người giám hộ. Since 18/12/2026 nothing is refused: the contract is
 *       made, and a missing guardian is listed among the details still to add (contract, profile, tasks).</li>
 *   <li><b>SYS-10</b> Khách ngoài phạm vi chỉ hiện họ tên và SĐT che một phần.</li>
 *   <li><b>SYS-11</b> Ngừng dùng hồ sơ trùng (dùng {@code archived_at}); còn gói đang hiệu lực /
 *       tạm khoá / chờ kích hoạt thì không ngừng được ({@value #MA_CON_GOI}).</li>
 * </ul>
 *
 * Quyết định 13/10/2026 số 6: SĐT KHÔNG bắt buộc (lead chỉ có PSID vẫn tạo được) — khác SRS.
 */
@Service
public class HoSoKhachService {

    /** FAIL-04: đóng việc "chờ duyệt" ngay khi quyết định, không chờ SYS-05. Không bắt buộc: unit test tự dựng service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thongbao.ThongBaoGhi thongBaoGhi;

    public static final String MA_TRUNG = "DUPLICATE_PHONE_WARNING";
    public static final String MA_KHOA_TEN = "NAME_LOCKED_NEEDS_APPROVAL";
    public static final String MA_LY_DO = "REASON_REQUIRED";
    public static final String MA_CON_GOI = "CUSTOMER_HAS_ACTIVE_PACKAGE";
    public static final String MA_NGUNG_DUNG = "CUSTOMER_DEACTIVATED";

    public static final int TUOI_TRUONG_THANH = 18;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter ISO_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    /** Vai trò điều hành toàn đơn vị được duyệt / ngừng dùng ở mọi CLB (như các lệnh Lead). */
    private static final Set<String> VAI_TRO_DIEU_HANH = Set.of("ADMIN", "DIRECTOR", "CEO");
    /** Quản lý CLB tại chính CLB của khách — dự phòng cho DB chưa chạy script quyền SRS. */
    private static final String VAI_TRO_QUAN_LY = "MANAGER";

    @PersistenceContext
    private EntityManager em;

    private final CustomerScopeResolver scope;
    private final PermissionEvaluator permissions;
    private final AuditService audit;
    private final vn.vfl.crm.service.hr.PiiCipher pii;
    private final com.fasterxml.jackson.databind.ObjectMapper json;

    public HoSoKhachService(CustomerScopeResolver scope, PermissionEvaluator permissions, AuditService audit,
                            vn.vfl.crm.service.hr.PiiCipher pii, com.fasterxml.jackson.databind.ObjectMapper json) {
        this.scope = scope;
        this.permissions = permissions;
        this.audit = audit;
        this.pii = pii;
        this.json = json;
    }

    /** Error code when a contract is created / issued for a customer without a name or phone. */
    public static final String MA_THIEU_THONG_TIN = "CUSTOMER_PROFILE_INCOMPLETE";

    /**
     * Personal details the contract prints as party B that are still empty (shown as "to add later" on the
     * contract). The emergency contact is deliberately not listed.
     */
    public List<String> thieuThongTinHopDong(Customer k) {
        List<String> thieu = new ArrayList<>();
        if (k == null) return List.of("khách hàng");
        if (trimToNull(k.getFullName()) == null) thieu.add("họ tên");
        if (trimToNull(k.getPhone()) == null) thieu.add("số điện thoại");
        if (trimToNull(k.getEmail()) == null) thieu.add("email");
        if (trimToNull(k.getGender()) == null) thieu.add("giới tính");
        if (k.getDateOfBirth() == null) thieu.add("ngày sinh");
        if (trimToNull(k.getAddress()) == null) thieu.add("địa chỉ");
        if (cccd(k) == null) thieu.add("số CCCD");
        if (ngayCapCccd(k) == null) thieu.add("ngày cấp CCCD");
        if (needsGuardian(k)) thieu.add("người giám hộ");
        return thieu;
    }

    /**
     * Refuses (422) a contract whose customer has no name or phone. Business 14/12/2026: the other details
     * ({@link #thieuThongTinHopDong}) may be added later — the contract is created and issued with those boxes
     * empty, and its detail screen lists what is still missing.
     */
    public void kiemDuThongTinHopDong(Customer k) {
        List<String> thieu = new ArrayList<>();
        if (k == null) {
            thieu.add("khách hàng");
        } else {
            if (trimToNull(k.getFullName()) == null) thieu.add("họ tên");
            if (trimToNull(k.getPhone()) == null) thieu.add("số điện thoại");
        }
        if (thieu.isEmpty()) return;
        String cau = "Khách còn thiếu: " + String.join(", ", thieu)
                + ". Bổ sung hồ sơ khách (Lead → Sửa hồ sơ hoặc Khách hàng → Sửa) rồi làm lại.";
        /* No field errors on purpose: every screen (create form, issue, confirm) then shows this sentence. */
        throw new ProblemException(422, cau, Map.of(), MA_THIEU_THONG_TIN);
    }

    /** profile_data key of the ID card issue date (ISO yyyy-MM-dd). No column exists for it. */
    static final String KHOA_NGAY_CAP_CCCD = "ngayCapCccd";

    /** ID card issue date; null when none or unreadable. */
    public LocalDate ngayCapCccd(Customer k) {
        if (k == null || k.getProfileData() == null || k.getProfileData().isBlank()) return null;
        try {
            var v = json.readTree(k.getProfileData()).get(KHOA_NGAY_CAP_CCCD);
            return v == null || !v.isTextual() ? null : LocalDate.parse(v.asText());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Sets the ID card issue date. {@code nhap} null = keep, blank = clear, otherwise yyyy-MM-dd
     * not in the future.
     *
     * @return [old, new] for change history, or null when nothing changed
     */
    public String[] ganNgayCapCccd(Customer k, String nhap, String truong) {
        if (nhap == null) return null;
        LocalDate moi = null;
        if (!nhap.isBlank()) {
            try {
                moi = LocalDate.parse(nhap.trim());
            } catch (java.time.format.DateTimeParseException e) {
                throw ProblemException.field(400, "Ngày cấp chưa hợp lệ.", truong, "Ngày không hợp lệ.");
            }
            if (moi.isAfter(LocalDate.now(VN))) {
                throw ProblemException.field(400, "Ngày cấp chưa hợp lệ.", truong, "Ngày cấp không được sau hôm nay.");
            }
        }
        LocalDate cu = ngayCapCccd(k);
        if (Objects.equals(cu, moi)) return null;
        try {
            var goc = k.getProfileData() == null || k.getProfileData().isBlank()
                    ? json.createObjectNode()
                    : (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(k.getProfileData());
            if (moi == null) goc.remove(KHOA_NGAY_CAP_CCCD);
            else goc.put(KHOA_NGAY_CAP_CCCD, moi.toString());
            k.setProfileData(json.writeValueAsString(goc));
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được hồ sơ khách " + k.getId(), e);
        }
        DateTimeFormatter f = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        return new String[]{cu == null ? null : cu.format(f), moi == null ? null : moi.format(f)};
    }

    /* ════════════════════════ Customer ID number (CCCD) ════════════════════════ */

    /** Full ID number, decrypted — only for printing the contract. null when none / unreadable. */
    public String cccd(Customer k) {
        return k == null ? null : pii.giaiMa(k.getIdentityNumberEncrypted());
    }

    /** Last 4 digits for display; the full number never goes to the screen. */
    public String cccdCuoi4(Customer k) {
        String so = cccd(k);
        return so == null || so.length() < 4 ? null : so.substring(so.length() - 4);
    }

    /**
     * Sets the customer's ID number. {@code nhap} null or blank = keep the current one. Changing a
     * number already on file needs a reason (SYS-06). The same number on another active profile of
     * the tenant is refused (unique index on identity_lookup_hash).
     *
     * @return [old, new] masked for change history, or null when nothing changed
     */
    public String[] ganCccd(Customer k, String nhap, String lyDo, String truong, String truongLyDo) {
        String so = normalizeIdNumber(nhap);
        if (so == null) return null;
        if (!isValidIdNumber(so)) throw ProblemException.field(400, "CCCD / hộ chiếu chưa hợp lệ.", truong, MSG_ID_NUMBER);
        String cu = cccd(k);
        if (so.equals(cu)) return null;
        if (cu != null && trimToNull(lyDo) == null) {
            throw new ProblemException(400, "Cần lý do khi sửa thông tin định danh.",
                    Map.of(truongLyDo, List.of("Ghi lý do sửa CCCD.")), MA_LY_DO);
        }
        String bam = pii.bam(so);
        List<?> trung = em.createQuery("select c.customerCode from Customer c where c.tenant.id = :t "
                        + "and c.identityLookupHash = :h and c.id <> :id")
                .setParameter("t", k.getTenant().getId()).setParameter("h", bam).setParameter("id", k.getId())
                .setMaxResults(1).getResultList();
        if (!trung.isEmpty()) {
            throw ProblemException.field(409, "CCCD trùng hồ sơ khác.", truong,
                    "CCCD này đã có ở hồ sơ " + trung.get(0) + ".");
        }
        k.setIdentityNumberEncrypted(pii.maHoa(so));
        k.setIdentityLookupHash(bam);
        return new String[]{cu == null ? null : "••••" + cu.substring(cu.length() - 4), "••••" + so.substring(so.length() - 4)};
    }

    public static final String MSG_ID_NUMBER = "Số CCCD / hộ chiếu chỉ gồm chữ và số, 6–20 ký tự.";

    /** ID number as stored: no spaces, dots or dashes, upper case (passports carry letters). Blank → null. */
    public static String normalizeIdNumber(String input) {
        if (input == null) return null;
        String s = input.replaceAll("[\\s.\\-]", "").toUpperCase(java.util.Locale.ROOT);
        return s.isEmpty() ? null : s;
    }

    /** A CCCD (12 digits), an old ID card (9 digits) or a passport number: letters and digits, 6–20 characters. */
    public static boolean isValidIdNumber(String normalized) {
        return normalized != null && normalized.matches("[A-Z0-9]{6,20}");
    }

    /** Active customer of the tenant holding this ID number, or null. */
    public Customer findByIdNumber(Long tenantId, String input) {
        String so = normalizeIdNumber(input);
        if (!isValidIdNumber(so)) return null;
        return em.createQuery("select c from Customer c where c.tenant.id = :t and c.identityLookupHash = :h "
                        + "and c.archivedAt is null order by c.id", Customer.class)
                .setParameter("t", tenantId).setParameter("h", pii.bam(so))
                .setMaxResults(1).getResultStream().findFirst().orElse(null);
    }

    /* ════════════════════════ SYS-01 — trùng SĐT ════════════════════════ */

    /** SĐT dạng lưu: bỏ khoảng trắng, chấm, gạch, ngoặc. Rỗng → null. */
    public static String chuanHoaSdt(String sdt) {
        if (sdt == null) return null;
        String s = sdt.replaceAll("[\\s.\\-()]", "");
        return s.isEmpty() ? null : s;
    }

    /** Hồ sơ đang dùng có cùng SĐT trong công ty, bỏ qua {@code boQuaId}. */
    public List<Customer> trungSdt(Long tenantId, String sdt, Long boQuaId) {
        String s = chuanHoaSdt(sdt);
        if (s == null) return List.of();
        var q = em.createQuery("select c from Customer c where c.tenant.id = :t and c.phone = :p "
                        + "and c.archivedAt is null" + (boQuaId != null ? " and c.id <> :b" : "")
                        + " order by c.id", Customer.class)
                .setParameter("t", tenantId)
                .setParameter("p", s);
        if (boQuaId != null) q.setParameter("b", boQuaId);
        return q.setMaxResults(20).getResultList();
    }

    /**
     * Chặn tạo hồ sơ mới trùng SĐT khi người tạo chưa chọn "người khác".
     *
     * @return true nếu có trùng và người tạo đã xác nhận là người khác (để ghi nhật ký)
     */
    public boolean yeuCauXacNhanTrung(Long tenantId, String sdt, Long boQuaId, boolean nguoiKhac, String lyDo,
                                      String truongSdt, String truongLyDo) {
        List<Customer> trung = trungSdt(tenantId, sdt, boQuaId);
        if (trung.isEmpty()) return false;
        if (!nguoiKhac) {
            Customer dau = trung.get(0);
            throw new ProblemException(409, "Số điện thoại đã có hồ sơ khác.",
                    Map.of(truongSdt, List.of("Số này đang thuộc " + trung.size() + " hồ sơ (vd. "
                            + dau.getCustomerCode() + " · " + dau.getFullName()
                            + "). Chọn đúng người này, hoặc xác nhận là người khác và ghi lý do.")),
                    MA_TRUNG);
        }
        if (trimToNull(lyDo) == null) {
            throw new ProblemException(400, "Cần lý do khi tạo hồ sơ trùng SĐT.",
                    Map.of(truongLyDo, List.of("Ghi lý do đây là người khác (vd. con dùng SĐT của mẹ).")), MA_LY_DO);
        }
        return true;
    }

    /**
     * Dò trùng cho màn tạo khách: khách trong phạm vi hiện đủ, ngoài phạm vi chỉ họ tên + SĐT che
     * (SYS-10). Không cần quyền tra cứu riêng: người đang tạo hồ sơ vốn được biết số này đã có người dùng.
     */
    @Transactional(readOnly = true)
    public List<HoSoKhachViews.KhachTimThay> xemTrung(String sdt, Long boQuaId) {
        TenantUserPrincipal p = principal();
        CustomerReach reach = scope.reachForRead(p);
        List<HoSoKhachViews.KhachTimThay> out = new ArrayList<>();
        for (Customer c : trungSdt(p.getActiveTenantId(), sdt, boQuaId)) {
            out.add(khachTimThay(c, trongTamVoi(p, reach, c.getId())));
        }
        return out;
    }

    /* ════════════════════════ SYS-10 — tra cứu toàn công ty ════════════════════════ */

    /**
     * Tìm theo tên / SĐT / mã trong toàn công ty (không bao giờ ra ngoài tenant). Cần quyền tra
     * cứu ({@code CUSTOMER_SEARCH}, hoặc mã cũ {@code CUSTOMER_LOOKUP}) ở đâu đó; không có thì chỉ
     * tìm trong phạm vi đọc của mình.
     */
    @Transactional(readOnly = true)
    public List<HoSoKhachViews.KhachTimThay> traCuu(String q) {
        TenantUserPrincipal p = principal();
        String tu = trimToNull(q);
        if (tu == null || tu.length() < 2) return List.of();
        CustomerReach reach = scope.reachForRead(p);
        boolean toanCongTy = scope.canLookupAcrossBranches(p) || p.getPermissions().contains(MaQuyenSrs.CUSTOMER_SEARCH);
        String sdt = chuanHoaSdt(tu);
        boolean theoSo = sdt != null && sdt.matches("\\d{4,}");
        var tv = em.createQuery("select c from Customer c where c.tenant.id = :t and ("
                        + "vfl_fold(c.fullName) like vfl_fold(:ten) or c.customerCode = :ma"
                        + (theoSo ? " or c.phone like :sdt" : "")
                        + ") order by c.archivedAt nulls first, c.id desc", Customer.class)
                .setParameter("t", p.getActiveTenantId())
                .setParameter("ten", "%" + tu.toLowerCase() + "%")
                .setParameter("ma", tu.toUpperCase());
        if (theoSo) tv.setParameter("sdt", "%" + sdt + "%");
        List<Customer> tim = tv.setMaxResults(60).getResultList();
        List<HoSoKhachViews.KhachTimThay> out = new ArrayList<>();
        for (Customer c : tim) {
            boolean thay = trongTamVoi(p, reach, c.getId());
            if (!thay && !toanCongTy) continue;
            out.add(khachTimThay(c, thay));
            if (out.size() >= 20) break;
        }
        return out;
    }

    /** SĐT che một phần: giữ 3 số đầu và 2 số cuối. */
    public static String cheSdt(String sdt) {
        if (sdt == null) return null;
        int n = sdt.length();
        if (n <= 5) return "*".repeat(n);
        return sdt.substring(0, 3) + "*".repeat(n - 5) + sdt.substring(n - 2);
    }

    /** Khách có hồ sơ / lead / đơn tại một trong các CLB này không. {@code null} = mọi CLB. */
    public boolean thuocCacClb(Long tenantId, Long khachId, Collection<Long> clb) {
        if (clb == null) return true;
        if (clb.isEmpty()) return false;
        Object r = em.createNativeQuery("select (exists (select 1 from customer_branches cb where cb.tenant_id = :t "
                        + "  and cb.customer_id = :c and cb.archived_at is null and cb.branch_id in (:b))"
                        + " or exists (select 1 from leads l where l.tenant_id = :t and l.customer_id = :c and l.branch_id in (:b))"
                        + " or exists (select 1 from orders o where o.tenant_id = :t and o.customer_id = :c and o.branch_id in (:b)))")
                .setParameter("t", tenantId)
                .setParameter("c", khachId)
                .setParameter("b", clb)
                .getSingleResult();
        return Boolean.TRUE.equals(r);
    }

    /* ════════════════════════ SYS-06 — sửa định danh ════════════════════════ */

    /** Khách đã có hợp đồng ký (người trả tiền hoặc người dùng gói). */
    public boolean khoaTen(Long tenantId, Long khachId) {
        Object r = em.createNativeQuery("select exists (select 1 from contracts ct join orders o on o.id = ct.order_id "
                        + "where ct.tenant_id = :t and (ct.signed_at is not null or ct.status in ('signed', 'terminated')) "
                        + "and (o.customer_id = :c or exists (select 1 from order_items oi "
                        + "  join order_item_participants p on p.order_item_id = oi.id "
                        + "  where oi.order_id = o.id and p.customer_id = :c)))")
                .setParameter("t", tenantId)
                .setParameter("c", khachId)
                .getSingleResult();
        return Boolean.TRUE.equals(r);
    }

    /**
     * SĐT, ngày sinh, email, địa chỉ: đổi một giá trị ĐANG CÓ thì bắt buộc lý do. Điền ô trống
     * không cần lý do (sửa hồ sơ mới tạo không bị làm khó).
     *
     * @param doi tên trường → {cũ, mới}
     */
    public static void kiemTraLyDo(Map<String, Object[]> doi, String lyDo, String truongLyDo) {
        List<String> can = new ArrayList<>();
        doi.forEach((truong, cuMoi) -> {
            Object cu = cuMoi[0];
            Object moi = cuMoi[1];
            if (cu != null && !(cu instanceof String s && s.isBlank()) && !Objects.equals(cu, moi)) can.add(truong);
        });
        if (!can.isEmpty() && trimToNull(lyDo) == null) {
            throw new ProblemException(400, "Cần lý do khi sửa thông tin định danh.",
                    Map.of(truongLyDo, List.of("Ghi lý do sửa " + String.join(", ", can) + ".")), MA_LY_DO);
        }
    }

    /** Kết quả xử lý đổi họ tên. */
    public enum DoiTen { KHONG_DOI, DA_GHI, CHO_DUYET }

    /**
     * Đổi họ tên theo SYS-06. Chưa có hợp đồng ký → ghi thẳng. Đã có → cần lý do; người có quyền
     * duyệt thì ghi thẳng (có nhật ký), người khác thì tạo yêu cầu chờ duyệt và họ tên giữ nguyên.
     */
    public DoiTen doiHoTen(Customer khach, String tenMoi, String lyDo, String truongLyDo) {
        String moi = trimToNull(tenMoi);
        if (moi == null || moi.equals(khach.getFullName())) return DoiTen.KHONG_DOI;
        Long tenantId = khach.getTenant().getId();
        if (!khoaTen(tenantId, khach.getId())) {
            khach.setFullName(moi);
            return DoiTen.DA_GHI;
        }
        if (trimToNull(lyDo) == null) {
            throw new ProblemException(400, "Họ tên đã khoá vì khách có hợp đồng đã ký — cần lý do.",
                    Map.of(truongLyDo, List.of("Ghi lý do đổi họ tên.")), MA_LY_DO);
        }
        TenantUserPrincipal p = principal();
        String cu = khach.getFullName();
        if (duyetDuoc(p, MaQuyenSrs.CUSTOMER_NAME_EDIT_APPROVE, tenantId, khach.getId())) {
            khach.setFullName(moi);
            audit.log("Customer", khach.getId(), "NAME_CHANGE_DIRECT",
                    Map.of("fullName", cu), Map.of("fullName", moi, "reason", lyDo.trim()));
            return DoiTen.DA_GHI;
        }
        // Một yêu cầu chờ mỗi khách: yêu cầu mới thay yêu cầu cũ.
        for (CustomerChangeRequest cuReq : yeuCauCho(tenantId, khach.getId())) {
            cuReq.setStatus("cancelled");
            cuReq.setDecidedAt(OffsetDateTime.now());
            cuReq.setDecisionNote("Thay bằng yêu cầu mới");
        }
        em.flush();
        CustomerChangeRequest req = CustomerChangeRequest.builder()
                .tenantId(tenantId)
                .customerId(khach.getId())
                .fieldName(CustomerChangeRequest.HO_TEN)
                .oldValue(cu)
                .newValue(moi)
                .reason(lyDo.trim())
                .status("pending")
                .requestedBy(p.getUserId())
                .build();
        em.persist(req);
        audit.log("CustomerChangeRequest", req.getId(), "NAME_CHANGE_REQUESTED",
                Map.of("customerId", khach.getId(), "fullName", cu), Map.of("fullName", moi, "reason", lyDo.trim()));
        return DoiTen.CHO_DUYET;
    }

    private List<CustomerChangeRequest> yeuCauCho(Long tenantId, Long khachId) {
        return em.createQuery("select r from CustomerChangeRequest r where r.tenantId = :t and r.customerId = :c "
                        + "and r.fieldName = :f and r.status = 'pending'", CustomerChangeRequest.class)
                .setParameter("t", tenantId)
                .setParameter("c", khachId)
                .setParameter("f", CustomerChangeRequest.HO_TEN)
                .getResultList();
    }

    /** Yêu cầu đổi tên đang chờ mà người xem duyệt được. */
    @Transactional(readOnly = true)
    public List<HoSoKhachViews.YeuCauDoiTen> yeuCauChoDuyet() {
        TenantUserPrincipal p = principal();
        Long tenantId = p.getActiveTenantId();
        List<CustomerChangeRequest> all = em.createQuery("select r from CustomerChangeRequest r where r.tenantId = :t "
                        + "and r.status = 'pending' order by r.requestedAt", CustomerChangeRequest.class)
                .setParameter("t", tenantId)
                .setMaxResults(200)
                .getResultList();
        List<CustomerChangeRequest> cuaToi = all.stream()
                .filter(r -> duyetDuoc(p, MaQuyenSrs.CUSTOMER_NAME_EDIT_APPROVE, tenantId, r.getCustomerId()))
                .toList();
        return yeuCauViews(tenantId, cuaToi);
    }

    @Transactional
    public HoSoKhachViews.YeuCauDoiTen duyetDoiTen(Long yeuCauId, HoSoKhachViews.DuyetDoiTen in) {
        TenantUserPrincipal p = principal();
        Long tenantId = p.getActiveTenantId();
        CustomerChangeRequest r = em.find(CustomerChangeRequest.class, yeuCauId, LockModeType.PESSIMISTIC_WRITE);
        if (r == null || !r.getTenantId().equals(tenantId)) throw new ResourceNotFoundException("CustomerChangeRequest", yeuCauId);
        if (!duyetDuoc(p, MaQuyenSrs.CUSTOMER_NAME_EDIT_APPROVE, tenantId, r.getCustomerId())) {
            throw new ProblemException(403, "Bạn không có quyền duyệt đổi họ tên ở CLB của khách này.");
        }
        if (!"pending".equals(r.getStatus())) {
            throw new ProblemException(409, "Yêu cầu đã được xử lý.");
        }
        boolean dongY = Boolean.TRUE.equals(in.dongY());
        String ghiChu = trimToNull(in.ghiChu());
        if (!dongY && ghiChu == null) {
            throw new ProblemException(400, "Cần lý do từ chối.", Map.of("ghiChu", List.of("Ghi lý do từ chối.")), MA_LY_DO);
        }
        r.setStatus(dongY ? "approved" : "rejected");
        r.setDecidedBy(p.getUserId());
        r.setDecidedAt(OffsetDateTime.now());
        r.setDecisionNote(ghiChu);
        if (dongY) {
            Customer khach = khach(tenantId, r.getCustomerId());
            String cu = khach.getFullName();
            khach.setFullName(r.getNewValue());
            audit.log("Customer", khach.getId(), "NAME_CHANGE_APPROVED",
                    Map.of("fullName", cu), Map.of("fullName", r.getNewValue(), "requestId", r.getId()));
        } else {
            audit.log("CustomerChangeRequest", r.getId(), "NAME_CHANGE_REJECTED", null, Map.of("note", ghiChu));
        }
        em.flush();
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("doi_ten", r.getId());
        return yeuCauViews(tenantId, List.of(r)).get(0);
    }

    /* ════════════════════════ SYS-07 — đồng ý ════════════════════════ */

    /** Ghi một lần đồng ý / rút lại. Đồng ý tiếp thị giữ {@code customers.marketing_consent_at} khớp. */
    public void ghiDongY(Customer khach, String loai, boolean dongY, String mucDich, String ghiChu, String nguon) {
        if (!CustomerConsent.DU_LIEU.equals(loai) && !CustomerConsent.TIEP_THI.equals(loai)) {
            throw new ProblemException(400, "Loại đồng ý không hợp lệ.", Map.of("loai", List.of("Chọn loại đồng ý.")), null);
        }
        CustomerConsent hienTai = dongYMoiNhat(khach.getTenant().getId(), khach.getId(), loai);
        if (hienTai != null && hienTai.getGranted() == dongY) return; // không đổi gì
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        OffsetDateTime luc = OffsetDateTime.now();
        em.persist(CustomerConsent.builder()
                .tenantId(khach.getTenant().getId())
                .customerId(khach.getId())
                .consentType(loai)
                .granted(dongY)
                .purpose(trimToNull(mucDich))
                .note(trimToNull(ghiChu))
                .source(nguon)
                .recordedBy(p == null ? null : p.getUserId())
                .recordedAt(luc)
                .build());
        if (CustomerConsent.TIEP_THI.equals(loai)) khach.setMarketingConsentAt(dongY ? luc : null);
        audit.log("Customer", khach.getId(), dongY ? "CONSENT_GRANTED" : "CONSENT_WITHDRAWN",
                null, Map.of("type", loai, "source", nguon == null ? "" : nguon));
    }

    private CustomerConsent dongYMoiNhat(Long tenantId, Long khachId, String loai) {
        return em.createQuery("select c from CustomerConsent c where c.tenantId = :t and c.customerId = :k "
                        + "and c.consentType = :l order by c.recordedAt desc, c.id desc", CustomerConsent.class)
                .setParameter("t", tenantId)
                .setParameter("k", khachId)
                .setParameter("l", loai)
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
    }

    @Transactional
    public HoSoKhachViews.HoSoSrs ghiDongY(Long khachId, HoSoKhachViews.GhiDongY in) {
        Customer khach = khachGhiDuoc(khachId);
        if (in.dongY() == null) {
            throw new ProblemException(400, "Chọn đồng ý hay không.", Map.of("dongY", List.of("Chọn đồng ý hay không.")), null);
        }
        ghiDongY(khach, in.loai(), in.dongY(), in.mucDich(), in.ghiChu(), "khach-hang");
        em.flush();
        return hoSoSrs(khach);
    }

    /* ════════════════════════ SYS-08 — giám hộ ════════════════════════ */

    /** Tuổi tròn tại hôm nay (giờ Việt Nam); null khi chưa có ngày sinh. */
    public static Integer tuoi(LocalDate ngaySinh) {
        if (ngaySinh == null) return null;
        return Period.between(ngaySinh, LocalDate.now(VN)).getYears();
    }

    public static boolean duoi18(Customer c) {
        Integer t = tuoi(c.getDateOfBirth());
        return t != null && t < TUOI_TRUONG_THANH;
    }

    @Transactional
    public HoSoKhachViews.HoSoSrs ganGiamHo(Long khachId, HoSoKhachViews.GanGiamHo in) {
        Customer khach = khachGhiDuoc(khachId);
        Long tenantId = khach.getTenant().getId();
        Long giamHoId = parseId(in.nguoiGiamHoId());
        Long cu = khach.getGuardianCustomerId();
        String tenCu = khach.getGuardianName();
        if (giamHoId == null) {
            khach.setGuardianCustomerId(null);
            setGuardianDetails(khach, in.hoTen(), in.soDienThoai(), in.cccd(), in.quanHe());
        } else {
            if (giamHoId.equals(khachId)) {
                throw loiTruong("nguoiGiamHoId", "Người giám hộ phải là người khác.");
            }
            Customer gh = em.find(Customer.class, giamHoId);
            if (gh == null || !gh.getTenant().getId().equals(tenantId)) {
                throw loiTruong("nguoiGiamHoId", "Không tìm thấy hồ sơ người giám hộ.");
            }
            if (gh.getArchivedAt() != null) throw loiTruong("nguoiGiamHoId", "Hồ sơ người giám hộ đã ngừng dùng.");
            if (duoi18(gh)) throw loiTruong("nguoiGiamHoId", "Người giám hộ phải đủ 18 tuổi.");
            String quanHe = trimToNull(in.quanHe());
            if (quanHe != null && quanHe.length() > 30) throw loiTruong("quanHe", "Quan hệ tối đa 30 ký tự.");
            khach.setGuardianCustomerId(giamHoId);
            khach.setGuardianRelation(quanHe);
            setGuardianDetails(khach, null, null, null, quanHe);
        }
        java.util.Map<String, Object> truoc = new java.util.LinkedHashMap<>();
        if (cu != null) truoc.put("guardianCustomerId", cu);
        if (tenCu != null) truoc.put("guardianName", tenCu);
        java.util.Map<String, Object> sau = new java.util.LinkedHashMap<>();
        if (giamHoId != null) sau.put("guardianCustomerId", giamHoId);
        if (khach.getGuardianName() != null) sau.put("guardianName", khach.getGuardianName());
        audit.log("Customer", khachId, "GUARDIAN_SET", truoc.isEmpty() ? null : truoc, sau.isEmpty() ? null : sau);
        closeGuardianReminders(khach);
        em.flush();
        return hoSoSrs(khach);
    }

    /**
     * Người trả tiền của HỢP ĐỒNG: không ngừng dùng. 18/12/2026: dưới 18 tuổi không còn bị chặn — thiếu người giám
     * hộ được nhắc ở {@link #thieuThongTinHopDong} và hồ sơ khách.
     */
    public void kiemTraNguoiTraTien(Long tenantId, Long khachId, String truong) {
        Customer c = em.find(Customer.class, khachId);
        if (c == null || !c.getTenant().getId().equals(tenantId)) {
            throw new ProblemException(400, "Không tìm thấy khách.", Map.of(truong, List.of("Không tìm thấy khách.")), null);
        }
        if (c.getArchivedAt() != null) {
            throw new ProblemException(409, "Hồ sơ khách đã ngừng dùng.",
                    Map.of(truong, List.of("Hồ sơ " + c.getCustomerCode() + " đã ngừng dùng, chọn hồ sơ đang dùng.")), MA_NGUNG_DUNG);
        }
    }

    /**
     * Người đi kèm MỚI dưới 18 tuổi, tạo ngay lúc lập hợp đồng Family: chưa có hồ sơ nên không gắn giám hộ
     * trước được — lấy người mua hợp đồng làm người giám hộ. Người mua chưa đủ 18 tuổi thì bỏ qua: hồ sơ
     * người đi kèm báo thiếu người giám hộ.
     */
    public void ganNguoiMuaLamGiamHo(Long khachId, Long nguoiMuaId) {
        if (nguoiMuaId == null || nguoiMuaId.equals(khachId)) return;
        Customer khach = em.find(Customer.class, khachId);
        Customer nguoiMua = em.find(Customer.class, nguoiMuaId);
        if (khach == null || nguoiMua == null || !duoi18(khach) || khach.getGuardianCustomerId() != null) return;
        if (!nguoiMua.getTenant().getId().equals(khach.getTenant().getId())
                || nguoiMua.getArchivedAt() != null || duoi18(nguoiMua)) return;
        khach.setGuardianCustomerId(nguoiMuaId);
        audit.log("Customer", khachId, "GUARDIAN_SET", null, Map.of("guardianCustomerId", nguoiMuaId));
        em.flush();
    }

    /** Has a guardian: a linked profile or typed details. */
    public static boolean hasGuardian(Customer c) {
        return c.getGuardianCustomerId() != null || c.getGuardianName() != null;
    }

    /** Under 18 (date of birth known) and no guardian yet: shown as a reminder, never refused. */
    public static boolean needsGuardian(Customer c) {
        return c != null && duoi18(c) && !hasGuardian(c);
    }

    /**
     * Stores the guardian typed on the child's profile. Name blank → all typed details cleared. ID number blank
     * keeps the stored one (the screen only shows its last 4 characters).
     */
    public void setGuardianDetails(Customer c, String hoTen, String soDienThoai, String cccd, String quanHe) {
        setGuardianDetails(c, hoTen, soDienThoai, cccd, quanHe, "hoTen", "soDienThoai", "cccd", "quanHe");
    }

    /** Same, with the request's own field names for the errors (name, phone, ID number, relation). */
    public void setGuardianDetails(Customer c, String hoTen, String soDienThoai, String cccd, String quanHe,
                                   String fName, String fPhone, String fId, String fRelation) {
        String ten = trimToNull(hoTen);
        if (ten == null) {
            c.setGuardianName(null);
            c.setGuardianPhone(null);
            c.setGuardianIdNumberEncrypted(null);
            if (c.getGuardianCustomerId() == null) c.setGuardianRelation(null);
            return;
        }
        ProblemException.Errors errors = new ProblemException.Errors();
        if (ten.length() > 150) errors.add(fName, "Họ tên tối đa 150 ký tự.");
        String sdt = trimToNull(soDienThoai) == null ? null : vn.vfl.crm.service.crm.lead.LeadFlow.chuanHoaSdt(soDienThoai);
        if (sdt != null && !vn.vfl.crm.service.crm.lead.LeadFlow.sdtHopLe(sdt)) {
            errors.add(fPhone, "SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.");
        }
        String so = normalizeIdNumber(cccd);
        if (so != null && !isValidIdNumber(so)) errors.add(fId, MSG_ID_NUMBER);
        String qh = trimToNull(quanHe);
        if (qh != null && qh.length() > 30) errors.add(fRelation, "Quan hệ tối đa 30 ký tự.");
        errors.throwIfAny("Thông tin người giám hộ chưa hợp lệ.");
        c.setGuardianName(ten);
        c.setGuardianPhone(sdt);
        if (so != null) c.setGuardianIdNumberEncrypted(pii.maHoa(so));
        c.setGuardianRelation(qh);
    }

    /** Title of the lead task that reminds the seller to add the guardian (18/12/2026). */
    public static final String GUARDIAN_TASK_TITLE = "Bổ sung thông tin người giám hộ (khách dưới 18 tuổi)";

    /**
     * After a contract for a customer under 18 with no guardian: a task on the lead for its Sale (else the
     * contract's first seller), shown in their "Việc của tôi", due in 3 days. One open task per lead; closed by {@link #closeGuardianReminders}.
     */
    public void remindGuardian(vn.vfl.crm.entity.customer.Lead lead, Long sellerEmployeeId, Long userId) {
        if (lead == null) return;
        // The lead's Sale; a lead made from the contract form may have none, then the contract's seller.
        vn.vfl.crm.entity.platform.Employee assignee = lead.getAssignedSale() != null ? lead.getAssignedSale()
                : sellerEmployeeId == null ? null : em.getReference(vn.vfl.crm.entity.platform.Employee.class, sellerEmployeeId);
        if (assignee == null) return;
        Number open = (Number) em.createNativeQuery("select count(*) from lead_tasks where lead_id = :l "
                        + "and status = 'open' and title = :t")
                .setParameter("l", lead.getId()).setParameter("t", GUARDIAN_TASK_TITLE).getSingleResult();
        if (open.longValue() > 0) return;
        vn.vfl.crm.entity.platform.User by = userId == null ? null
                : em.getReference(vn.vfl.crm.entity.platform.User.class, userId);
        em.persist(vn.vfl.crm.entity.customer.LeadTask.builder()
                .tenant(lead.getTenant())
                .lead(lead)
                .title(GUARDIAN_TASK_TITLE)
                .note("Khách chưa đủ 18 tuổi, hợp đồng đã lập. Ghi họ tên, SĐT, CCCD và quan hệ của người giám hộ "
                        + "ở hồ sơ khách (hoặc hồ sơ mở rộng của lead).")
                .dueAt(OffsetDateTime.now().plusDays(3))
                .assignedEmployee(assignee)
                .status("open")
                .createdBy(by)
                .build());
    }

    /** The customer now has a guardian: their open reminder tasks are marked done. */
    public void closeGuardianReminders(Customer c) {
        if (c == null || !hasGuardian(c)) return;
        em.createNativeQuery("""
                        update lead_tasks set status = 'done', done_at = now(), updated_at = now()
                         where status = 'open' and title = :t
                           and lead_id in (select id from leads where customer_id = :k)""")
                .setParameter("t", GUARDIAN_TASK_TITLE).setParameter("k", c.getId()).executeUpdate();
    }

    /** The guardian as shown on screens and printed on the contract; null when none. */
    public HoSoKhachViews.GiamHo guardianView(Customer khach) {
        if (khach == null) return null;
        if (khach.getGuardianCustomerId() != null) {
            Customer gh = em.find(Customer.class, khach.getGuardianCustomerId());
            if (gh != null) {
                return new HoSoKhachViews.GiamHo(String.valueOf(gh.getId()), gh.getCustomerCode(), gh.getFullName(),
                        gh.getPhone(), khach.getGuardianRelation(), cccdCuoi4(gh));
            }
        }
        if (khach.getGuardianName() == null) return null;
        String so = pii.giaiMa(khach.getGuardianIdNumberEncrypted());
        return new HoSoKhachViews.GiamHo(null, null, khach.getGuardianName(), khach.getGuardianPhone(),
                khach.getGuardianRelation(), so == null || so.length() < 4 ? null : so.substring(so.length() - 4));
    }

    /** Full guardian ID number, decrypted — only for printing the contract. */
    public String guardianIdNumber(Customer khach) {
        if (khach == null) return null;
        if (khach.getGuardianCustomerId() != null) {
            Customer gh = em.find(Customer.class, khach.getGuardianCustomerId());
            return gh == null ? null : cccd(gh);
        }
        return pii.giaiMa(khach.getGuardianIdNumberEncrypted());
    }

    /* ════════════════════════ SYS-11 — ngừng dùng ════════════════════════ */

    public boolean conGoi(Long tenantId, Long khachId) {
        Object r = em.createNativeQuery("select exists (select 1 from memberships m "
                        + "join order_items oi on oi.id = m.order_item_id join orders o on o.id = oi.order_id "
                        + "where m.tenant_id = :t and m.status in ('pending', 'scheduled', 'active', 'frozen') "
                        + "and (o.customer_id = :c or exists (select 1 from membership_participants mp "
                        + "  where mp.membership_id = m.id and mp.customer_id = :c)))")
                .setParameter("t", tenantId)
                .setParameter("c", khachId)
                .getSingleResult();
        return Boolean.TRUE.equals(r);
    }

    @Transactional
    public HoSoKhachViews.HoSoSrs ngungDung(Long khachId, HoSoKhachViews.LenhNgungDung in) {
        TenantUserPrincipal p = principal();
        Long tenantId = p.getActiveTenantId();
        Customer khach = khachGhiDuoc(khachId);
        em.lock(khach, LockModeType.PESSIMISTIC_WRITE);
        if (!duyetDuoc(p, MaQuyenSrs.CUSTOMER_DEACTIVATE, tenantId, khachId)) {
            throw new ProblemException(403, "Bạn không có quyền ngừng dùng hồ sơ ở CLB của khách này.");
        }
        if (khach.getArchivedAt() != null) throw new ProblemException(409, "Hồ sơ đã ngừng dùng.");
        String lyDo = trimToNull(in.lyDo());
        Long giuLaiId = parseId(in.giuLaiId());
        ProblemException.Errors errors = new ProblemException.Errors();
        if (lyDo == null) errors.add("lyDo", "Ghi lý do ngừng dùng.");
        if (giuLaiId == null) errors.add("giuLaiId", "Chọn hồ sơ được giữ lại.");
        else if (giuLaiId.equals(khachId)) errors.add("giuLaiId", "Hồ sơ giữ lại phải là hồ sơ khác.");
        errors.throwIfAny("Thông tin chưa hợp lệ.");
        Customer giuLai = em.find(Customer.class, giuLaiId);
        if (giuLai == null || !giuLai.getTenant().getId().equals(tenantId) || giuLai.getArchivedAt() != null) {
            throw loiTruong("giuLaiId", "Hồ sơ giữ lại không tồn tại hoặc đã ngừng dùng.");
        }
        if (conGoi(tenantId, khachId)) {
            throw new ProblemException(409, "Hồ sơ còn gói đang hiệu lực, tạm khoá hoặc chờ kích hoạt.", null, MA_CON_GOI);
        }
        khach.setArchivedAt(OffsetDateTime.now());
        khach.setArchivedReason(lyDo);
        khach.setArchivedBy(p.getUserId());
        khach.setKeptCustomerId(giuLaiId);
        audit.log("Customer", khachId, "DEACTIVATE", null,
                Map.of("keptCustomerId", giuLaiId, "reason", lyDo));
        em.flush();
        return hoSoSrs(khach);
    }

    /* ════════════════════════ Đọc phần SRS của hồ sơ ════════════════════════ */

    @Transactional(readOnly = true)
    public HoSoKhachViews.HoSoSrs hoSoSrs(Long khachId) {
        TenantUserPrincipal p = principal();
        CustomerReach reach = scope.requireReadReach(p);
        Customer khach = khach(p.getActiveTenantId(), khachId);
        scope.requireCustomerInReach(p, khachId, reach, CustomerScopeResolver.PERM_READ);
        return hoSoSrs(khach);
    }

    private HoSoKhachViews.HoSoSrs hoSoSrs(Customer khach) {
        TenantUserPrincipal p = principal();
        Long tenantId = khach.getTenant().getId();
        Long id = khach.getId();

        List<CustomerConsent> dongY = em.createQuery("select c from CustomerConsent c where c.tenantId = :t "
                        + "and c.customerId = :k order by c.recordedAt desc, c.id desc", CustomerConsent.class)
                .setParameter("t", tenantId).setParameter("k", id).setMaxResults(50).getResultList();
        Set<Long> userIds = new LinkedHashSet<>();
        dongY.forEach(c -> { if (c.getRecordedBy() != null) userIds.add(c.getRecordedBy()); });
        if (khach.getArchivedBy() != null) userIds.add(khach.getArchivedBy());
        Map<Long, String> ten = tenNguoiDung(userIds);

        HoSoKhachViews.TrangThaiDongY duLieu = null;
        HoSoKhachViews.TrangThaiDongY tiepThi = null;
        List<HoSoKhachViews.DongDongY> lichSu = new ArrayList<>();
        for (CustomerConsent c : dongY) {
            HoSoKhachViews.TrangThaiDongY tt = new HoSoKhachViews.TrangThaiDongY(
                    c.getGranted(), iso(c.getRecordedAt()), ten.get(c.getRecordedBy()));
            if (duLieu == null && CustomerConsent.DU_LIEU.equals(c.getConsentType())) duLieu = tt;
            if (tiepThi == null && CustomerConsent.TIEP_THI.equals(c.getConsentType())) tiepThi = tt;
            lichSu.add(new HoSoKhachViews.DongDongY(String.valueOf(c.getId()), c.getConsentType(), c.getGranted(),
                    c.getPurpose(), c.getSource(), c.getNote(), ten.get(c.getRecordedBy()), iso(c.getRecordedAt())));
        }
        if (tiepThi == null && khach.getMarketingConsentAt() != null) {
            tiepThi = new HoSoKhachViews.TrangThaiDongY(true, iso(khach.getMarketingConsentAt()), null);
        }

        HoSoKhachViews.GiamHo giamHo = guardianView(khach);
        List<HoSoKhachViews.KhachRutGon> duocGiamHo = em.createQuery("select c from Customer c where c.tenant.id = :t "
                        + "and c.guardianCustomerId = :g order by c.id", Customer.class)
                .setParameter("t", tenantId).setParameter("g", id).setMaxResults(20).getResultList()
                .stream().map(HoSoKhachService::rutGon).toList();

        HoSoKhachViews.NgungDung ngung = null;
        if (khach.getArchivedAt() != null) {
            Customer giu = khach.getKeptCustomerId() == null ? null : em.find(Customer.class, khach.getKeptCustomerId());
            ngung = new HoSoKhachViews.NgungDung(iso(khach.getArchivedAt()), khach.getArchivedReason(),
                    ten.get(khach.getArchivedBy()), giu == null ? null : rutGon(giu));
        }

        List<CustomerChangeRequest> cho = yeuCauCho(tenantId, id);
        Integer t = tuoi(khach.getDateOfBirth());
        return new HoSoKhachViews.HoSoSrs(
                khoaTen(tenantId, id),
                cho.isEmpty() ? null : yeuCauViews(tenantId, cho).get(0),
                duyetDuoc(p, MaQuyenSrs.CUSTOMER_NAME_EDIT_APPROVE, tenantId, id),
                khach.getArchivedAt() == null && duyetDuoc(p, MaQuyenSrs.CUSTOMER_DEACTIVATE, tenantId, id),
                duLieu, tiepThi, lichSu,
                t, t != null && t < TUOI_TRUONG_THANH, giamHo, duocGiamHo, ngung);
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    /**
     * Người này duyệt được ({@code ma}) cho khách này không: vai trò điều hành toàn đơn vị; hoặc
     * mã quyền tại một CLB của khách; hoặc vai trò Quản lý tại CLB đó (DB chưa chạy script SRS).
     */
    public boolean duyetDuoc(TenantUserPrincipal p, String ma, Long tenantId, Long khachId) {
        if (p == null) return false;
        if (p.getRoles() != null && p.getRoles().stream().anyMatch(VAI_TRO_DIEU_HANH::contains)) return true;
        Set<Long> clb = scope.relatedBranchIds(tenantId, khachId);
        Map<Long, Set<String>> theoClb = p.getBranchRoles();
        for (Long b : clb) {
            if (permissions.hasPermission(p, ma, b)) return true;
            if (theoClb != null && theoClb.getOrDefault(b, Set.of()).contains(VAI_TRO_QUAN_LY)) return true;
        }
        return false;
    }

    private Customer khachGhiDuoc(Long khachId) {
        TenantUserPrincipal p = principal();
        CustomerReach reach = scope.requireWriteReach(p);
        Customer khach = khach(p.getActiveTenantId(), khachId);
        scope.requireCustomerInReach(p, khachId, reach, CustomerScopeResolver.PERM_WRITE);
        return khach;
    }

    private Customer khach(Long tenantId, Long id) {
        Customer c = em.find(Customer.class, id);
        if (c == null || !c.getTenant().getId().equals(tenantId)) throw new ResourceNotFoundException("Customer", id);
        return c;
    }

    private boolean trongTamVoi(TenantUserPrincipal p, CustomerReach reach, Long khachId) {
        if (reach.isNone()) return false;
        try {
            scope.requireCustomerInReach(p, khachId, reach, CustomerScopeResolver.PERM_READ);
            return true;
        } catch (ResourceNotFoundException e) {
            return false;
        }
    }

    private static HoSoKhachViews.KhachTimThay khachTimThay(Customer c, boolean thay) {
        return new HoSoKhachViews.KhachTimThay(
                thay ? String.valueOf(c.getId()) : null,
                thay ? c.getCustomerCode() : null,
                c.getFullName(),
                thay ? c.getPhone() : cheSdt(c.getPhone()),
                !thay,
                c.getArchivedAt() != null);
    }

    private static HoSoKhachViews.KhachRutGon rutGon(Customer c) {
        return new HoSoKhachViews.KhachRutGon(String.valueOf(c.getId()), c.getCustomerCode(), c.getFullName());
    }

    private List<HoSoKhachViews.YeuCauDoiTen> yeuCauViews(Long tenantId, List<CustomerChangeRequest> ds) {
        if (ds.isEmpty()) return List.of();
        Set<Long> userIds = new LinkedHashSet<>();
        Set<Long> khachIds = new LinkedHashSet<>();
        for (CustomerChangeRequest r : ds) {
            userIds.add(r.getRequestedBy());
            if (r.getDecidedBy() != null) userIds.add(r.getDecidedBy());
            khachIds.add(r.getCustomerId());
        }
        Map<Long, String> ten = tenNguoiDung(userIds);
        Map<Long, String> ma = new HashMap<>();
        for (Customer c : em.createQuery("select c from Customer c where c.tenant.id = :t and c.id in :ids", Customer.class)
                .setParameter("t", tenantId).setParameter("ids", khachIds).getResultList()) {
            ma.put(c.getId(), c.getCustomerCode());
        }
        List<HoSoKhachViews.YeuCauDoiTen> out = new ArrayList<>();
        for (CustomerChangeRequest r : ds) {
            out.add(new HoSoKhachViews.YeuCauDoiTen(String.valueOf(r.getId()), String.valueOf(r.getCustomerId()),
                    ma.get(r.getCustomerId()), r.getOldValue(), r.getNewValue(), r.getReason(), r.getStatus(),
                    ten.get(r.getRequestedBy()), iso(r.getRequestedAt()), ten.get(r.getDecidedBy()),
                    iso(r.getDecidedAt()), r.getDecisionNote()));
        }
        return out;
    }

    private Map<Long, String> tenNguoiDung(Collection<Long> userIds) {
        Map<Long, String> out = new LinkedHashMap<>();
        if (userIds.isEmpty()) return out;
        for (Object row : em.createNativeQuery("select u.id, coalesce(e.full_name, u.login) from users u "
                        + "left join employees e on e.id = u.employee_id where u.id in (:ids)")
                .setParameter("ids", userIds).getResultList()) {
            Object[] r = (Object[]) row;
            out.put(((Number) r[0]).longValue(), (String) r[1]);
        }
        return out;
    }

    private static ProblemException loiTruong(String truong, String thongDiep) {
        return ProblemException.field(400, thongDiep, truong, thongDiep);
    }

    private static TenantUserPrincipal principal() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new IllegalStateException("No authenticated principal in context");
        return p;
    }

    static String iso(OffsetDateTime t) {
        return t == null ? null : ISO_UTC.format(t);
    }

    static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    static Long parseId(String s) {
        String v = trimToNull(s);
        if (v == null) return null;
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
