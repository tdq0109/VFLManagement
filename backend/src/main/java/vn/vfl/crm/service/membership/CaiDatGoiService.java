package vn.vfl.crm.service.membership;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.membership.CaiDatGoiDtos;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.repository.TenantRepository;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.transfer.TransferPolicy;
import vn.vfl.crm.service.thamso.ThamSoGoi;

import java.util.Arrays;

/**
 * Cài đặt chuyển nhượng ({@code settings.membership.transfer}) và gia hạn gói đã hết hạn
 * ({@code settings.thamSo.giaHan}). Chỉ ghi đúng các khoá của mình, giữ nguyên phần còn lại.
 */
@Service
@RequiredArgsConstructor
public class CaiDatGoiService {

    /** {@code settings.membership.focTeachingFee}: fixed fee per FOC session taught (V87). */
    static final String FOC_TEACHING_FEE = "focTeachingFee";
    static final long MAX_FOC_TEACHING_FEE = 100_000_000L;

    private final TenantRepository tenantRepository;
    private final ThamSoGoi thamSoGoi;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;
    private final FreeServiceUses freeUses;

    @Transactional(readOnly = true)
    public CaiDatGoiDtos.CaiDat xem() {
        Long tenantId = TenantContext.getCurrentTenantId();
        JsonNode t = doc(tenant(tenantId)).path("membership").path("transfer");
        var giaHan = thamSoGoi.giaHanHetHan(tenantId);
        boolean duocSua = TenantContext.getCurrentPrincipal().getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        return new CaiDatGoiDtos.CaiDat(
                new CaiDatGoiDtos.ChuyenNhuong(t.path("configured").asBoolean(false),
                        t.path("feeApplies").asBoolean(false),
                        t.path("requireRecipientAtSameBranch").asBoolean(false),
                        t.path("futureBookingHandling").asText("BLOCK_TRANSFER")),
                new CaiDatGoiDtos.GiaHan(giaHan.cho(), giaHan.trongNgay()),
                duocSua,
                freeServiceUses(freeUses.company(tenantId)),
                doc(tenant(tenantId)).path("membership").path(FOC_TEACHING_FEE).asLong(0));
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public CaiDatGoiDtos.CaiDat luu(CaiDatGoiDtos.CaiDat in) {
        if (in == null || in.chuyenNhuong() == null || in.giaHan() == null) {
            throw new FieldValidationException("chuyenNhuong", "Thiếu thông tin cài đặt.");
        }
        var cn = in.chuyenNhuong();
        if (Arrays.stream(TransferPolicy.FutureBookingHandling.values())
                .noneMatch(v -> v.name().equals(cn.lichDaDat()))) {
            throw new FieldValidationException("lichDaDat", "Chọn cách xử lý lịch đã đặt.");
        }
        int ngay = in.giaHan().hetHanTrongNgay();
        if (ngay < 0 || ngay > 3650) {
            throw new FieldValidationException("hetHanTrongNgay", "Từ 0 đến 3650 ngày.");
        }
        var free = in.freeServiceUses();
        if (free != null) {
            for (var e : java.util.Map.of("transfer", free.transfer(), "upgrade", free.upgrade(),
                    "freeze", free.freeze()).entrySet()) {
                if (e.getValue() < 0 || e.getValue() > FreeServiceUses.MAX_USES) {
                    throw new FieldValidationException("freeServiceUses." + e.getKey(), "Từ 0 đến 99 lần.");
                }
            }
        }
        Long fee = in.focTeachingFee();
        if (fee != null && (fee < 0 || fee > MAX_FOC_TEACHING_FEE)) {
            throw new FieldValidationException("focTeachingFee", "Từ 0 đến 100.000.000đ.");
        }
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = tenant(tenantId);
        ObjectNode goc = doc(tenant);
        String truoc = goc.toString();
        ObjectNode transfer = con(con(goc, "membership"), "transfer");
        transfer.put("configured", cn.bat());
        transfer.put("feeApplies", cn.coPhi());
        transfer.put("requireRecipientAtSameBranch", cn.nguoiNhanCungClb());
        transfer.put("futureBookingHandling", cn.lichDaDat());
        ObjectNode giaHan = con(con(goc, "thamSo"), "giaHan");
        giaHan.put("choGiaHanHetHan", in.giaHan().choGiaHanHetHan());
        giaHan.put("hetHanTrongNgay", ngay);
        if (free != null) {
            ObjectNode f = con(con(goc, "membership"), "freeServiceUses");
            f.put(FreeServiceUses.TRANSFER, free.transfer());
            f.put(FreeServiceUses.UPGRADE, free.upgrade());
            f.put(FreeServiceUses.FREEZE, free.freeze());
        }
        if (fee != null) con(goc, "membership").put(FOC_TEACHING_FEE, fee);
        tenant.setSettings(goc.toString());
        tenantRepository.save(tenant);
        auditService.log("TenantSettings", tenantId, "UPDATE_SETTINGS", truoc, goc.toString());
        return xem();
    }

    private static CaiDatGoiDtos.FreeServiceUses freeServiceUses(FreeServiceUses.CompanyUses c) {
        return new CaiDatGoiDtos.FreeServiceUses(c.transfer(), c.upgrade(), c.freeze());
    }

    private Tenant tenant(Long tenantId) {
        return tenantRepository.findById(tenantId)
                .orElseThrow(() -> new IllegalStateException("Tenant not found"));
    }

    private ObjectNode doc(Tenant tenant) {
        String s = tenant.getSettings();
        if (s == null || s.isBlank()) return objectMapper.createObjectNode();
        try {
            return (ObjectNode) objectMapper.readTree(s);
        } catch (JsonProcessingException e) {
            // Không ghi đè một settings đang hỏng.
            throw new IllegalStateException("settings của công ty không đọc được", e);
        }
    }

    private static ObjectNode con(ObjectNode cha, String ten) {
        return cha.get(ten) instanceof ObjectNode co ? co : cha.putObject(ten);
    }
}
