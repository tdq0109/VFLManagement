package vn.vfl.crm.service.sales.contract.pdf;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.ContractDiscount;
import vn.vfl.crm.entity.sales.ContractDocument;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.ContractDiscountRepository;
import vn.vfl.crm.repository.ContractDocumentRepository;
import vn.vfl.crm.repository.OrderItemParticipantRepository;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.repository.PaymentRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.sales.contract.HopDongQueryService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Bản PDF của hợp đồng: in, lưu, tải về.
 *
 * <h2>Hai bản, hai thời điểm</h2>
 *
 * <ul>
 *   <li><b>Phát hành</b> ({@link #phatHanh}) — dựng {@link NoiDungHopDong} từ dữ liệu sống,
 *       in PDF, lưu làm bản {@code issued}. SHA-256 của chính tệp đó trở thành
 *       {@code contracts.content_hash}: câu trả lời cho "chữ ký này ký vào bản nào" giờ là một
 *       tệp tải về được, không phải một mã băm của ba trường không ai đối chiếu nổi.</li>
 *   <li><b>Ký</b> ({@link #kyXong}) — in lại từ {@code terms_snapshot} của bản phát hành, thêm
 *       khối chữ ký và mã băm bản phát hành ở chân trang, lưu làm bản {@code signed}. Không đọc
 *       lại dữ liệu sống: đổi tên khách hay sửa điều khoản gói sau phát hành không được làm bản
 *       ký khác nội dung khách đã đọc.</li>
 * </ul>
 *
 * Cả hai chạy TRONG transaction của lệnh {@code issue}/{@code sign}: in lỗi thì phát hành/ký
 * cũng không xảy ra, nên không có hợp đồng "đã phát hành" mà không có tệp.
 *
 * <p>KHÔNG gọi từ {@code complete} / "xác nhận đã thanh toán". Thiết kế 03-luong-xu-ly: "Chứng
 * từ/bằng chứng được chuẩn bị trước; chỉ đối chiếu tham chiếu/hash khi complete" — transaction
 * cấp gói không được mang thêm một bước in có thể hỏng.
 *
 * <p>Mẫu: {@code templates/contract/hop-dong.html}, dựng theo "Hợp đồng dịch vụ hội viên — Tầng 1".
 * Cấu hình tenant ({@code settings.contract}): {@code party.brandName/legalName/taxCode/address/
 * phone/representative/representativeTitle}, {@code templateTier} (mặc định "Tầng 1"),
 * {@code templateApproved} (true thì bỏ dải "BẢN NHÁP NỘI BỘ").
 *
 * <h2>Không phải chữ ký số</h2>
 *
 * Bản {@code signed} nhúng ẢNH chữ ký tay (hoặc ghi nhận ký giấy). Nó không mang chữ ký số
 * PKI và không được trình bày như thế — D08 vẫn OPEN.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HopDongPdfService {

    public static final String LOAI_PHAT_HANH = "phat-hanh";
    public static final String LOAI_DA_KY = "da-ky";

    private static final String DAU_NUOC_XEM_TRUOC = "BẢN XEM TRƯỚC";
    private static final ZoneId MUI_GIO_MAC_DINH = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter NGAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter GIO_NGAY = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");

    private static final Map<String, String> LOAI_HOP_DONG = Map.of(
            "new", "Đăng ký mới",
            "renew", "Gia hạn",
            "upgrade", "Nâng cấp",
            "extension", "Kéo dài thời hạn");

    private static final Map<String, String> GIOI_TINH = Map.of(
            "male", "Nam", "female", "Nữ", "other", "Khác",
            "nam", "Nam", "nu", "Nữ");

    private final HopDongPdfRenderer renderer;
    private final HopDongQueryService queryService;
    private final ContractDocumentRepository documentRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemParticipantRepository participantRepository;
    private final ContractDiscountRepository discountRepository;
    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final vn.vfl.crm.service.hr.PiiCipher pii;
    private final vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    /** 30/10: ô "Nhân viên tư vấn" in tên các sale bán (tối đa 2). */
    private final vn.vfl.crm.service.sales.contract.SaleBanHopDong saleBan;

    /** Một tệp trả về cho người tải. */
    public record TepTaiVe(String tenTep, byte[] noiDung, String sha256) {
    }

    // ════════════════════════════════════════════════════════════════════
    // Ghi — gọi từ các lệnh chuyển bước, trong transaction của chúng
    // ════════════════════════════════════════════════════════════════════

    /** In bản phát hành đúng lúc phát hành. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ContractDocument phatHanh(Contract c, Long userId) {
        /* No issued contract without party B's name and phone; missing details print as empty boxes. */
        hoSoKhach.kiemDuThongTinHopDong(c.getOrder() == null ? null : c.getOrder().getCustomer());
        return phatHanh(c, userId, false);
    }

    /** In bản đã ký đúng lúc ký. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ContractDocument kyXong(Contract c, Long userId) {
        return kyXong(c, userId, false);
    }

    /**
     * Tạo các bản PDF còn thiếu của một hợp đồng đã qua phát hành — gọi khi người dùng bấm
     * "Xem hợp đồng". Bản đã có giữ nguyên, nên lần bấm sau chỉ mở lại đúng tệp đã lưu.
     *
     * <p>Đường một nút "Xác nhận đã thanh toán" bỏ qua issue/sign nên không có tệp nào; tạo khi
     * xem là đường BÌNH THƯỜNG của nó, không phải in bù. Chỉ hợp đồng đã đi qua bước phát hành
     * ({@code issuedAt} có giá trị) mà thiếu tệp — tức phát hành trước khi có PDF — mới là in bù:
     * tệp của chúng mang cờ {@code reprinted} và dòng "BẢN IN BÙ", vì nội dung dựng từ dữ liệu
     * lúc tạo chứ không phải lúc phát hành.
     *
     * @return số bản vừa tạo (0 = đã đủ)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int taoConThieu(Contract c, Long userId) {
        Long tenantId = c.getTenant().getId();
        int truoc = documentRepository.findByTenantIdAndContractIdAndAddendumIdIsNullOrderByIdAsc(tenantId, c.getId()).size();
        boolean tre = c.getIssuedAt() != null;
        phatHanh(c, userId, tre);
        if (c.getSignedAt() != null) {
            kyXong(c, userId, tre);
        }
        return documentRepository.findByTenantIdAndContractIdAndAddendumIdIsNullOrderByIdAsc(tenantId, c.getId()).size() - truoc;
    }

    /**
     * In và lưu bản phát hành. Đã có thì thôi — lệnh chạy lại không sinh bản thứ hai.
     *
     * <p>Đặt {@code content_hash} = SHA-256 của tệp, trừ khi hợp đồng đã ký với một mã băm cũ:
     * mã băm đó là thứ đã được ký, thay nó bây giờ là viết lại bằng chứng.
     */
    private ContractDocument phatHanh(Contract c, Long userId, boolean inBu) {
        var daCo = documentRepository.findByTenantIdAndContractIdAndKind(
                c.getTenant().getId(), c.getId(), ContractDocument.ISSUED);
        if (daCo.isPresent()) return daCo.get();

        NoiDungHopDong nd = dungNoiDung(c);
        byte[] pdf = renderer.in(nd, new HopDongPdfRenderer.TuyChon(null, null, null, ghiChuInBu(c, inBu)));
        ContractDocument doc = luu(c, ContractDocument.ISSUED, pdf, json(nd), userId, inBu);

        c.setTermsSnapshot(doc.getTermsSnapshot());
        if (c.getSignedAt() == null || c.getContentHash() == null) {
            c.setContentHash(doc.getSha256());
        }
        c.setDocumentUrl(duongDan(c.getId(), LOAI_PHAT_HANH));
        auditService.log("Contract", c.getId(), inBu ? "DOCUMENT_ISSUED_REPRINT" : "DOCUMENT_ISSUED",
                null, doc.getSha256());
        return doc;
    }

    /**
     * In và lưu bản đã ký. Gọi SAU khi {@code signedAt}/{@code signatureMode}/{@code signatureRef}
     * đã được đặt trên {@code c}.
     *
     * <p>Chưa có bản phát hành thì tạo nó trước — bản ký luôn trỏ về một bản phát hành có thật.
     * Bản phát hành tạo muộn ở đây mang cờ in bù khi hợp đồng ĐÃ qua bước phát hành (khi đó
     * lẽ ra nó phải có từ trước); hợp đồng chưa từng phát hành thì không.
     */
    private ContractDocument kyXong(Contract c, Long userId, boolean inBu) {
        Long tenantId = c.getTenant().getId();
        var daCo = documentRepository.findByTenantIdAndContractIdAndKind(
                tenantId, c.getId(), ContractDocument.SIGNED);
        if (daCo.isPresent()) return daCo.get();

        ContractDocument banPhatHanh = phatHanh(c, userId, c.getIssuedAt() != null);
        NoiDungHopDong nd = docSnapshot(banPhatHanh.getTermsSnapshot());

        byte[] pdf = renderer.in(nd, new HopDongPdfRenderer.TuyChon(
                chuKy(c), banPhatHanh.getSha256(), null, ghiChuInBu(c, inBu)));
        ContractDocument doc = luu(c, ContractDocument.SIGNED, pdf, banPhatHanh.getTermsSnapshot(), userId, inBu);

        c.setDocumentUrl(duongDan(c.getId(), LOAI_DA_KY));
        auditService.log("Contract", c.getId(), inBu ? "DOCUMENT_SIGNED_REPRINT" : "DOCUMENT_SIGNED",
                null, doc.getSha256());
        return doc;
    }

    /** Signature block of the signed copy. */
    private static HopDongPdfRenderer.ChuKy chuKy(Contract c) {
        String luc = c.getSignedAt() == null ? null
                : c.getSignedAt().atZoneSameInstant(muiGio(c)).format(GIO_NGAY);
        boolean trenMan = "on_screen".equals(c.getSignatureMode());
        return new HopDongPdfRenderer.ChuKy(
                trenMan ? "Bên B ký trên màn hình" : "Bên B ký trên bản giấy",
                luc,
                trenMan ? c.getSignatureRef() : null);
    }

    /**
     * Admin "Phát hành lại hợp đồng" (hotfix 03/12): contracts issued while the customer profile was
     * incomplete. Re-prints the stored PDFs with party B rebuilt from the CURRENT customer record and
     * OVERWRITES them; everything else (lines, totals, dates) stays as issued. The contract's
     * content hash follows the new issued copy; the old hashes are kept in the audit log.
     *
     * <p>{@code contract_documents} is insert-only for the restricted app role (V18), so this needs a
     * connection that may UPDATE it; otherwise 409 with a clear message.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void phatHanhLai(Contract c, Long userId) {
        Customer kh = c.getOrder() == null ? null : c.getOrder().getCustomer();
        hoSoKhach.kiemDuThongTinHopDong(kh);
        Long tenantId = c.getTenant().getId();
        var banPhatHanh = documentRepository.findByTenantIdAndContractIdAndKind(
                tenantId, c.getId(), ContractDocument.ISSUED).orElse(null);
        if (banPhatHanh == null) {
            /* No stored copy yet: the normal path prints from live data already. */
            taoConThieu(c, userId);
            return;
        }
        Boolean duocSua = (Boolean) em.createNativeQuery(
                "select has_table_privilege('public.contract_documents', 'UPDATE')").getSingleResult();
        if (!Boolean.TRUE.equals(duocSua)) {
            throw new vn.vfl.crm.exception.StateConflictException("DOCUMENT_OVERWRITE_NOT_ALLOWED",
                    "Máy chủ không cho ghi đè bản PDF đã lưu (bảng chứng từ chỉ cho thêm). Liên hệ kỹ thuật.");
        }

        String hashPhatHanhCu = banPhatHanh.getSha256();
        NoiDungHopDong nd = docSnapshot(banPhatHanh.getTermsSnapshot()).voiBenB(dungBenB(kh));
        ghiDe(banPhatHanh, renderer.in(nd, new HopDongPdfRenderer.TuyChon(null, null, null, null)),
                json(nd), userId);
        c.setTermsSnapshot(banPhatHanh.getTermsSnapshot());
        c.setContentHash(banPhatHanh.getSha256());

        String hashKyCu = null;
        var banKy = documentRepository.findByTenantIdAndContractIdAndKind(
                tenantId, c.getId(), ContractDocument.SIGNED).orElse(null);
        if (banKy != null) {
            hashKyCu = banKy.getSha256();
            ghiDe(banKy, renderer.in(nd, new HopDongPdfRenderer.TuyChon(
                    chuKy(c), banPhatHanh.getSha256(), null, null)), banPhatHanh.getTermsSnapshot(), userId);
        } else if (c.getSignedAt() != null) {
            kyXong(c, userId, false);
        }
        auditService.log("Contract", c.getId(), "DOCUMENT_REISSUED",
                java.util.Map.of("issuedSha256", hashPhatHanhCu,
                        "signedSha256", hashKyCu == null ? "" : hashKyCu),
                java.util.Map.of("issuedSha256", banPhatHanh.getSha256(),
                        "signedSha256", banKy == null ? "" : banKy.getSha256()));
    }

    private void ghiDe(ContractDocument doc, byte[] pdf, String snapshot, Long userId) {
        doc.setContent(pdf);
        doc.setSizeBytes(pdf.length);
        doc.setSha256(sha256(pdf));
        doc.setTermsSnapshot(snapshot);
        doc.setReprinted(false);
        doc.setCreatedBy(userId);
        documentRepository.save(doc);
    }

    /** Dòng cảnh báo in trên bản in bù; null với bản in đúng lúc. */
    private static String ghiChuInBu(Contract c, boolean inBu) {
        if (!inBu) return null;
        return "BẢN IN BÙ ngày " + OffsetDateTime.now().atZoneSameInstant(muiGio(c)).format(NGAY)
                + ": nội dung dựng từ dữ liệu tại thời điểm in bù, không phải tệp được in lúc "
                + "phát hành/ký.";
    }

    // ════════════════════════════════════════════════════════════════════
    // Đọc
    // ════════════════════════════════════════════════════════════════════

    /**
     * Tệp đã lưu. {@code loai} null = bản mới nhất (đã ký nếu có, không thì phát hành).
     *
     * @throws ResourceNotFoundException khi không được xem hợp đồng, hoặc chưa có bản đó
     */
    @Transactional(readOnly = true)
    public TepTaiVe taiVe(Long contractId, String loai) {
        Contract c = queryService.napDeDoc(contractId);
        Long tenantId = c.getTenant().getId();

        ContractDocument doc;
        if (loai == null || loai.isBlank()) {
            doc = documentRepository.findByTenantIdAndContractIdAndKind(tenantId, contractId, ContractDocument.SIGNED)
                    .or(() -> documentRepository.findByTenantIdAndContractIdAndKind(
                            tenantId, contractId, ContractDocument.ISSUED))
                    .orElseThrow(() -> new ResourceNotFoundException("ContractDocument", contractId));
        } else {
            String kind = kindTu(loai);
            doc = documentRepository.findByTenantIdAndContractIdAndKind(tenantId, contractId, kind)
                    .orElseThrow(() -> new ResourceNotFoundException("ContractDocument", contractId));
        }
        return new TepTaiVe(doc.getFileName(), doc.getContent(), doc.getSha256());
    }

    /**
     * Bản xem trước in từ dữ liệu hiện tại, có chữ chìm. Không lưu, không băm vào hợp đồng.
     *
     * <p>Cho người bán đưa khách đọc trước khi chốt. Chữ chìm nằm trên mọi trang để bản này
     * không bị cầm đi như một hợp đồng thật.
     */
    @Transactional(readOnly = true)
    public TepTaiVe xemTruoc(Long contractId) {
        Contract c = queryService.napDeDoc(contractId);
        byte[] pdf = renderer.in(dungNoiDung(c),
                new HopDongPdfRenderer.TuyChon(null, null, DAU_NUOC_XEM_TRUOC, null));
        return new TepTaiVe(c.getContractNo() + "-xem-truoc.pdf", pdf, sha256(pdf));
    }

    // ════════════════════════════════════════════════════════════════════
    // Dựng nội dung
    // ════════════════════════════════════════════════════════════════════

    /** Party B from the live customer record. */
    private NoiDungHopDong.BenB dungBenB(Customer kh) {
        if (kh == null) {
            return new NoiDungHopDong.BenB("—", null, null, null, null, null, null, null, null, null, null, null, null);
        }
        return new NoiDungHopDong.BenB(
                kh.getFullName(),
                trim(kh.getCustomerCode()),
                trim(kh.getPhone()),
                kh.getDateOfBirth() == null ? null : kh.getDateOfBirth().format(NGAY),
                kh.getGender() == null ? null
                        : GIOI_TINH.getOrDefault(kh.getGender().trim().toLowerCase(), null),
                trim(kh.getEmail()),
                trim(kh.getAddress()),
                lienHeKhanCap(kh),
                trim(kh.getEmergencyContactName()),
                trim(kh.getEmergencyContactPhone()),
                pii.giaiMa(kh.getIdentityNumberEncrypted()),
                hoSoKhach.ngayCapCccd(kh) == null ? null : hoSoKhach.ngayCapCccd(kh).format(NGAY),
                nguoiGiamHo(kh));
    }

    /** "Name (relation) · phone · CCCD/Hộ chiếu: number" of the guardian; null when none. */
    private String nguoiGiamHo(Customer kh) {
        var gh = hoSoKhach.guardianView(kh);
        if (gh == null) return null;
        StringBuilder sb = new StringBuilder(gh.hoTen());
        if (gh.quanHe() != null && !gh.quanHe().isBlank()) sb.append(" (").append(gh.quanHe().trim()).append(')');
        if (gh.soDienThoai() != null && !gh.soDienThoai().isBlank()) sb.append(" · ").append(gh.soDienThoai().trim());
        String so = hoSoKhach.guardianIdNumber(kh);
        if (so != null) sb.append(" · CCCD/Hộ chiếu: ").append(so);
        return sb.toString();
    }

    NoiDungHopDong dungNoiDung(Contract c) {
        Order o = c.getOrder();
        Tenant tenant = c.getTenant();
        Branch branch = o.getBranch();
        Customer kh = o.getCustomer();
        ZoneId tz = muiGio(c);
        JsonNode cauHinh = cauHinhHopDong(tenant);

        NoiDungHopDong.BenA benA = dungBenA(c);

        NoiDungHopDong.BenB benB = dungBenB(kh);

        List<OrderItem> items = new ArrayList<>(orderItemRepository.findByOrderId(o.getId()));
        items.sort((a, b) -> Integer.compare(
                a.getLineNo() == null ? 0 : a.getLineNo(), b.getLineNo() == null ? 0 : b.getLineNo()));

        List<NoiDungHopDong.Dong> dong = new ArrayList<>();
        BigDecimal tongNiemYet = BigDecimal.ZERO;
        BigDecimal tongGiam = BigDecimal.ZERO;
        BigDecimal tong = BigDecimal.ZERO;
        BigDecimal thue = BigDecimal.ZERO;
        java.util.Set<BigDecimal> cacMucThue = new java.util.TreeSet<>();
        boolean moiDongGomThue = !items.isEmpty();
        int stt = 0;
        for (OrderItem i : items) {
            stt++;
            int sl = i.getQuantity() == null || i.getQuantity() <= 0 ? 1 : i.getQuantity();
            BigDecimal niemYet = khong(i.getUnitPriceGross());
            BigDecimal giam = khong(i.getDiscountAmount());
            BigDecimal thanhTien = khong(i.getGrossAmount());
            /* QĐ1 (V39): đơn giá / chiết khấu / thành tiền của dòng là tiền CHƯA VAT; VAT in ở phần
               tổng. Dòng cũ (price_includes_tax) đã gồm VAT nên thành tiền = gross như trước. */
            boolean gomThue = Boolean.TRUE.equals(i.getPriceIncludesTax());
            moiDongGomThue &= gomThue;
            BigDecimal tienDong = gomThue ? thanhTien : thanhTien.subtract(khong(i.getTaxAmount()));
            tongNiemYet = tongNiemYet.add(niemYet.multiply(BigDecimal.valueOf(sl)));
            tongGiam = tongGiam.add(giam);
            tong = tong.add(thanhTien);
            thue = thue.add(khong(i.getTaxAmount()));
            cacMucThue.add(khong(i.getTaxRate()).stripTrailingZeros());

            var pv = i.getProductVersion();
            List<String> nguoi = participantRepository
                    .findByTenantIdAndOrderItemIdOrderBySeatNoAsc(tenant.getId(), i.getId()).stream()
                    .map(p -> p.getCustomer().getFullName()
                            + (p.getRelationshipLabel() == null ? "" : " (" + p.getRelationshipLabel() + ")"))
                    .toList();
            dong.add(new NoiDungHopDong.Dong(
                    stt,
                    tenDongCoQua(i.getDescriptionSnapshot() != null ? i.getDescriptionSnapshot()
                            : pv != null && pv.getProduct() != null ? pv.getProduct().getName() : "—",
                            i.getGiftDescription()),
                    thoiHan(pv == null ? null : pv.getDurationMonths(), pv == null ? null : pv.getDurationDays(),
                            i.getBonusMonths(), i.getBonusDays(), i.getBonusSessions(),
                            vn.vfl.crm.service.membership.HanDungGoi.ngayTuBuoiTang(i)),
                    i.getRequestedStartAt() == null ? null : i.getRequestedStartAt().atZoneSameInstant(tz).format(NGAY),
                    ngayKetThuc(i, tz),
                    nguoi,
                    sl,
                    tien(niemYet),
                    giam.signum() > 0 ? "- " + tien(giam) : tien(BigDecimal.ZERO),
                    // Đơn giá thực bán = thành tiền / số lượng: đã trừ mọi khoản giảm phân bổ về dòng.
                    tien(tienDong.divide(BigDecimal.valueOf(sl), 0, RoundingMode.HALF_UP)),
                    tien(tienDong),
                    pv == null ? null : trim(pv.getTerms()),
                    soBuoi(tenant.getId(), pv == null ? null : pv.getId(), i.getBonusSessions()),
                    pv != null && pv.getProduct() != null && "pt_package".equals(pv.getProduct().getProductType())));
        }
        String mauIn = !dong.isEmpty() && dong.stream().allMatch(NoiDungHopDong.Dong::laPt) ? "pt" : "hoi-vien";

        /* Đợt C: KM và giảm tay CỘNG DỒN — đơn có thể có hai dòng giảm. Bản Optional cũ ném lỗi khi
           gặp hai dòng (in hỏng cả hợp đồng); đọc danh sách và in từng nguồn, nối bằng "; ". */
        List<String> cacNguon = new java.util.ArrayList<>();
        for (ContractDiscount giamHd : discountRepository.findAllByTenantIdAndOrderIdOrderByIdAsc(
                tenant.getId(), o.getId())) {
            if ("program".equals(giamHd.getSource())) {
                cacNguon.add("Chương trình " + giamHd.getPromotionNameSnapshot()
                        + (giamHd.getPromotionCodeSnapshot() == null ? "" : " (" + giamHd.getPromotionCodeSnapshot() + ")"));
            } else if ("manual".equals(giamHd.getSource())) {
                cacNguon.add("Giảm trực tiếp" + (giamHd.getManualReason() == null ? "" : " — " + giamHd.getManualReason()));
            }
        }
        String khuyenMai = cacNguon.isEmpty() ? null : String.join("; ", cacNguon);

        /* Tiền đã thu = phiếu thu ĐÃ XÁC MINH trừ hoàn. Phiếu `pending` không phải tiền đã về
           (FL07), in nó vào "Đã thanh toán" là cam kết trên giấy một điều hệ thống chưa biết. */
        List<Payment> phieu = paymentRepository.findByOrderId(o.getId());
        BigDecimal daThu = BigDecimal.ZERO;
        Payment phieuXacMinhCuoi = null;
        for (Payment p : phieu) {
            if (!"confirmed".equals(p.getStatus()) || p.getAmount() == null) continue;
            if ("receipt".equals(p.getDirection())) {
                daThu = daThu.add(p.getAmount());
                if (p.getConfirmedAt() != null && (phieuXacMinhCuoi == null
                        || p.getConfirmedAt().isAfter(phieuXacMinhCuoi.getConfirmedAt()))) {
                    phieuXacMinhCuoi = p;
                }
            } else if ("refund".equals(p.getDirection())) {
                daThu = daThu.subtract(p.getAmount());
            }
        }

        String[] tuVan = tenTuVan(tenant.getId(), o);
        NoiDungHopDong.XacNhanNoiBo xacNhan = new NoiDungHopDong.XacNhanNoiBo(
                tuVan[0],
                tuVan[1],
                c.getConfirmedAt() == null ? null : c.getConfirmedAt().atZoneSameInstant(tz).format(GIO_NGAY),
                phieuXacMinhCuoi == null ? null : tenNguoi(phieuXacMinhCuoi.getConfirmedBy()),
                phieuXacMinhCuoi == null ? null
                        : phieuXacMinhCuoi.getConfirmedAt().atZoneSameInstant(tz).format(GIO_NGAY));

        long tongVnd = tong.setScale(0, RoundingMode.HALF_UP).longValueExact();
        return new NoiDungHopDong(
                c.getContractNo(),
                LOAI_HOP_DONG.getOrDefault(c.getContractType(), c.getContractType()),
                (c.getCreatedAt() == null ? OffsetDateTime.now() : c.getCreatedAt()).atZoneSameInstant(tz).format(NGAY),
                c.getIssuedAt() == null ? null : c.getIssuedAt().atZoneSameInstant(tz).format(NGAY),
                chuoi(cauHinh, "templateTier", "Tầng 1"),
                !cauHinh.path("templateApproved").asBoolean(false),
                benA,
                benB,
                dong,
                tien(tongNiemYet),
                tongGiam.signum() > 0 ? "- " + tien(tongGiam) : tien(BigDecimal.ZERO),
                tien(tong),
                mucThue(cacMucThue),
                tien(thue),
                tien(daThu),
                tien(tong.subtract(daThu).max(BigDecimal.ZERO)),
                SoThanhChu.dong(tongVnd),
                khuyenMai,
                xacNhan,
                trim(o.getNotes()),
                tien(tong.subtract(thue)),
                moiDongGomThue,
                mauIn);
    }

    /** Số buổi của gói (quyền lợi PT / lớp có giới hạn, cùng cách màn Sản phẩm tính) cộng buổi tặng của dòng. */
    private String soBuoi(Long tenantId, Long versionId, Integer tangBuoi) {
        if (versionId == null) return null;
        Object tong = em.createNativeQuery(
                        "select sum(b.total_units) from plan_benefits b where b.tenant_id = :t "
                                + "and b.product_version_id = :v and b.usage_kind in ('pt', 'class', 'sessions') "
                                + "and b.total_units is not null")
                .setParameter("t", tenantId).setParameter("v", versionId).getSingleResult();
        int buoi = tong == null ? 0 : ((Number) tong).intValue();
        int tang = tangBuoi == null ? 0 : tangBuoi;
        if (buoi <= 0 && tang <= 0) return null;
        return buoi + " buổi" + (tang > 0 ? " (tặng " + tang + " buổi)" : "");
    }

    /** Khối Bên A (pháp nhân tenant + CLB bán) — dùng chung cho hợp đồng và phụ lục. */
    NoiDungHopDong.BenA dungBenA(Contract c) {
        Tenant tenant = c.getTenant();
        Branch branch = c.getOrder() == null ? null : c.getOrder().getBranch();
        JsonNode benACfg = cauHinhHopDong(tenant).path("party");
        return new NoiDungHopDong.BenA(
                chuoi(benACfg, "brandName", tenant.getName()),
                chuoi(benACfg, "legalName", tenant.getName()),
                chuoi(benACfg, "taxCode", null),
                chuoi(benACfg, "address", null),
                chuoi(benACfg, "phone", null),
                chuoi(benACfg, "representative", null),
                chuoi(benACfg, "representativeTitle", null),
                branch == null ? null : doiTenClb(benACfg, branch.getName()),
                branch == null ? null : trim(branch.getAddress()),
                branch == null ? null : trim(branch.getPhone()));
    }

    /**
     * Tên CLB in trên hợp đồng: {@code party.clubNameReplace} ({@code {"VFL": "The A"}}) đổi chữ trong tên
     * CLB chỉ ở bản in — tên CLB trong ứng dụng giữ nguyên (03/11: hợp đồng in mang thương hiệu The A).
     */
    static String doiTenClb(JsonNode benACfg, String ten) {
        if (ten == null) return null;
        JsonNode doi = benACfg.path("clubNameReplace");
        String out = ten;
        if (doi.isObject()) {
            var it = doi.fields();
            while (it.hasNext()) {
                var e = it.next();
                if (!e.getKey().isEmpty() && e.getValue().isTextual()) {
                    out = out.replace(e.getKey(), e.getValue().asText());
                }
            }
        }
        return out;
    }

    /** Mẫu còn là bản nháp nội bộ (tenant chưa đánh dấu đã duyệt). */
    boolean banNhapNoiBo(Contract c) {
        return !cauHinhHopDong(c.getTenant()).path("templateApproved").asBoolean(false);
    }

    static ZoneId muiGioCua(Contract c) {
        return muiGio(c);
    }

    private static String lienHeKhanCap(Customer kh) {
        String ten = trim(kh.getEmergencyContactName());
        String sdt = trim(kh.getEmergencyContactPhone());
        if (ten == null && sdt == null) return null;
        if (ten == null) return sdt;
        return sdt == null ? ten : ten + " - " + sdt;
    }

    /** "8%" khi mọi dòng cùng mức; "nhiều mức" khi khác nhau. */
    private static String mucThue(java.util.Set<BigDecimal> muc) {
        if (muc.isEmpty()) return "0%";
        if (muc.size() > 1) return "nhiều mức";
        return muc.iterator().next().multiply(BigDecimal.valueOf(100)).stripTrailingZeros().toPlainString() + "%";
    }

    /**
     * Hai ô "Sale phụ trách" / "PT phụ trách": người bán đã gán, tách theo ai là PT ({@link
     * vn.vfl.crm.service.sales.contract.SaleBanHopDong#laPt}). Hợp đồng cũ chưa gán thì sale phụ trách
     * lead. 31/10: không in người lập (admin / lễ tân lập hộ không phải người tư vấn) — thà để trống.
     *
     * @return {@code [sale, pt]}, mỗi phần "A · B" hoặc null
     */
    private String[] tenTuVan(Long tenantId, vn.vfl.crm.entity.sales.Order o) {
        var ds = saleBan.doc(tenantId, o.getId());
        if (!ds.isEmpty()) {
            java.util.Set<Long> pt = saleBan.laPt(tenantId,
                    ds.stream().map(x -> Long.valueOf(x.id())).toList());
            java.util.List<String> sale = new java.util.ArrayList<>();
            java.util.List<String> hlv = new java.util.ArrayList<>();
            for (var x : ds) {
                (pt.contains(Long.valueOf(x.id())) ? hlv : sale).add(x.hoTen());
            }
            return new String[] {
                    sale.isEmpty() ? null : String.join(" · ", sale),
                    hlv.isEmpty() ? null : String.join(" · ", hlv)};
        }
        var s = o.getLead() == null ? null : o.getLead().getAssignedSale();
        if (s == null) return new String[] {null, null};
        return new String[] {s.getDisplayName() != null ? s.getDisplayName() : s.getFullName(), null};
    }

    private String tenNguoi(User u) {
        if (u == null || u.getId() == null) return null;
        return userRepository.findById(u.getId())
                .map(x -> x.getEmployee() != null && x.getEmployee().getFullName() != null
                        ? x.getEmployee().getFullName() : x.getLogin())
                .orElse(null);
    }

    // ════════════════════════════════════════════════════════════════════
    // Tiện ích
    // ════════════════════════════════════════════════════════════════════

    private ContractDocument luu(Contract c, String kind, byte[] pdf, String snapshot, Long userId,
                                 boolean inBu) {
        String hauTo = ContractDocument.SIGNED.equals(kind) ? "-da-ky" : "";
        return documentRepository.save(ContractDocument.builder()
                .tenant(c.getTenant())
                .contractId(c.getId())
                .kind(kind)
                .fileName(c.getContractNo() + hauTo + ".pdf")
                .contentType("application/pdf")
                .sizeBytes(pdf.length)
                .sha256(sha256(pdf))
                .content(pdf)
                .termsSnapshot(snapshot)
                .reprinted(inBu)
                .createdBy(userId)
                .build());
    }

    /** Cấu hình {@code tenants.settings.contract}; hỏng hay thiếu thì coi như rỗng. */
    private JsonNode cauHinhHopDong(Tenant tenant) {
        String s = tenant.getSettings();
        if (s == null || s.isBlank()) return objectMapper.createObjectNode();
        try {
            return objectMapper.readTree(s).path("contract");
        } catch (JsonProcessingException e) {
            log.warn("Tenant {}: settings không đọc được, in hợp đồng với cấu hình mặc định", tenant.getId());
            return objectMapper.createObjectNode();
        }
    }

    private String json(NoiDungHopDong nd) {
        try {
            return objectMapper.writeValueAsString(nd);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không ghi được snapshot hợp đồng " + nd.soHopDong(), e);
        }
    }

    private NoiDungHopDong docSnapshot(String json) {
        try {
            return objectMapper.readValue(json, NoiDungHopDong.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Snapshot bản phát hành không đọc được", e);
        }
    }

    private static ZoneId muiGio(Contract c) {
        String tz = c.getOrder() != null && c.getOrder().getBranch() != null
                ? c.getOrder().getBranch().getTimezone() : null;
        if (tz == null || tz.isBlank()) tz = c.getTenant().getTimezone();
        try {
            return tz == null || tz.isBlank() ? MUI_GIO_MAC_DINH : ZoneId.of(tz.trim());
        } catch (Exception e) {
            return MUI_GIO_MAC_DINH;
        }
    }

    /**
     * Ngày kết thúc của gói sinh từ dòng khi dòng có ngày bắt đầu hẹn — cùng phép cộng với
     * {@code MembershipActivationService.computeValidUntil}. Không hẹn ngày (tính từ lúc kích hoạt)
     * hoặc dòng không có thời hạn → null: lúc in chưa biết ngày nào để cộng.
     */
    static String ngayKetThuc(OrderItem i, ZoneId tz) {
        if (i.getRequestedStartAt() == null || i.getProductVersion() == null) return null;
        var th = vn.vfl.crm.service.membership.HanDungGoi.cuaDong(i);
        if (!th.coThoiHan()) return null;
        return th.ketThuc(i.getRequestedStartAt()).atZoneSameInstant(tz).format(NGAY);
    }

    /** V48: vật phẩm tặng kèm (gift_description) in ngay dưới tên gói, để chứng từ ghi đủ quà đã hứa. */
    static String tenDongCoQua(String ten, String qua) {
        return qua == null || qua.isBlank() ? ten : ten + " — " + qua.trim();
    }

    static String thoiHan(Integer thang, Integer ngay, Integer tangThang, Integer tangNgay, Integer tangBuoi) {
        return thoiHan(thang, ngay, tangThang, tangNgay, tangBuoi, 0);
    }

    /** {@code ngayTuBuoiTang}: gói PT — mỗi buổi tặng thêm 4 ngày hạn dùng, ghi kèm cho khách thấy. */
    static String thoiHan(Integer thang, Integer ngay, Integer tangThang, Integer tangNgay, Integer tangBuoi,
                          int ngayTuBuoiTang) {
        List<String> phan = new ArrayList<>();
        if (thang != null && thang > 0) phan.add(thang + " tháng");
        if (ngay != null && ngay > 0) phan.add(ngay + " ngày");
        String chinh = phan.isEmpty() ? "—" : String.join(" ", phan);
        List<String> tang = new ArrayList<>();
        if (tangThang != null && tangThang > 0) tang.add(tangThang + " tháng");
        if (tangNgay != null && tangNgay > 0) tang.add(tangNgay + " ngày");
        if (tangBuoi != null && tangBuoi > 0) {
            tang.add(tangBuoi + " buổi" + (ngayTuBuoiTang > 0 ? " = +" + ngayTuBuoiTang + " ngày" : ""));
        }
        return tang.isEmpty() ? chinh : chinh + " (tặng " + String.join(", ", tang) + ")";
    }

    /** {@code 1250000} → "1.250.000 đ", như mẫu gốc. */
    static String tien(BigDecimal v) {
        DecimalFormatSymbols sym = new DecimalFormatSymbols();
        sym.setGroupingSeparator('.');
        sym.setDecimalSeparator(',');
        return new DecimalFormat("#,##0", sym).format(khong(v).setScale(0, RoundingMode.HALF_UP)) + " đ";
    }

    private static BigDecimal khong(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String chuoi(JsonNode n, String field, String macDinh) {
        String v = n.path(field).isTextual() ? trim(n.path(field).asText()) : null;
        return v != null ? v : macDinh;
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 không khả dụng", e);
        }
    }

    static String duongDan(Long contractId, String loai) {
        return "/api/v1/contracts/" + contractId + "/document?loai=" + loai;
    }

    private static String kindTu(String loai) {
        return switch (loai.trim()) {
            case LOAI_PHAT_HANH -> ContractDocument.ISSUED;
            case LOAI_DA_KY -> ContractDocument.SIGNED;
            default -> throw new FieldValidationException("loai",
                    "Chỉ nhận '" + LOAI_PHAT_HANH + "' hoặc '" + LOAI_DA_KY + "'.");
        };
    }
}
