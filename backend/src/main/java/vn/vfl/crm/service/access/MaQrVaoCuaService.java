package vn.vfl.crm.service.access;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.checkin.CheckInQuayViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Mã QR vào cửa của khách (CHK-01): khách đưa mã trước camera ở quầy, màn check-in nhận ra đúng người.
 *
 * <h2>Vì sao không in thẳng mã khách</h2>
 *
 * Màn quầy đã nhận mã khách / mã hội viên / số gói khi quét. Nhưng các mã đó đoán được (CUS0012, HV-0012…)
 * và không thu hồi được: ai biết mã là tạo được QR vào cửa. Mã ở đây là chuỗi ngẫu nhiên 160 bit, chỉ lưu
 * bản băm SHA-256 ({@code access_tokens.token_hash}) — lộ DB không lộ mã — và trả mã gốc đúng MỘT lần lúc
 * cấp. Mất mã thì cấp lại: mã cũ bị thu hồi ngay.
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Mỗi khách một mã còn dùng được. Cấp mới thu hồi mọi mã QR còn mở của khách.</li>
 *   <li>Mã gắn với người dùng của một gói đang dùng (bảng {@code access_tokens} trỏ
 *       {@code membership_participants}); khách chưa có gói thì chưa cấp — vào cửa vẫn đòi gói.</li>
 *   <li>Hạn {@value #HAN_NGAY} ngày. Mã còn hạn không tự cho vào: quầy vẫn kiểm quyền vào cửa như mọi lần.</li>
 *   <li>Quyền: {@code CHECKIN_PERFORM} (lễ tân) hoặc {@code MEMBER_MANAGE} (quản lý hội viên) tại CLB.</li>
 *   <li>Nhật ký ghi việc cấp / thu hồi, không ghi mã hay bản băm.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class MaQrVaoCuaService {

    static final String LOAI = "qr";
    static final int HAN_NGAY = 365;
    /** Tiền tố để người và máy nhận ra đây là mã vào cửa; phần sau là base32 (A–Z, 2–7) cho QR gọn. */
    static final String TIEN_TO = "VFL-";
    private static final char[] BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public CheckInQuayViews.TrangThaiMaQr trangThai(Long khachId, Long locationId) {
        long tenantId = kiemQuyen(khachId, locationId);
        List<?> r = em.createNativeQuery("""
                        select k.issued_at, k.expires_at from access_tokens k
                          join membership_participants p on p.tenant_id = k.tenant_id and p.id = k.participant_id
                         where k.tenant_id = :t and p.customer_id = :c and k.token_type = :loai
                           and k.revoked_at is null and (k.expires_at is null or k.expires_at > now())
                         order by k.issued_at desc limit 1""")
                .setParameter("t", tenantId).setParameter("c", khachId).setParameter("loai", LOAI)
                .getResultList();
        if (r.isEmpty()) return new CheckInQuayViews.TrangThaiMaQr(false, null, null, coGoiDangDung(tenantId, khachId));
        Object[] d = (Object[]) r.getFirst();
        return new CheckInQuayViews.TrangThaiMaQr(true, iso(d[0]), iso(d[1]), true);
    }

    @Transactional
    public CheckInQuayViews.MaQr cap(Long khachId, Long locationId) {
        long tenantId = kiemQuyen(khachId, locationId);
        Long participantId = nguoiDungGoi(tenantId, khachId);
        if (participantId == null) {
            throw new ProblemException(409, "Khách chưa có gói đang dùng — cấp mã QR sau khi gói được kích hoạt.",
                    null, "NO_ACTIVE_PACKAGE");
        }
        int daThuHoi = thuHoiTatCa(tenantId, khachId);

        String ma = sinhMa();
        OffsetDateTime luc = OffsetDateTime.now();
        OffsetDateTime het = luc.plus(Duration.ofDays(HAN_NGAY));
        Number id = (Number) em.createNativeQuery("""
                        insert into access_tokens (tenant_id, participant_id, token_hash, token_type, issued_at,
                                                   expires_at, created_at, updated_at)
                        values (:t, :p, :h, :loai, :luc, :het, :luc, :luc)
                        returning id""")
                .setParameter("t", tenantId).setParameter("p", participantId)
                .setParameter("h", AccessTokenService.hashToken(ma)).setParameter("loai", LOAI)
                .setParameter("luc", luc).setParameter("het", het)
                .getSingleResult();
        auditService.log("Customer", khachId, "ACCESS_QR_ISSUE", null,
                Map.of("accessTokenId", id.longValue(), "thuHoiMaCu", daThuHoi, "locationId", locationId));
        return new CheckInQuayViews.MaQr(ma, luc.toInstant().toString(), het.toInstant().toString());
    }

    @Transactional
    public void thuHoi(Long khachId, Long locationId) {
        long tenantId = kiemQuyen(khachId, locationId);
        int n = thuHoiTatCa(tenantId, khachId);
        if (n > 0) {
            auditService.log("Customer", khachId, "ACCESS_QR_REVOKE", null,
                    Map.of("soMa", n, "locationId", locationId));
        }
    }

    /* ─────────────── nội bộ ─────────────── */

    private long kiemQuyen(Long khachId, Long locationId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        if (locationId == null) throw ProblemException.field(400, "Chọn CLB.", "locationId", "Chọn CLB.");
        long tenantId = p.getActiveTenantId();
        boolean duoc = permissionEvaluator.hasPermission(p, MaQuyenSrs.CHECKIN_PERFORM, locationId)
                || permissionEvaluator.hasPermission(p, "MEMBER_MANAGE", locationId);
        if (!duoc) {
            throw new ProblemException(403, "Bạn không có quyền cấp mã vào cửa ở CLB này.", null, "PERMISSION_DENIED");
        }
        boolean coKhach = !em.createNativeQuery("select 1 from customers where tenant_id = :t and id = :c")
                .setParameter("t", tenantId).setParameter("c", khachId).getResultList().isEmpty();
        if (!coKhach) throw ProblemException.notFound("Không tìm thấy khách.");
        return tenantId;
    }

    /** Người dùng gói còn dùng được của khách: gói hết hạn muộn nhất trước. */
    private Long nguoiDungGoi(long tenantId, long khachId) {
        List<?> r = em.createNativeQuery("""
                        select p.id from membership_participants p
                          join memberships m on m.tenant_id = p.tenant_id and m.id = p.membership_id
                         where p.tenant_id = :t and p.customer_id = :c
                           and (p.valid_until is null or p.valid_until > now())
                           and m.status in ('active', 'frozen', 'scheduled', 'exhausted')
                         order by m.valid_until desc nulls first, p.id desc limit 1""")
                .setParameter("t", tenantId).setParameter("c", khachId).getResultList();
        return r.isEmpty() ? null : ((Number) r.getFirst()).longValue();
    }

    private boolean coGoiDangDung(long tenantId, long khachId) {
        return nguoiDungGoi(tenantId, khachId) != null;
    }

    private int thuHoiTatCa(long tenantId, long khachId) {
        return em.createNativeQuery("""
                        update access_tokens k set revoked_at = now(), updated_at = now()
                          from membership_participants p
                         where p.tenant_id = k.tenant_id and p.id = k.participant_id
                           and k.tenant_id = :t and p.customer_id = :c and k.token_type = :loai and k.revoked_at is null""")
                .setParameter("t", tenantId).setParameter("c", khachId).setParameter("loai", LOAI)
                .executeUpdate();
    }

    /** "VFL-" + 32 ký tự base32 = 160 bit ngẫu nhiên. */
    static String sinhMa() {
        byte[] b = new byte[20];
        RANDOM.nextBytes(b);
        StringBuilder s = new StringBuilder(TIEN_TO);
        int dem = 0, demBit = 0;
        for (byte x : b) {
            dem = (dem << 8) | (x & 0xff);
            demBit += 8;
            while (demBit >= 5) {
                s.append(BASE32[(dem >>> (demBit - 5)) & 31]);
                demBit -= 5;
            }
        }
        return s.toString();
    }

    private static String iso(Object t) {
        if (t == null) return null;
        if (t instanceof java.time.Instant i) return i.toString();
        if (t instanceof OffsetDateTime o) return o.toInstant().toString();
        if (t instanceof java.sql.Timestamp ts) return ts.toInstant().toString();
        return t.toString();
    }
}
