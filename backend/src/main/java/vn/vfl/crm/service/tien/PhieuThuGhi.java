package vn.vfl.crm.service.tien;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

/**
 * Ghi phiếu thu (PAY-22, SRS v2.2 — mẫu Biên nhận CLB đang dùng).
 *
 * <p>Không có {@code @Transactional}: chạy trong giao dịch của lệnh thu tiền gọi nó (thu tiền hợp đồng,
 * thu tiền ở màn Lead, lập phiếu nhiều hợp đồng). Phiếu là phần ĐẦU; các khoản thu {@code payments} bên
 * dưới (một khoản / hợp đồng) giữ nguyên mọi luật cũ: phân bổ dòng đơn, công nợ, ca thu ngân, kích hoạt.
 *
 * <h2>Số biên nhận</h2>
 * {@code BN-<mã CLB>-<4 chữ số theo CLB>}, ví dụ {@code BN-WESTBAY-0001} (phản hồi 29/10: thay mẫu
 * {@code GD-<CLB>-000001}; phiếu đã lập giữ số cũ). Đếm riêng từng CLB trong {@code phieu_thu_counters}.
 * <ul>
 *   <li>Không gửi số → cấp số kế tiếp.</li>
 *   <li>Gửi số (người thu ghi theo cuống biên nhận giấy) → chỉ nhận đúng mẫu, mang đúng mã CLB, chưa
 *       dùng. Trùng → 409 lỗi ô {@code soBienNhan}, cả lệnh thu lùi.</li>
 *   <li>Bộ đếm luôn ≥ số lớn nhất đã dùng ({@code greatest}), nên số tự cấp không bao giờ đụng số gõ tay.
 *       Câu {@code INSERT … ON CONFLICT DO UPDATE} khoá dòng đếm của CLB tới hết giao dịch → hai người lập
 *       phiếu cùng lúc ở một CLB đi lần lượt, phép kiểm trùng không bị lọt.</li>
 * </ul>
 * Phiếu lùi (rollback) thì bộ đếm cũng lùi.
 */
@Component
public class PhieuThuGhi {

    /** Mẫu số biên nhận: BN-&lt;mã CLB&gt;-&lt;ít nhất 4 chữ số&gt;. */
    public static final String MAU_SO_PHIEU = "BN-%s-%04d";

    /** Số lớn nhất nhận khi gõ tay (6 chữ số). */
    static final long SO_LON_NHAT = 999_999L;

    /** Ô "loại thanh toán" trên mẫu biên nhận. */
    public static final String DAT_COC = "dat_coc";
    public static final String THANH_TOAN_DU = "thanh_toan_du";
    public static final String PHAN_THIEU = "thanh_toan_phan_thieu";

    @PersistenceContext
    private EntityManager em;

    /** Đầu phiếu cần ghi. {@code payerName} bắt buộc (tên trên biên nhận). */
    public record DauPhieu(long tenantId, long branchId, Long payerCustomerId, String payerName, String payerPhone,
                           String method, String maGiaoDich, BigDecimal tongTien, String loaiThanhToan,
                           String ghiChu, long collectedBy, String idempotencyKey, String soBienNhan) {

        /** Như cũ, hệ thống tự cấp số biên nhận. */
        public DauPhieu(long tenantId, long branchId, Long payerCustomerId, String payerName, String payerPhone,
                        String method, String maGiaoDich, BigDecimal tongTien, String loaiThanhToan,
                        String ghiChu, long collectedBy, String idempotencyKey) {
            this(tenantId, branchId, payerCustomerId, payerName, payerPhone, method, maGiaoDich, tongTien,
                    loaiThanhToan, ghiChu, collectedBy, idempotencyKey, null);
        }
    }

    /**
     * Kết quả đọc một số biên nhận gõ tay.
     *
     * @param so  số chuẩn hoá ({@code BN-<CLB>-0012}) — null khi không đọc được
     * @param seq phần số — null khi không đọc được
     * @param loi câu báo lỗi mẫu — null khi đúng mẫu
     */
    public record SoDoc(String so, Long seq, String loi) {}

    /** Phiếu đã mang số đó (để báo trùng). */
    public record PhieuTrung(long id, String soPhieu, Object lucThu, String nguoiNop) {}

    /** Phiếu đã có với khoá chống lặp này (gửi lại sau lỗi mạng) — id hoặc null. */
    public Long theoKhoa(long tenantId, String idempotencyKey) {
        List<?> r = em.createNativeQuery("select id from phieu_thu where tenant_id = :t and idempotency_key = :k")
                .setParameter("t", tenantId).setParameter("k", idempotencyKey).getResultList();
        return r.isEmpty() ? null : ((Number) r.getFirst()).longValue();
    }

    /** Mã CLB ({@code branches.code}) — phần giữa của số biên nhận. */
    public String maClb(long tenantId, long branchId) {
        List<?> r = em.createNativeQuery("select code from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", branchId).getResultList();
        if (r.isEmpty()) throw ProblemException.notFound("Không tìm thấy CLB.");
        return String.valueOf(r.getFirst());
    }

