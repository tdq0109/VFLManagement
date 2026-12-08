package vn.vfl.crm.service.tien.online;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Applies a gateway callback (IPN) to {@code online_payment_intents}.
 *
 * <p>No login on this path, so the class is excluded from {@code TenantContextAspect} and sets
 * {@code crm.tenant_id} itself from the tenant prefix of the transaction reference. The caller must have
 * verified the gateway signature first; the reference only locates the row, it proves nothing.
 */
@Service
@Slf4j
public class OnlinePaymentIpnService {

    /** Reference format: {@code VFL<tenantId>-<random>}. */
    static final Pattern REF = Pattern.compile("^VFL(\\d{1,12})-[A-Z0-9]{8,24}$");

    public enum Result { OK, NOT_FOUND, WRONG_AMOUNT, ALREADY_CONFIRMED }

    @PersistenceContext
    private EntityManager em;

    /** Tenant id encoded in the reference; null when the reference is malformed. */
    static Long tenantOf(String ref) {
        if (ref == null) return null;
        Matcher m = REF.matcher(ref);
        return m.matches() ? Long.parseLong(m.group(1)) : null;
    }

    @Transactional
    public Result apply(String ref, String provider, long amountVnd, boolean success, String gatewayTxnNo,
                        String gatewayCode) {
        Long tenant = tenantOf(ref);
        if (tenant == null) return Result.NOT_FOUND;
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenant)).getSingleResult();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select id, amount, status from online_payment_intents
                         where tenant_id = :t and txn_ref = :r and provider = :p for update""")
                .setParameter("t", tenant).setParameter("r", ref).setParameter("p", provider).getResultList();
        if (rows.isEmpty()) return Result.NOT_FOUND;
        Object[] row = rows.getFirst();
        long id = ((Number) row[0]).longValue();
        if (((BigDecimal) row[1]).compareTo(BigDecimal.valueOf(amountVnd)) != 0) {
            log.warn("IPN {} {}: số tiền {} khác số đã tạo {}", provider, ref, amountVnd, row[1]);
            return Result.WRONG_AMOUNT;
        }
        String status = String.valueOf(row[2]);
        if ("paid".equals(status)) return Result.ALREADY_CONFIRMED;
        if (success) {
            em.createNativeQuery("""
                            update online_payment_intents set status = 'paid', paid_at = now(),
                                   gateway_txn_no = :n, gateway_code = :c
                             where tenant_id = :t and id = :i""")
                    .setParameter("n", cut(gatewayTxnNo, 60)).setParameter("c", cut(gatewayCode, 20))
                    .setParameter("t", tenant).setParameter("i", id).executeUpdate();
        } else if ("pending".equals(status)) {
            em.createNativeQuery("""
                            update online_payment_intents set status = 'failed', gateway_code = :c
                             where tenant_id = :t and id = :i""")
                    .setParameter("c", cut(gatewayCode, 20)).setParameter("t", tenant).setParameter("i", id)
                    .executeUpdate();
        }
        return Result.OK;
    }

    private static String cut(String s, int max) {
        return s == null ? null : s.length() > max ? s.substring(0, max) : s;
    }
}
