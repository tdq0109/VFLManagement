package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.membership.CaiDatGoiDtos;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.sales.PhiYeuCauService;
import vn.vfl.crm.service.sales.pricing.ThueVat;
import vn.vfl.crm.service.thamso.ThamSoGoi;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Xem trước hạn mới và phí của yêu cầu gia hạn / chuyển nhượng, trước khi gửi. 15/12/2026: also the fee of an
 * upgrade or a freeze, and whether this use is one of the package's free uses.
 */
@Service
@RequiredArgsConstructor
public class BaoPhiService {

    private final MembershipRepository membershipRepository;
    private final PhiYeuCauService phiYeuCau;
    private final ThamSoGoi thamSoGoi;
    private final PermissionEvaluator permissionEvaluator;
    private final FreeServiceUses freeUses;
    private final vn.vfl.crm.service.membership.transfer.TransferPolicyProvider transferPolicies;

    @Transactional(readOnly = true)
    public CaiDatGoiDtos.BaoPhi baoPhi(Long membershipId, String loai, Integer soNgay, String lyDo, BigDecimal soTien) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Long tenantId = p.getActiveTenantId();
        Membership m = membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
        Long branchId = m.getOrderItem() == null || m.getOrderItem().getOrder() == null
                || m.getOrderItem().getOrder().getBranch() == null ? null
                : m.getOrderItem().getOrder().getBranch().getId();
        permissionEvaluator.requirePermission(p, "PACKAGE_CHANGE_REQUEST", branchId);

        if ("transfer".equals(loai)) {
            if (freeUses.isFree(tenantId, m.getId(), FreeServiceUses.TRANSFER, null)) {
                return new CaiDatGoiDtos.BaoPhi(null, null, null, null, false, true);
            }
            if (soTien != null && soTien.signum() > 0) {
                return phi(tenantId, PhiYeuCauService.LOAI_CHUYEN_NHUONG, branchId, soTien, 1, null, null);
            }
            /* 15/12/2026: the fee is the transfer service-fee product, charged when Cài đặt gói says so. */
            boolean charged = transferPolicies.forTenant(tenantId)
                    .map(vn.vfl.crm.service.membership.transfer.TransferPolicy::feeApplies).orElse(false);
            if (!charged) return new CaiDatGoiDtos.BaoPhi(null, null, null, null, false);
            return phi(tenantId, PhiYeuCauService.LOAI_CHUYEN_NHUONG, branchId, null, 1, null, null);
        }
        if ("upgrade".equals(loai)) {
            if (freeUses.isFree(tenantId, m.getId(), FreeServiceUses.UPGRADE, null)) {
                return new CaiDatGoiDtos.BaoPhi(null, null, null, null, false, true);
            }
            return phi(tenantId, PhiYeuCauService.LOAI_NANG_CAP, branchId, null, 1, null, null);
        }
        if ("freeze".equals(loai)) {
            if (freeUses.isFree(tenantId, m.getId(), FreeServiceUses.FREEZE, null)) {
                return new CaiDatGoiDtos.BaoPhi(null, null, null, null, false, true);
            }
            if (soNgay == null || soNgay < 1 || soNgay > 3650) return new CaiDatGoiDtos.BaoPhi(null, null, null, null, false);
            return phi(tenantId, PhiYeuCauService.LOAI_TAM_KHOA, branchId, null,
                    PhiYeuCauService.freezeMonthsForDays(soNgay), null, null);
        }
        if (!"extension".equals(loai)) {
            throw new FieldValidationException("type", "Chỉ xem phí gia hạn, chuyển nhượng, nâng cấp hoặc bảo lưu.");
        }
        OffsetDateTime luc = OffsetDateTime.now();
        String chan = GiaHanLuat.lyDoKhongGiaHan(m, thamSoGoi.giaHanHetHan(tenantId), luc);
        if (chan != null) return new CaiDatGoiDtos.BaoPhi(chan, m.getValidUntil(), null, null, false);
        if (m.getValidUntil() == null || soNgay == null || soNgay < 1 || soNgay > 3650) {
            return new CaiDatGoiDtos.BaoPhi(null, m.getValidUntil(), null, null, false);
        }
        OffsetDateTime hanMoi = (GiaHanLuat.daHetHan(m, luc) ? luc : m.getValidUntil()).plusDays(soNgay);
        if (!GiaHanLuat.CO_PHI.equals(GiaHanLuat.lyDoVao(lyDo))) {
            return new CaiDatGoiDtos.BaoPhi(null, m.getValidUntil(), hanMoi, null, false);
        }
        return phi(tenantId, PhiYeuCauService.LOAI_GIA_HAN, branchId, null, soNgay, m.getValidUntil(), hanMoi);
    }

    private CaiDatGoiDtos.BaoPhi phi(Long tenantId, String loai, Long branchId, BigDecimal donGia, int soLuong,
                                     OffsetDateTime hanCu, OffsetDateTime hanMoi) {
        var pv = phiYeuCau.sanPhamPhi(tenantId, loai, branchId);
        if (pv.isEmpty()) return new CaiDatGoiDtos.BaoPhi(null, hanCu, hanMoi, null, true);
        ProductVersion v = pv.get();
        BigDecimal thue = v.getTaxRate() == null ? BigDecimal.ZERO : v.getTaxRate();
        BigDecimal tong = ThueVat.dongDon(donGia != null ? donGia : v.getListPriceGross(), soLuong,
                BigDecimal.ZERO, BigDecimal.ZERO, thue).gross();
        return new CaiDatGoiDtos.BaoPhi(null, hanCu, hanMoi, tong, false);
    }
}
