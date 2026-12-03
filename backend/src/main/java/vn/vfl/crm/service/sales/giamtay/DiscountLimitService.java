package vn.vfl.crm.service.sales.giamtay;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sales.DiscountLimitViews.DiscountLimits;
import vn.vfl.crm.dto.sales.DiscountLimitViews.DiscountLimitsInput;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.thamso.ThamSoTien;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Reads and changes the company's discount limits ({@code settings.thamSo.giamGiaTay}). Everyone
 * signed in may read them (the price preview shows them anyway); only company admins and the
 * executive board change them.
 */
@Service
public class DiscountLimitService {

    private final ThamSoTien thamSo;
    private final AuditService auditService;

    public DiscountLimitService(ThamSoTien thamSo, AuditService auditService) {
        this.thamSo = thamSo;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public DiscountLimits get() {
        ThamSoTien.HanMucGiam l = thamSo.hanMucGiam(TenantContext.getCurrentPrincipal().getActiveTenantId());
        return new DiscountLimits(l.tuApToiDa(), l.tranTong(), canEdit());
    }

    @Transactional
    public DiscountLimits save(DiscountLimitsInput in) {
        if (!canEdit()) {
            throw new ProblemException(403, "Chỉ Quản trị viên hoặc Ban điều hành được đổi hạn mức giảm giá.");
        }
        BigDecimal selfApply = in == null ? null : in.selfApplyRate();
        BigDecimal ceiling = in == null ? null : in.ceilingRate();
        ProblemException.Errors errors = new ProblemException.Errors();
        if (selfApply == null || selfApply.signum() < 0 || selfApply.compareTo(BigDecimal.ONE) >= 0) {
            errors.add("selfApplyRate", "Nhập tỷ lệ từ 0% đến dưới 100%.");
        }
        if (ceiling == null || ceiling.signum() <= 0 || ceiling.compareTo(BigDecimal.ONE) >= 0) {
            errors.add("ceilingRate", "Nhập tỷ lệ lớn hơn 0% và dưới 100%.");
        } else if (selfApply != null && ceiling.compareTo(selfApply) < 0) {
            errors.add("ceilingRate", "Trần tối đa không được thấp hơn hạn mức tự áp.");
        }
        errors.throwIfAny("Hạn mức giảm giá chưa hợp lệ.");

        Long tenantId = TenantContext.getCurrentPrincipal().getActiveTenantId();
        ThamSoTien.HanMucGiam before = thamSo.hanMucGiam(tenantId);
        // Ratios are stored with 4 digits (0.3000 = 30%), like discount_approval_requests.requested_rate.
        ThamSoTien.HanMucGiam after = thamSo.saveDiscountLimits(tenantId,
                selfApply.setScale(4, java.math.RoundingMode.HALF_UP), ceiling.setScale(4, java.math.RoundingMode.HALF_UP));
        auditService.log("DiscountLimits", tenantId, "UPDATE_DISCOUNT_LIMITS",
                Map.of("tuApToiDa", before.tuApToiDa().toPlainString(), "tranTong", before.tranTong().toPlainString()),
                Map.of("tuApToiDa", after.tuApToiDa().toPlainString(), "tranTong", after.tranTong().toPlainString()),
                null);
        return new DiscountLimits(after.tuApToiDa(), after.tranTong(), true);
    }

    private static boolean canEdit() {
        return TenantContext.hasRole("ADMIN") || TenantContext.hasRole("DIRECTOR");
    }
}
