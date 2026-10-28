package vn.vfl.crm.service.tien;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

/**
 * Ghi phiếu thu (PAY-22, SRS v2.2 — mẫu Biên nhận "GD-" CLB đang dùng).
 *
 * <p>Không có {@code @Transactional}: chạy trong giao dịch của lệnh thu tiền gọi nó (thu tiền hợp đồng,
 * thu tiền ở màn Lead, lập phiếu nhiều hợp đồng). Phiếu là phần ĐẦU; các khoản thu {@code payments} bên
 * dưới (một khoản / hợp đồng) giữ nguyên mọi luật cũ: phân bổ dòng đơn, công nợ, ca thu ngân, kích hoạt.
 *
 * <p>Số phiếu: {@code GD-<mã CLB>-<6 chữ số theo CLB>} — bộ đếm {@code phieu_thu_counters} tăng trong
 * cùng giao dịch, nên phiếu lùi (rollback) thì số cũng lùi, không có lỗ hổng số.
 */
@Component
public class PhieuThuGhi {

    /** Mẫu số phiếu: GD-&lt;mã CLB&gt;-&lt;6 chữ số&gt;. */
    public static final String MAU_SO_PHIEU = "GD-%s-%06d";

    /** Ô "loại thanh toán" trên mẫu biên nhận. */
    public static final String DAT_COC = "dat_coc";
    public static final String THANH_TOAN_DU = "thanh_toan_du";
    public static final String PHAN_THIEU = "thanh_toan_phan_thieu";

    @PersistenceContext
    private EntityManager em;

    /** Đầu phiếu cần ghi. {@code payerName} bắt buộc (tên trên biên nhận). */
    public record DauPhieu(long tenantId, long branchId, Long payerCustomerId, String payerName, String payerPhone,
                           String method, String maGiaoDich, BigDecimal tongTien, String loaiThanhToan,
                           String ghiChu, long collectedBy, String idempotencyKey) {}

    /** Phiếu đã có với khoá chống lặp này (gửi lại sau lỗi mạng) — id hoặc null. */
    public Long theoKhoa(long tenantId, String idempotencyKey) {
        List<?> r = em.createNativeQuery("select id from phieu_thu where tenant_id = :t and idempotency_key = :k")
                .setParameter("t", tenantId).setParameter("k", idempotencyKey).getResultList();
        return r.isEmpty() ? null : ((Number) r.getFirst()).longValue();
    }

    /** Ghi đầu phiếu, cấp số GD-. Trả id phiếu. */
    public long tao(DauPhieu d) {
        Object ma = em.createNativeQuery("select code from branches where tenant_id = :t and id = :b")
                .setParameter("t", d.tenantId()).setParameter("b", d.branchId()).getSingleResult();
        Number seq = (Number) em.createNativeQuery("""
                        insert into phieu_thu_counters (tenant_id, branch_id, last_seq)
                        values (:t, :b, 1)
                        on conflict (tenant_id, branch_id)
                        do update set last_seq = phieu_thu_counters.last_seq + 1, updated_at = now()
                        returning last_seq
                        """)
                .setParameter("t", d.tenantId()).setParameter("b", d.branchId()).getSingleResult();
        String so = String.format(MAU_SO_PHIEU, ma, seq.longValue());
        Number id = (Number) em.createNativeQuery("""
                        insert into phieu_thu (tenant_id, branch_id, so_phieu, seq_no, payer_customer_id, payer_name,
                                               payer_phone, method, ma_giao_dich, tong_tien, loai_thanh_toan, ghi_chu,
                                               collected_by, collected_at, idempotency_key)
                        values (:t, :b, :so, :seq, cast(nullif(:kh, 0) as bigint), :ten, nullif(:sdt, ''), :pt,
                                nullif(:gd, ''), :tong, :loai, nullif(:gc, ''), :u, now(), :k)
                        returning id
                        """)
                .setParameter("t", d.tenantId()).setParameter("b", d.branchId()).setParameter("so", so)
                .setParameter("seq", seq.longValue())
                .setParameter("kh", d.payerCustomerId() == null ? 0L : d.payerCustomerId())
                .setParameter("ten", catNgan(d.payerName(), 200))
                .setParameter("sdt", d.payerPhone() == null ? "" : catNgan(d.payerPhone(), 30))
                .setParameter("pt", d.method())
                .setParameter("gd", d.maGiaoDich() == null ? "" : catNgan(d.maGiaoDich(), 150))
                .setParameter("tong", d.tongTien())
                .setParameter("loai", d.loaiThanhToan())
                .setParameter("gc", d.ghiChu() == null ? "" : d.ghiChu())
                .setParameter("u", d.collectedBy())
                .setParameter("k", catNgan(d.idempotencyKey(), 150))
                .getSingleResult();
        return id.longValue();
    }

    /** Gắn các khoản thu vào phiếu. */
    public void gan(long tenantId, long phieuId, Collection<Long> paymentIds) {
        if (paymentIds.isEmpty()) return;
        em.createNativeQuery("""
                        update payments set phieu_thu_id = :ph, updated_at = now()
                         where tenant_id = :t and id = any(cast(:ids as bigint[])) and phieu_thu_id is null
                        """)
                .setParameter("ph", phieuId).setParameter("t", tenantId)
                .setParameter("ids", paymentIds.toArray(new Long[0]))
                .executeUpdate();
    }

    /**
     * Loại thanh toán của MỘT dòng (một đơn) theo mẫu: đơn đã có khoản thu trước đó → "TT phần thiếu";
     * chưa có và lần này trả hết → "Thanh toán đủ"; chưa có và trả một phần → "Đặt cọc".
     *
     * @param daThuTruoc tổng đã thu (đã xác nhận + đang chờ) của đơn TRƯỚC khoản này
     * @param conPhaiThu còn phải thu của đơn TRƯỚC khoản này
     * @param lanNay     số ghi nhận lần này
     */
    public static String loaiDong(BigDecimal daThuTruoc, BigDecimal conPhaiThu, BigDecimal lanNay) {
        if (daThuTruoc != null && daThuTruoc.signum() > 0) return PHAN_THIEU;
        return lanNay.compareTo(conPhaiThu) >= 0 ? THANH_TOAN_DU : DAT_COC;
    }

    /** Loại của cả phiếu nhiều dòng: có dòng trả phần thiếu → phần thiếu; mọi dòng trả đủ → đủ; còn lại → đặt cọc. */
    public static String loaiPhieu(Collection<String> cacDong) {
        if (cacDong.contains(PHAN_THIEU)) return PHAN_THIEU;
        if (!cacDong.isEmpty() && cacDong.stream().allMatch(THANH_TOAN_DU::equals)) return THANH_TOAN_DU;
        return DAT_COC;
    }

    /** Tổng đã thu (đã xác nhận + đang chờ, chưa huỷ) của một đơn, trừ khoản {@code truKhoan}. */
    public BigDecimal daThuCuaDon(long tenantId, long orderId, Long truKhoan) {
        Object v = em.createNativeQuery("""
                        select coalesce(sum(amount), 0) from payments
                         where tenant_id = :t and order_id = :o and direction = 'receipt'
                           and status in ('pending', 'confirmed') and id <> :tru
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId)
                .setParameter("tru", truKhoan == null ? -1L : truKhoan).getSingleResult();
        return (BigDecimal) v;
    }

    private static String catNgan(String s, int max) {
        if (s == null) return null;
        String x = s.trim();
        return x.length() > max ? x.substring(0, max) : x;
    }
}
