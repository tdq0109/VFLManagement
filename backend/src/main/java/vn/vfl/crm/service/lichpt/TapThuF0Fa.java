package vn.vfl.crm.service.lichpt;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Luật buổi tập thử PT F0 / FA (31/10/2026).
 *
 * <ul>
 *   <li><b>Khách tiềm năng</b> (lead chưa là hội viên): mỗi lead một F0 rồi một FA — như trước. Buổi huỷ
 *       hoặc vắng không tính, đặt lại được.</li>
 *   <li><b>Hội viên</b> (khách đang có gói hiệu lực, mọi loại gói): <b>1 F0 + 1 FA mỗi chu kỳ
 *       {@value #CHU_KY_THANG} tháng</b>. Chu kỳ neo vào ngày khách thành hội viên ({@code members.joined_at};
 *       chưa có hồ sơ hội viên thì ngày bắt đầu gói sớm nhất đang hiệu lực): [mốc, mốc + 3 tháng),
 *       [mốc + 3 tháng, mốc + 6 tháng)… Buổi thuộc chu kỳ chứa GIỜ TẬP của nó. FA đặt sau F0 cùng chu kỳ.
 *       Buổi huỷ / vắng không tính.</li>
 * </ul>
 *
 * <p>Buổi thử của hội viên mang {@code trial_customer_type} {@value #KH_HOI_VIEN_MOI} (chu kỳ đầu) hoặc
 * {@value #KH_HOI_VIEN}; buổi của khách tiềm năng để trống — chỉ dòng trống mới chịu index
 * {@code ux_bookings_lead_trial_session} (V51), vì lead "Bán thêm" của hội viên sống qua nhiều chu kỳ.
 */
@Component
public class TapThuF0Fa {

    public static final int CHU_KY_THANG = 3;
    public static final String KH_HOI_VIEN_MOI = "NEW MBS";
    public static final String KH_HOI_VIEN = "MBS ON FLOOR";

    private static final DateTimeFormatter NGAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    @PersistenceContext
    private EntityManager em;

    /** Chu kỳ {@code so} (từ 0): [tu, den) theo giờ CLB. */
    public record ChuKy(int so, OffsetDateTime tu, OffsetDateTime den) {}

    /** Một buổi F0 / FA đã tính vào chu kỳ. {@code soBuoi}: 1 = F0, 2 = FA. */
    public record BuoiThu(long bookingId, int soBuoi, String trangThai, OffsetDateTime batDau) {}

    /** Kết quả kiểm: số thứ tự buổi (1 = F0, 2 = FA) và loại khách ghi vào booking. */
    public record KetQua(short soBuoi, String loaiKhach, ChuKy chuKy) {}

    public static short soCua(String loai) {
        String l = loai == null ? "" : loai.trim().toLowerCase();
        return switch (l) {
            case "f0" -> (short) 1;
            case "fa" -> (short) 2;
            default -> throw ProblemException.field(400, "Loại buổi thử không hợp lệ.", "loai", "Chọn F0 hoặc FA.");
        };
    }

    /** Chu kỳ chứa {@code luc}, neo vào {@code moc}. Trước mốc = chu kỳ 0. */
    public static ChuKy chuKy(OffsetDateTime moc, OffsetDateTime luc, ZoneId zone) {
        LocalDate dau = moc.atZoneSameInstant(zone).toLocalDate();
        LocalDate ngay = luc.atZoneSameInstant(zone).toLocalDate();
        int so = 0;
        if (ngay.isAfter(dau)) {
            so = (int) (ChronoUnit.MONTHS.between(dau, ngay) / CHU_KY_THANG);
            /* Mốc chu kỳ = mốc gốc + 3k tháng (plusMonths lùi về cuối tháng: 30/11 + 3 tháng = 28/02). MONTHS.between
               lại so ngày-trong-tháng (28 < 30 → chưa đủ tháng), nên chỉnh hai chiều theo đúng các mốc đó. */
            while (!dau.plusMonths((long) CHU_KY_THANG * (so + 1)).isAfter(ngay)) so++;
            while (so > 0 && dau.plusMonths((long) CHU_KY_THANG * so).isAfter(ngay)) so--;
        }
        LocalDate tu = dau.plusMonths((long) CHU_KY_THANG * so);
        LocalDate den = dau.plusMonths((long) CHU_KY_THANG * (so + 1));
        return new ChuKy(so, tu.atStartOfDay(zone).toOffsetDateTime(), den.atStartOfDay(zone).toOffsetDateTime());
    }

    /**
     * Mốc tính chu kỳ của hội viên; {@code null} = khách không có gói đang hiệu lực (không phải hội viên
     * đang tập). Người dùng gói = người tham gia gói ({@code membership_participants}), trống thì người mua.
     */
    public OffsetDateTime mocHoiVien(long tenantId, long customerId) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        select (select min(mb.joined_at) from members mb
                                 where mb.tenant_id = :t and mb.customer_id = :c) as vao,
                               (select min(m.valid_from) from membership_participants p
                                  join memberships m on m.tenant_id = p.tenant_id and m.id = p.membership_id
                                  join order_items oi on oi.tenant_id = m.tenant_id and oi.id = m.order_item_id
                                  join orders o on o.tenant_id = oi.tenant_id and o.id = oi.order_id
                                 where p.tenant_id = :t and m.status = 'active'
                                   and (p.valid_until is null or p.valid_until > now())
                                   and coalesce(p.customer_id, o.customer_id) = :c) as goi,
                               exists (select 1 from membership_participants p
                                  join memberships m on m.tenant_id = p.tenant_id and m.id = p.membership_id
                                  join order_items oi on oi.tenant_id = m.tenant_id and oi.id = m.order_item_id
                                  join orders o on o.tenant_id = oi.tenant_id and o.id = oi.order_id
                                 where p.tenant_id = :t and m.status = 'active'
                                   and (p.valid_until is null or p.valid_until > now())
                                   and coalesce(p.customer_id, o.customer_id) = :c) as co_goi
                        """)
                .setParameter("t", tenantId).setParameter("c", customerId).getSingleResult();
        if (!Boolean.TRUE.equals(r[2])) return null;
        OffsetDateTime vao = thoiDiem(r[0]);
        if (vao != null) return vao;
        OffsetDateTime goi = thoiDiem(r[1]);
        return goi != null ? goi : OffsetDateTime.now();
    }

    /** Các buổi F0 / FA (không huỷ, không vắng) của khách trong khoảng [tu, den), trừ booking {@code boQua}. */
    public List<BuoiThu> buoiTrongKhoang(long tenantId, long customerId, OffsetDateTime tu, OffsetDateTime den,
                                         long boQua) {
        List<BuoiThu> out = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select b.id, b.trial_session_no, b.status, s.starts_at
                          from bookings b
                          join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                         where b.tenant_id = :t and b.customer_id = :c and b.is_trial and s.session_kind = 'pt'
                           and b.trial_session_no in (1, 2) and b.status not in ('cancelled', 'no_show')
                           and s.starts_at >= :tu and s.starts_at < :den and b.id <> :bo
                         order by s.starts_at, b.id
                        """)
                .setParameter("t", tenantId).setParameter("c", customerId)
                .setParameter("tu", tu).setParameter("den", den).setParameter("bo", boQua)
                .getResultList()) {
            Object[] r = (Object[]) row;
            out.add(new BuoiThu(((Number) r[0]).longValue(), ((Number) r[1]).intValue(), (String) r[2], thoiDiem(r[3])));
        }
        return out;
    }

    /**
     * Kiểm F0 / FA của hội viên cho buổi lúc {@code batDau}. Khoá dòng khách để hai người đặt cùng lúc
     * không cùng lấy một suất. {@code boQua}: booking đang đổi lịch (0 khi đặt mới).
     */
    public KetQua kiemHoiVien(long tenantId, long customerId, OffsetDateTime moc, String loai,
                              OffsetDateTime batDau, ZoneId zone, long boQua) {
        short so = soCua(loai);
        em.createNativeQuery("select id from customers where tenant_id = :t and id = :c for update")
                .setParameter("t", tenantId).setParameter("c", customerId).getResultList();
        ChuKy ck = chuKy(moc, batDau, zone);
        List<BuoiThu> da = buoiTrongKhoang(tenantId, customerId, ck.tu(), ck.den(), boQua);
        BuoiThu f0 = da.stream().filter(b -> b.soBuoi() == 1).findFirst().orElse(null);
        BuoiThu fa = da.stream().filter(b -> b.soBuoi() == 2).findFirst().orElse(null);
        String khoang = khoang(ck);
        if (so == 1 && f0 != null) {
            throw new ProblemException(409, "Hội viên đã có buổi F0 trong chu kỳ " + khoang + " (ngày "
                    + ngay(f0.batDau(), zone) + "). Chu kỳ mới bắt đầu " + ngay(ck.den(), zone) + ".",
                    Map.of("loai", List.of("Đã dùng F0 chu kỳ này.")), "TRIAL_QUOTA_USED");
        }
        if (so == 2) {
            if (fa != null) {
                throw new ProblemException(409, "Hội viên đã có buổi FA trong chu kỳ " + khoang + " (ngày "
                        + ngay(fa.batDau(), zone) + "). Chu kỳ mới bắt đầu " + ngay(ck.den(), zone) + ".",
                        Map.of("loai", List.of("Đã dùng FA chu kỳ này.")), "TRIAL_QUOTA_USED");
            }
            if (f0 == null) {
                throw new ProblemException(409, "Hội viên chưa có buổi F0 trong chu kỳ " + khoang
                        + " — đặt F0 trước rồi mới đặt FA.", Map.of("loai", List.of("Đặt F0 trước.")), "TRIAL_F0_FIRST");
            }
            if (!batDau.isAfter(f0.batDau())) {
                throw ProblemException.field(409, "Buổi FA phải sau buổi F0 (" + ngay(f0.batDau(), zone) + ").",
                        "batDau", "Chọn giờ sau buổi F0.");
            }
        }
        return new KetQua(so, ck.so() == 0 ? KH_HOI_VIEN_MOI : KH_HOI_VIEN, ck);
    }

    /**
     * Luật của khách tiềm năng: mỗi lead một F0 rồi một FA (đếm cả buổi thử Club có số như trước), không
     * tính buổi huỷ / vắng và buổi thử của hội viên. {@code loai} trống = tự xếp (quá hai buổi thì không số).
     */
    public Short kiemLead(long tenantId, long leadId, String loai, long boQua) {
        long daCo = ((Number) em.createNativeQuery("""
                        select count(*) from bookings b
                         where b.tenant_id = :t and b.lead_id = :l and b.is_trial and b.trial_session_no is not null
                           and b.trial_customer_type is null and b.status not in ('cancelled', 'no_show')
                           and b.id <> :bo
                        """)
                .setParameter("t", tenantId).setParameter("l", leadId).setParameter("bo", boQua)
                .getSingleResult()).longValue();
        Short soBuoi = daCo < 2 ? (short) (daCo + 1) : null; // CHECK: trial_session_no ∈ {1, 2}
        if (loai == null || loai.isBlank()) return soBuoi;
        short muon = soCua(loai);
        if (soBuoi == null || soBuoi != muon) {
            throw ProblemException.field(409, daCo >= 2 ? "Lead đã dùng đủ hai buổi thử F0 và FA."
                            : muon == 1 ? "Lead đã có buổi F0 — buổi tiếp theo là FA." : "Lead chưa có buổi F0.",
                    "lanThu", daCo >= 2 ? "Đã đủ F0 và FA." : muon == 1 ? "Chọn FA." : "Đặt F0 trước.");
        }
        return soBuoi;
    }

    public static String khoang(ChuKy ck) {
        return ck.tu().format(NGAY) + " – " + ck.den().minusDays(1).format(NGAY);
    }

    private static String ngay(OffsetDateTime t, ZoneId zone) {
        return t == null ? "" : t.atZoneSameInstant(zone).format(NGAY);
    }

    static OffsetDateTime thoiDiem(Object o) {
        if (o == null) return null;
        if (o instanceof OffsetDateTime t) return t;
        if (o instanceof java.time.Instant i) return i.atOffset(java.time.ZoneOffset.UTC);
        if (o instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        if (o instanceof java.time.ZonedDateTime z) return z.toOffsetDateTime();
        throw new IllegalStateException("Không đọc được thời điểm: " + o.getClass());
    }
}
