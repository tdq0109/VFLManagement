package vn.vfl.crm.service.sales.contract.phuluc;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.ContractAddendum;
import vn.vfl.crm.entity.sales.ContractDocument;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.sales.contract.QuyenHopDong;
import vn.vfl.crm.service.sales.contract.pdf.HopDongPdfService;
import vn.vfl.crm.service.sales.contract.pdf.NoiDungPhuLuc;
import vn.vfl.crm.service.sales.contract.pdf.PhuLucPdfService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Phụ lục hợp đồng — gia hạn và chuyển nhượng — đi theo vòng đời yêu cầu thay đổi gói.
 *
 * <pre>
 *   gửi yêu cầu      → phụ lục requested   (tạo ở đây, cùng transaction với yêu cầu)
 *   duyệt / từ chối  → approved / rejected
 *   huỷ yêu cầu      → void
 *   KÝ phụ lục       → signed              (bước riêng, sau khi duyệt)
 *   áp dụng yêu cầu  → completed           (áp dụng bị chặn nếu phụ lục chưa ký)
 * </pre>
 *
 * <p>Chỉ gói bán qua HỢP ĐỒNG mới có phụ lục: gói không truy được về hợp đồng (bán POS, dữ liệu
 * cũ) thì yêu cầu vẫn chạy như trước, không có chứng từ kèm.
 *
 * <p>PDF: trước khi ký chỉ có bản xem trước (chữ chìm, không lưu). Sau khi ký, lần xem đầu tạo
 * và LƯU bản đã ký; các lần sau mở lại đúng tệp đó.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ContractAddendumService {

    private static final String GIA_HAN = "extension";
    private static final String CHUYEN_NHUONG = "transfer";

    private final ContractAddendumRepository addendumRepository;
    private final ContractRepository contractRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipChangeRequestRepository changeRequestRepository;
    private final CustomerRepository customerRepository;
    private final ContractDocumentRepository documentRepository;
    private final PhuLucPdfService phuLucPdf;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    /** Một phụ lục cho màn hợp đồng / màn hội viên. */
    public record PhuLuc(
            String id,
            String soPhuLuc,
            /* gia-han | chuyen-nhuong */
            String loai,
            /* requested | approved | rejected | signed | completed | void */
            String trangThai,
            String contractId,
            String soHopDong,
            String membershipId,
            String changeRequestId,
            String benChuyenTen,
            String benNhanTen,
            String hanCu,
            String hanMoi,
            long phi,
            String cheDoKy,
            String kyLuc,
            boolean coTep,
            String taoLuc) {
    }

    // ════════════════════════════════════════════════════════════════════
    // Theo vòng đời yêu cầu — gọi từ ChangeRequestService / dispatcher, trong transaction của họ
    // ════════════════════════════════════════════════════════════════════

    /** Tạo phụ lục cho một yêu cầu gia hạn / chuyển nhượng vừa gửi. Không truy được hợp đồng thì thôi. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void taoTuYeuCau(MembershipChangeRequest r, Long userId) {
        String loai = r.getRequestType();
        if (!GIA_HAN.equals(loai) && !CHUYEN_NHUONG.equals(loai)) return;
        Long tenantId = r.getTenant().getId();
        Membership m = r.getMembership();
        Contract c = hopDongCuaGoi(tenantId, m).orElse(null);
        if (c == null) {
            log.info("Yêu cầu {} ({}) không có hợp đồng gốc; không lập phụ lục", r.getId(), loai);
            return;
        }
        long thuTu = addendumRepository.countByTenantIdAndContractId(tenantId, c.getId()) + 1;
        ContractAddendum a = ContractAddendum.builder()
                .tenant(c.getTenant())
                .addendumNo(String.format("%s/PL%02d", c.getContractNo(), thuTu))
                .addendumType(loai)
                .contractId(c.getId())
                .membershipId(m.getId())
                .changeRequestId(r.getId())
                .oldValidUntil(GIA_HAN.equals(loai) ? m.getValidUntil() : null)
                .newValidUntil(GIA_HAN.equals(loai) ? r.getProposedValidUntil() : null)
                .transferorCustomerId(CHUYEN_NHUONG.equals(loai) && r.getOldParticipant() != null
                        && r.getOldParticipant().getCustomer() != null
                        ? r.getOldParticipant().getCustomer().getId() : null)
                .transfereeCustomerId(CHUYEN_NHUONG.equals(loai) && r.getNewCustomer() != null
                        ? r.getNewCustomer().getId() : null)
                .reason(r.getReason() == null || r.getReason().isBlank() ? "—" : r.getReason())
                .feeAmount(r.getTransferFeeAmount() == null ? BigDecimal.ZERO : r.getTransferFeeAmount())
                .feeReason(r.getTransferFeeReason())
                .workflowStatus("requested")
                .requestedBy(userId)
                .createdBy(userId)
                .build();
        addendumRepository.save(a);
        auditService.log("ContractAddendum", a.getId(), "CREATE", null, a.getAddendumNo());
    }

    /** Đồng bộ trạng thái phụ lục theo quyết định trên yêu cầu (duyệt / từ chối / huỷ). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void theoYeuCau(MembershipChangeRequest r) {
        addendumRepository.findByTenantIdAndChangeRequestId(r.getTenant().getId(), r.getId()).ifPresent(a -> {
            switch (r.getStatus()) {
                case "approved" -> {
                    a.setWorkflowStatus("approved");
                    a.setDecidedBy(r.getDecidedBy() == null ? null : r.getDecidedBy().getId());
                    a.setDecidedAt(r.getDecidedAt());
                }
                case "rejected" -> {
                    a.setWorkflowStatus("rejected");
                    a.setDecidedBy(r.getDecidedBy() == null ? null : r.getDecidedBy().getId());
                    a.setDecidedAt(r.getDecidedAt());
                    a.setDecisionReason(r.getDecisionReason());
                }
                case "cancelled" -> a.setWorkflowStatus("void");
                default -> {
                    return;
                }
            }
            addendumRepository.save(a);
        });
    }

    /**
     * Chặn áp dụng khi phụ lục chưa ký. Yêu cầu không có phụ lục (gói không từ hợp đồng, hoặc
     * gửi trước khi có tính năng này) thì không chặn.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void yeuCauDaKy(Long tenantId, Long changeRequestId) {
        addendumRepository.findByTenantIdAndChangeRequestId(tenantId, changeRequestId).ifPresent(a -> {
            if (!"signed".equals(a.getWorkflowStatus()) && !"completed".equals(a.getWorkflowStatus())) {
                throw new StateConflictException("ADDENDUM_NOT_SIGNED",
                        "Phụ lục " + a.getAddendumNo() + " chưa được ký. Ký phụ lục trước khi áp dụng.");
            }
        });
    }

    /** Yêu cầu đã áp dụng → phụ lục hoàn tất. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void hoanTat(Long tenantId, Long changeRequestId, OffsetDateTime luc) {
        addendumRepository.findByTenantIdAndChangeRequestId(tenantId, changeRequestId).ifPresent(a -> {
            if ("completed".equals(a.getWorkflowStatus())) return;
            a.setWorkflowStatus("completed");
            a.setCompletedAt(luc);
            addendumRepository.save(a);
            auditService.log("ContractAddendum", a.getId(), "COMPLETE", "signed", a.getAddendumNo());
        });
    }

    // ════════════════════════════════════════════════════════════════════
    // Lệnh của người dùng
    // ════════════════════════════════════════════════════════════════════

    /**
     * Ký phụ lục (sau khi yêu cầu đã được duyệt). Có ảnh chữ ký = ký trên màn; không có = ký giấy.
     * Nội dung được CHỐT tại đây ({@code terms_snapshot}): bản PDF đã ký luôn in từ snapshot này.
     */
    @Transactional
    public PhuLuc ky(Long id, String chuKy) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        ContractAddendum a = nap(p, id);
        Contract c = hopDong(p, a);
        doiQuyen(p, c, true);
        if ("signed".equals(a.getWorkflowStatus()) || "completed".equals(a.getWorkflowStatus())) {
            return view(a, c);
        }
        if (!"approved".equals(a.getWorkflowStatus())) {
            throw new StateConflictException("ADDENDUM_NOT_APPROVED",
                    "Chỉ ký được phụ lục đã duyệt (hiện: " + a.getWorkflowStatus() + ").");
        }
        OffsetDateTime luc = OffsetDateTime.now();
        a.setSignedAt(luc);
        if (chuKy != null && !chuKy.isBlank()) {
            if (!chuKy.startsWith("data:image/png;base64,")) {
                throw new FieldValidationException("chuKy", "Chữ ký phải là ảnh PNG.");
            }
            a.setSignatureMode("on_screen");
            a.setSignatureRef(chuKy);
        } else {
            a.setSignatureMode("paper");
        }
        NoiDungPhuLuc nd = dungNoiDung(p.getActiveTenantId(), a, c);
        try {
            a.setTermsSnapshot(objectMapper.writeValueAsString(nd));
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được nội dung phụ lục " + a.getAddendumNo(), e);
        }
        a.setWorkflowStatus("signed");
        addendumRepository.save(a);
        auditService.log("ContractAddendum", a.getId(), "SIGN", "approved", a.getSignatureMode());
        return view(a, c);
    }

    @Transactional(readOnly = true)
    public List<PhuLuc> cuaHopDong(Long contractId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Contract c = contractRepository.findByTenantIdAndId(p.getActiveTenantId(), contractId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract", contractId));
        doiQuyen(p, c, false);
        List<PhuLuc> out = new ArrayList<>();
        for (ContractAddendum a : addendumRepository.findByTenantIdAndContractIdOrderByIdAsc(p.getActiveTenantId(), contractId)) {
            out.add(view(a, c));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Optional<PhuLuc> cuaYeuCau(Long changeRequestId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        return addendumRepository.findByTenantIdAndChangeRequestId(p.getActiveTenantId(), changeRequestId)
                .map(a -> {
                    Contract c = hopDong(p, a);
                    doiQuyen(p, c, false);
                    return view(a, c);
                });
    }

    /**
     * PDF của phụ lục. Đã ký: tạo + LƯU ở lần xem đầu (từ snapshot lúc ký), các lần sau mở lại
     * đúng tệp. Chưa ký: bản xem trước dựng từ dữ liệu hiện tại, có chữ chìm, KHÔNG lưu.
     */
    @Transactional
    public HopDongPdfService.TepTaiVe taiPdf(Long id) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Long tenantId = p.getActiveTenantId();
        ContractAddendum a = nap(p, id);
        Contract c = hopDong(p, a);
        doiQuyen(p, c, false);
        boolean daKy = "signed".equals(a.getWorkflowStatus()) || "completed".equals(a.getWorkflowStatus());
        if (!daKy) {
            byte[] pdf = phuLucPdf.in(dungNoiDung(tenantId, a, c), false, null, null, null, c);
            return new HopDongPdfService.TepTaiVe(tenTep(a) + "-xem-truoc.pdf", pdf, HopDongPdfService.sha256(pdf));
        }
        var daCo = documentRepository.findByTenantIdAndAddendumId(tenantId, a.getId());
        if (daCo.isPresent()) {
            var d = daCo.get();
            return new HopDongPdfService.TepTaiVe(d.getFileName(), d.getContent(), d.getSha256());
        }
        NoiDungPhuLuc nd;
        try {
            nd = a.getTermsSnapshot() != null
                    ? objectMapper.readValue(a.getTermsSnapshot(), NoiDungPhuLuc.class)
                    : dungNoiDung(tenantId, a, c);
        } catch (Exception e) {
            throw new IllegalStateException("Snapshot phụ lục " + a.getAddendumNo() + " không đọc được", e);
        }
        byte[] pdf = phuLucPdf.in(nd, true, a.getSignatureMode(), a.getSignedAt(), a.getSignatureRef(), c);
        String sha = HopDongPdfService.sha256(pdf);
        documentRepository.save(ContractDocument.builder()
                .tenant(c.getTenant())
                .contractId(c.getId())
                .addendumId(a.getId())
                .kind(ContractDocument.ADDENDUM)
                .fileName(tenTep(a) + ".pdf")
                .contentType("application/pdf")
                .sizeBytes(pdf.length)
                .sha256(sha)
                .content(pdf)
                .termsSnapshot(a.getTermsSnapshot() != null ? a.getTermsSnapshot() : "{}")
                .reprinted(false)
                .createdBy(p.getUserId())
                .build());
        a.setContentHash(sha);
        a.setDocumentUrl("/api/v1/contract-addenda/" + a.getId() + "/document");
        addendumRepository.save(a);
        return new HopDongPdfService.TepTaiVe(tenTep(a) + ".pdf", pdf, sha);
    }

    // ════════════════════════════════════════════════════════════════════
    // Tiện ích
    // ════════════════════════════════════════════════════════════════════

    private NoiDungPhuLuc dungNoiDung(Long tenantId, ContractAddendum a, Contract c) {
        Membership m = membershipRepository.findByTenantIdAndId(tenantId, a.getMembershipId())
                .orElseThrow(() -> new ResourceNotFoundException("Membership", a.getMembershipId()));
        Customer benChuyen = khach(tenantId, a.getTransferorCustomerId());
        Customer benNhan = khach(tenantId, a.getTransfereeCustomerId());
        MembershipChangeRequest r = a.getChangeRequestId() == null ? null
                : changeRequestRepository.findByTenantIdAndId(tenantId, a.getChangeRequestId()).orElse(null);
        String quanHe = r != null && r.getOldParticipant() != null ? r.getOldParticipant().getRelationshipLabel() : null;
        OffsetDateTime hieuLuc = r == null ? null : r.getEffectiveAt();
        return phuLucPdf.dungNoiDung(a, c, m, benChuyen, benNhan, quanHe, hieuLuc);
    }

    private Customer khach(Long tenantId, Long id) {
        return id == null ? null : customerRepository.findByTenantIdAndId(tenantId, id).orElse(null);
    }

    private PhuLuc view(ContractAddendum a, Contract c) {
        Long tenantId = c.getTenant().getId();
        Customer benChuyen = khach(tenantId, a.getTransferorCustomerId());
        Customer benNhan = khach(tenantId, a.getTransfereeCustomerId());
        String maGoi = membershipRepository.findByTenantIdAndId(tenantId, a.getMembershipId())
                .map(Membership::getMembershipNo).orElse(null);
        return new PhuLuc(
                String.valueOf(a.getId()),
                a.getAddendumNo(),
                CHUYEN_NHUONG.equals(a.getAddendumType()) ? "chuyen-nhuong" : "gia-han",
                a.getWorkflowStatus(),
                String.valueOf(c.getId()),
                c.getContractNo(),
                String.valueOf(a.getMembershipId()),
                a.getChangeRequestId() == null ? null : String.valueOf(a.getChangeRequestId()),
                benChuyen == null ? null : benChuyen.getFullName(),
                benNhan == null ? null : benNhan.getFullName(),
                iso(a.getOldValidUntil()),
                iso(a.getNewValidUntil()),
                a.getFeeAmount() == null ? 0 : a.getFeeAmount().longValue(),
                a.getSignatureMode(),
                iso(a.getSignedAt()),
                documentRepository.findByTenantIdAndAddendumId(tenantId, a.getId()).isPresent(),
                iso(a.getCreatedAt()));
    }

    private ContractAddendum nap(TenantUserPrincipal p, Long id) {
        return addendumRepository.findByTenantIdAndId(p.getActiveTenantId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("ContractAddendum", id));
    }

    private Contract hopDong(TenantUserPrincipal p, ContractAddendum a) {
        return contractRepository.findByTenantIdAndId(p.getActiveTenantId(), a.getContractId())
                .orElseThrow(() -> new ResourceNotFoundException("Contract", a.getContractId()));
    }

    /**
     * Xem: người xem được hợp đồng HOẶC làm việc với hội viên tại CLB bán (phụ lục mở từ cả hai
     * màn). Ký: người lập yêu cầu thay đổi gói (MEMBER_MANAGE) hoặc người chốt hợp đồng.
     * Ngoài phạm vi thì 404, như hợp đồng.
     */
    private void doiQuyen(TenantUserPrincipal p, Contract c, boolean ky) {
        Long branchId = c.getOrder() == null || c.getOrder().getBranch() == null ? null : c.getOrder().getBranch().getId();
        List<String> ma = new ArrayList<>(ky ? QuyenHopDong.CHOT : QuyenHopDong.XEM);
        ma.add("MEMBER_MANAGE");
        if (!ky) ma.add("MEMBER_VIEW");
        boolean co = ma.stream().anyMatch(q -> permissionEvaluator.hasPermission(p, q, branchId));
        if (!co) {
            if (ky) throw new vn.vfl.crm.exception.InsufficientScopeException("MEMBER_MANAGE", branchId);
            throw new ResourceNotFoundException("Contract", c.getId());
        }
    }

    private Optional<Contract> hopDongCuaGoi(Long tenantId, Membership m) {
        if (m == null || m.getOrderItem() == null || m.getOrderItem().getOrder() == null) return Optional.empty();
        return contractRepository.findByTenantIdAndOrderId(tenantId, m.getOrderItem().getOrder().getId())
                .stream().findFirst();
    }

    private static String tenTep(ContractAddendum a) {
        return a.getAddendumNo().replace('/', '-');
    }

    private static String iso(OffsetDateTime t) {
        return t == null ? null : t.toString();
    }
}