    /**
     * Đọc số biên nhận người thu gõ. Nhận cả số trần ({@code 12}, {@code 0012}) lẫn số đủ
     * ({@code BN-WESTBAY-0012}, không phân biệt hoa thường); trả về dạng chuẩn {@code BN-<CLB>-0012}.
     */
    public static SoDoc docSo(String vao, String maClb) {
        String x = vao == null ? "" : vao.trim().toUpperCase(java.util.Locale.ROOT).replace(' ', '-');
        String tienTo = "BN-" + maClb.toUpperCase(java.util.Locale.ROOT) + "-";
        String mau = "Số biên nhận theo mẫu " + String.format(MAU_SO_PHIEU, maClb, 1) + " — chỉ cần gõ phần số.";
        String phanSo;
        if (x.matches("\\d+")) {
            phanSo = x;
        } else if (x.matches("BN-\\d+")) {
            phanSo = x.substring(3);
        } else if (x.startsWith(tienTo) && x.substring(tienTo.length()).matches("\\d+")) {
            phanSo = x.substring(tienTo.length());
        } else if (x.matches("BN-[A-Z0-9_]+-\\d+")) {
            return new SoDoc(null, null, "Số biên nhận phải mang mã CLB " + maClb + " (" + tienTo + "…).");
        } else {
            return new SoDoc(null, null, mau);
        }
        String gon = phanSo.replaceFirst("^0+(?=\\d)", "");
        if (gon.length() > 6) return new SoDoc(null, null, "Số biên nhận tối đa 6 chữ số.");
        long n = Long.parseLong(gon);
        if (n < 1 || n > SO_LON_NHAT) return new SoDoc(null, null, "Số biên nhận bắt đầu từ " + String.format(MAU_SO_PHIEU, maClb, 1) + ".");
        return new SoDoc(String.format(MAU_SO_PHIEU, maClb, n), n, null);
    }

    /** Số sẽ cấp cho phiếu tiếp theo của CLB (chỉ xem — không giữ chỗ). */
    public String soKeTiep(long tenantId, long branchId) {
        List<?> r = em.createNativeQuery(
                        "select last_seq from phieu_thu_counters where tenant_id = :t and branch_id = :b")
                .setParameter("t", tenantId).setParameter("b", branchId).getResultList();
        long last = r.isEmpty() ? 0L : ((Number) r.getFirst()).longValue();
        return String.format(MAU_SO_PHIEU, maClb(tenantId, branchId), last + 1);
    }

    /** Phiếu đã dùng số {@code so} (hoặc cùng phần số ở CLB đó) — null khi chưa ai dùng. */
    public PhieuTrung timTrung(long tenantId, long branchId, String so, long seq) {
        List<?> r = em.createNativeQuery("""
                        select id, so_phieu, collected_at, payer_name from phieu_thu
                         where tenant_id = :t and (so_phieu = :so or (branch_id = :b and seq_no = :seq))
                         order by (so_phieu = :so) desc, id limit 1
                        """)
                .setParameter("t", tenantId).setParameter("b", branchId).setParameter("so", so)
                .setParameter("seq", seq).getResultList();
        if (r.isEmpty()) return null;
        Object[] x = (Object[]) r.getFirst();
        return new PhieuTrung(((Number) x[0]).longValue(), (String) x[1], x[2], (String) x[3]);
    }

    /** Ghi đầu phiếu, cấp / nhận số biên nhận BN-. Trả id phiếu. */
    public long tao(DauPhieu d) {
        String ma = maClb(d.tenantId(), d.branchId());
        String soGo = d.soBienNhan() == null ? null : d.soBienNhan().trim();
        long seqValue;
        String so;
        if (soGo == null || soGo.isEmpty()) {
            Number seq = (Number) em.createNativeQuery("""
                            insert into phieu_thu_counters (tenant_id, branch_id, last_seq)
                            values (:t, :b, 1)
                            on conflict (tenant_id, branch_id)
                            do update set last_seq = phieu_thu_counters.last_seq + 1, updated_at = now()
                            returning last_seq
                            """)
                    .setParameter("t", d.tenantId()).setParameter("b", d.branchId()).getSingleResult();
            seqValue = seq.longValue();
            so = String.format(MAU_SO_PHIEU, ma, seqValue);
        } else {
            SoDoc doc = docSo(soGo, ma);
            if (doc.loi() != null) {
                throw ProblemException.field(400, "Số biên nhận không đúng mẫu.", "soBienNhan", doc.loi());
            }
            /* Khoá dòng đếm của CLB trước khi kiểm trùng (xem đầu lớp). */
            em.createNativeQuery("""
                            insert into phieu_thu_counters (tenant_id, branch_id, last_seq)
                            values (:t, :b, :n)
                            on conflict (tenant_id, branch_id)
                            do update set last_seq = greatest(phieu_thu_counters.last_seq, :n), updated_at = now()
                            """)
                    .setParameter("t", d.tenantId()).setParameter("b", d.branchId()).setParameter("n", doc.seq())
                    .executeUpdate();
            PhieuTrung trung = timTrung(d.tenantId(), d.branchId(), doc.so(), doc.seq());
            if (trung != null) {
                throw new ProblemException(409, "Số biên nhận đã dùng.", java.util.Map.of("soBienNhan",
                        List.of("Số " + doc.so() + " đã dùng cho phiếu " + trung.soPhieu() + " (người nộp "
                                + trung.nguoiNop() + "). Kiểm lại cuống biên nhận hoặc để trống cho hệ thống cấp số.")),
                        "RECEIPT_NO_DUPLICATE");
            }
            seqValue = doc.seq();
            so = doc.so();
        }
        Number id = (Number) em.createNativeQuery("""
                        insert into phieu_thu (tenant_id, branch_id, so_phieu, seq_no, payer_customer_id, payer_name,
                                               payer_phone, method, ma_giao_dich, tong_tien, loai_thanh_toan, ghi_chu,
                                               collected_by, collected_at, idempotency_key)
                        values (:t, :b, :so, :seq, cast(nullif(:kh, 0) as bigint), :ten, nullif(:sdt, ''), :pt,
                                nullif(:gd, ''), :tong, :loai, nullif(:gc, ''), :u, now(), :k)
                        returning id
                        """)
                .setParameter("t", d.tenantId()).setParameter("b", d.branchId()).setParameter("so", so)
                .setParameter("seq", seqValue)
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
