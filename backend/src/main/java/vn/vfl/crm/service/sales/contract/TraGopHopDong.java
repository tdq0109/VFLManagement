package vn.vfl.crm.service.sales.contract;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.sales.HopDongViews;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Đặt cọc / trả góp (03/11/2026).
 *
 * <h2>Ngưỡng phát hành</h2>
 * Mỗi gói có {@code product_versions.activation_payment_ratio} — "% tối thiểu phải thu" khai ở màn Sản phẩm
 * (mặc định 100% = thu đủ như trước). Ngưỡng của hợp đồng = Σ thành tiền dòng × tỉ lệ của gói dòng đó. Đạt
 * ngưỡng thì phát hành → ký → kích hoạt được (kích hoạt gói vẫn do P02 kiểm theo đúng tỉ lệ đã chụp vào gói).
 *
 * <h2>Lịch kỳ góp</h2>
 * {@code payment_installments} của đơn: mỗi kỳ một hạn trả và số tiền; tổng các kỳ = tổng hợp đồng. Tiền đã
 * thu (thuần, sau hoàn) trả dần các kỳ theo thứ tự — không cần phân bổ từng phiếu. Quá hạn CHỈ CẢNH BÁO
 * (chủ repo 03/11): check-in / đặt lịch PT vẫn cho, có cảnh báo; Sale phụ trách nhận thông báo.
 */
@Service
public class TraGopHopDong {

    @PersistenceContext
    private EntityManager em;

    /**
     * Số tiền tối thiểu phải thu để phát hành hợp đồng của đơn (VND, làm tròn đồng).
     * S-15: a product with an activation minimum amount counts that amount × quantity, capped at the line total;
     * otherwise the line counts its ratio share.
     */
    @Transactional(readOnly = true)
    public BigDecimal nguongPhatHanh(Long tenantId, Long orderId) {
        Object r = em.createNativeQuery("""
                        select coalesce(sum(case
                                   when v.activation_min_amount is not null
                                       then least(round(v.activation_min_amount * i.quantity, 0), i.gross_amount)
                                   else round(i.gross_amount * coalesce(v.activation_payment_ratio, 1), 0) end), 0)
                          from order_items i
                          left join product_versions v on v.tenant_id = i.tenant_id and v.id = i.product_version_id
                         where i.tenant_id = :t and i.order_id = :o""")
                .setParameter("t", tenantId).setParameter("o", orderId).getSingleResult();
        return r == null ? BigDecimal.ZERO : new BigDecimal(r.toString()).setScale(2, RoundingMode.HALF_UP);
    }

    /** Một kỳ đã lưu. */
    public record Ky(long id, int soThuTu, String loai, LocalDate hanTra, BigDecimal soTien) {
    }

    @Transactional(readOnly = true)
    public List<Ky> lich(Long tenantId, Long orderId, ZoneId tz) {
        List<Ky> ra = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select id, sequence_no, installment_type, due_at, amount_due from payment_installments
                         where tenant_id = :t and order_id = :o order by sequence_no""")
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList()) {
            Object[] x = (Object[]) row;
            ra.add(new Ky(((Number) x[0]).longValue(), ((Number) x[1]).intValue(), (String) x[2],
                    ngay(x[3], tz), new BigDecimal(x[4].toString())));
        }
        return ra;
    }

    /**
     * Lịch kỳ góp kèm tình trạng: tiền đã thu thuần trả dần từ kỳ 1.
     *
     * @param daThu tiền đã thu thuần của đơn (phiếu đã xác nhận trừ hoàn)
     */
    public static List<HopDongViews.KyTraGop> tinhTrang(List<Ky> lich, BigDecimal daThu, LocalDate homNay) {
        List<HopDongViews.KyTraGop> ra = new ArrayList<>(lich.size());
        BigDecimal con = daThu == null ? BigDecimal.ZERO : daThu.max(BigDecimal.ZERO);
        for (Ky k : lich) {
            BigDecimal tra = con.min(k.soTien()).max(BigDecimal.ZERO);
            con = con.subtract(tra);
            String trangThai;
            if (tra.compareTo(k.soTien()) >= 0) trangThai = "da-tra";
            else if (k.hanTra().isBefore(homNay)) trangThai = "qua-han";
            else if (k.hanTra().isEqual(homNay)) trangThai = "den-han";
            else trangThai = tra.signum() > 0 ? "mot-phan" : "chua-den-han";
            ra.add(new HopDongViews.KyTraGop(String.valueOf(k.id()), k.soThuTu(), k.loai(), k.hanTra().toString(),
                    vnd(k.soTien()), vnd(tra), trangThai));
        }
        return ra;
    }

    /**
     * Thay toàn bộ lịch kỳ góp của đơn. Rỗng = bỏ lịch. Kiểm: mỗi kỳ có hạn và số tiền dương, hạn tăng dần,
     * tổng = tổng hợp đồng. Kỳ đầu (khi có nhiều kỳ) là {@code deposit}, kỳ cuối {@code final}.
     */
    @Transactional
    public void ghiLich(Long tenantId, Long orderId, List<KyMoi> ky, BigDecimal tongHopDong, ZoneId tz) {
        em.createNativeQuery("delete from payment_installments where tenant_id = :t and order_id = :o")
                .setParameter("t", tenantId).setParameter("o", orderId).executeUpdate();
        if (ky == null || ky.isEmpty()) return;
        for (int i = 0; i < ky.size(); i++) {
            KyMoi k = ky.get(i);
            String loai = ky.size() == 1 ? "final" : i == 0 ? "deposit" : i == ky.size() - 1 ? "final" : "installment";
            em.createNativeQuery("""
                            insert into payment_installments (tenant_id, order_id, sequence_no, installment_type,
                                                              due_at, amount_due, notes)
                            values (:t, :o, :n, :loai, :han, :tien, :ghiChu)""")
                    .setParameter("t", tenantId).setParameter("o", orderId).setParameter("n", i + 1)
                    .setParameter("loai", loai)
                    .setParameter("han", k.hanTra().atStartOfDay(tz).toOffsetDateTime())
                    .setParameter("tien", k.soTien()).setParameter("ghiChu", k.ghiChu())
                    .executeUpdate();
        }
    }

    /** Một kỳ gửi lên (đã kiểm). */
    public record KyMoi(LocalDate hanTra, BigDecimal soTien, String ghiChu) {
    }

    private static LocalDate ngay(Object o, ZoneId tz) {
        if (o instanceof java.time.OffsetDateTime odt) return odt.atZoneSameInstant(tz).toLocalDate();
        if (o instanceof java.time.Instant ins) return ins.atZone(tz).toLocalDate();
        if (o instanceof java.sql.Timestamp ts) return ts.toInstant().atZone(tz).toLocalDate();
        if (o instanceof java.time.ZonedDateTime z) return z.withZoneSameInstant(tz).toLocalDate();
        return java.time.OffsetDateTime.parse(o.toString()).atZoneSameInstant(tz).toLocalDate();
    }

    static long vnd(BigDecimal v) {
        return v == null ? 0L : v.setScale(0, RoundingMode.HALF_UP).longValue();
    }
}
