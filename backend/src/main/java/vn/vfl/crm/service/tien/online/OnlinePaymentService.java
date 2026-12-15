package vn.vfl.crm.service.tien.online;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.sales.HopDongViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.sales.contract.HopDongCommandService;
import vn.vfl.crm.service.sales.contract.HopDongCommandService.OnlineCollection;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Staff side of online payment: create a VNPAY / MoMo payment for a contract, read its status, and record
 * the receipt once the gateway has reported the money (see {@link OnlinePaymentIpnService}).
 *
 * <p>The receipt goes through {@code HopDongCommandService.thuTien}, so every existing rule (outstanding
 * amount, receipt number BN-, confirmation, activation) applies unchanged. Refunds stay manual (PAY-09).
 */
@Service
public class OnlinePaymentService {

    static final int EXPIRY_MINUTES = 15;
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    @PersistenceContext
    private EntityManager em;

    private final HopDongCommandService contracts;
    private final VnpayClient vnpay;
    private final MomoClient momo;
    private final String publicBaseUrl;

    public OnlinePaymentService(HopDongCommandService contracts, VnpayClient vnpay, MomoClient momo,
                                @Value("${app.online-payment.public-base-url:}") String publicBaseUrl) {
        this.contracts = contracts;
        this.vnpay = vnpay;
        this.momo = momo;
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim().replaceAll("/+$", "");
    }

    /** Link and QR content to show the customer. */
    public record Created(String txnRef, String provider, long amount, String payUrl, String qrContent,
                          OffsetDateTime expiresAt) {}

    /** Current state: pending | paid | failed | expired. */
    public record Status(String txnRef, String provider, long amount, String status, String gatewayTxnNo,
                         OffsetDateTime expiresAt, boolean recorded) {}

    @Transactional
    public Created create(Long contractId, long amount, String provider, String clientIp) {
        if (!"vnpay".equals(provider) && !"momo".equals(provider)) {
            throw ProblemException.field(400, "Chọn VNPAY hoặc MoMo.", "provider", "Chọn VNPAY hoặc MoMo.");
        }
        if ("vnpay".equals(provider) ? !vnpay.isConfigured() : !momo.isConfigured()) {
            throw new ProblemException(409, "Chưa cấu hình cổng " + ("vnpay".equals(provider) ? "VNPAY" : "MoMo")
                    + ". Liên hệ quản trị hệ thống.", null, "ONLINE_PAYMENT_NOT_CONFIGURED");
        }
        if (publicBaseUrl.isEmpty()) {
            throw new ProblemException(409, "Chưa cấu hình địa chỉ công khai để cổng báo kết quả về.", null,
                    "ONLINE_PAYMENT_NOT_CONFIGURED");
        }
        OnlineCollection c = contracts.prepareOnlineCollection(contractId, amount);
        String ref = newRef(c.tenantId());
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime expires = now.plusMinutes(EXPIRY_MINUTES);
        String info = "Thanh toan hop dong " + c.contractNo().replaceAll("[^A-Za-z0-9-]", "");
        String payUrl;
        String qr = null;
        if ("vnpay".equals(provider)) {
            payUrl = vnpay.createUrl(ref, amount, info, clientIp, publicBaseUrl + "/api/v1/integrations/vnpay/return",
                    now, expires);
            qr = payUrl;
        } else {
            var m = momo.create(ref, amount, info, publicBaseUrl + "/api/v1/integrations/momo/return",
                    publicBaseUrl + "/api/v1/integrations/momo/ipn");
            payUrl = m.payUrl();
            qr = m.qrContent() != null ? m.qrContent() : m.payUrl();
        }
        em.createNativeQuery("""
                        insert into online_payment_intents (tenant_id, branch_id, contract_id, provider, txn_ref, amount,
                                                            pay_url, qr_content, created_by, expires_at)
                        values (:t, :b, :c, :p, :r, :a, :u, :q, :by, :e)""")
                .setParameter("t", c.tenantId()).setParameter("b", c.branchId()).setParameter("c", contractId)
                .setParameter("p", provider).setParameter("r", ref).setParameter("a", BigDecimal.valueOf(amount))
                .setParameter("u", payUrl).setParameter("q", qr).setParameter("by", c.userId())
                .setParameter("e", expires).executeUpdate();
        return new Created(ref, provider, amount, payUrl, qr, expires);
    }

    @Transactional(readOnly = true)
    public Status status(Long contractId, String txnRef) {
        contracts.prepareOnlineCollection(contractId, null);
        Object[] r = row(contractId, txnRef, false);
        return toStatus(r);
    }

    /** Record the receipt for a paid intent. Safe to call twice: the receipt key is the transaction reference. */
    @Transactional
    public HopDongViews.HopDong recordReceipt(Long contractId, String txnRef) {
        contracts.prepareOnlineCollection(contractId, null);
        Object[] r = row(contractId, txnRef, true);
        if (!"paid".equals(String.valueOf(r[4]))) {
            throw new ProblemException(409, "Cổng thanh toán chưa báo tiền về. Chờ khách thanh toán xong.", null,
                    "ONLINE_PAYMENT_NOT_PAID");
        }
        long amount = ((BigDecimal) r[3]).longValue();
        String provider = String.valueOf(r[2]);
        String note = ("vnpay".equals(provider) ? "VNPAY" : "MoMo") + " mã GD " + (r[5] == null ? txnRef : r[5]);
        HopDongViews.HopDong view = contracts.thuTien(contractId,
                new HopDongCommandService.ThuTien(amount, "chuyen-khoan", note), "online:" + txnRef);
        em.createNativeQuery("update online_payment_intents set recorded_at = coalesce(recorded_at, now()) "
                        + "where id = :i")
                .setParameter("i", ((Number) r[0]).longValue()).executeUpdate();
        return view;
    }

    /** id, ref, provider, amount, status, gateway_txn_no, expires_at, recorded_at, expired(boolean). */
    private Object[] row(Long contractId, String txnRef, boolean lock) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select id, txn_ref, provider, amount, status, gateway_txn_no, expires_at, recorded_at,
                               (status = 'pending' and expires_at < now())
                          from online_payment_intents where contract_id = :c and txn_ref = :r"""
                        + (lock ? " for update" : ""))
                .setParameter("c", contractId).setParameter("r", txnRef).getResultList();
        if (rows.isEmpty()) throw ProblemException.notFound("Không tìm thấy giao dịch thanh toán online.");
        return rows.getFirst();
    }

    private static Status toStatus(Object[] r) {
        String st = String.valueOf(r[4]);
        if (Boolean.TRUE.equals(r[8])) st = "expired";
        OffsetDateTime exp = r[6] instanceof OffsetDateTime o ? o
                : r[6] instanceof java.time.Instant i ? i.atOffset(java.time.ZoneOffset.UTC)
                : r[6] instanceof java.sql.Timestamp t ? t.toInstant().atOffset(java.time.ZoneOffset.UTC) : null;
        return new Status(String.valueOf(r[1]), String.valueOf(r[2]), ((BigDecimal) r[3]).longValue(), st,
                r[5] == null ? null : String.valueOf(r[5]), exp, r[7] != null);
    }

    static String newRef(long tenantId) {
        StringBuilder sb = new StringBuilder("VFL").append(tenantId).append('-');
        for (int i = 0; i < 14; i++) sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return sb.toString();
    }
}
