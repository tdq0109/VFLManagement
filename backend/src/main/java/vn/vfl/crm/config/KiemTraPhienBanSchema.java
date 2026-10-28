package vn.vfl.crm.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Không cho backend nhận request khi database thấp hơn migration mà code cần (FAIL-05, test UI 24/10).
 *
 * <h2>Vì sao cần</h2>
 *
 * Flyway tắt theo mặc định, cố ý (xem {@code spring.flyway} trong {@code application.yml}). Hệ quả: chạy
 * code mới trên DB cũ mà không ai nhắc — app vẫn lên ({@code ddl-auto=validate} chỉ soát bảng / cột
 * entity), rồi hỏng giữa luồng nghiệp vụ: V42 / V43 / V44 chỉ đổi mặc định, dữ liệu, CHECK — những thứ
 * Hibernate không soát. Ngày 24/10 DB ở V41, code V43, lỗi chỉ lộ ra khi bấm "Quét tái tục ngay".
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Flyway bật ({@code CRM_FLYWAY_ENABLED=true}, profile test): Flyway tự đưa DB lên mới nhất —
 *       không kiểm.</li>
 *   <li>Flyway tắt và DB có {@code flyway_schema_history}: phiên bản thành công cao nhất phải ≥ migration
 *       cao nhất trong {@code classpath:db/migration}. Thấp hơn thì dừng khởi động (mặc định) với lời
 *       nhắn chỉ đúng lệnh cần chạy.</li>
 *   <li>DB không có {@code flyway_schema_history} (schema dựng tay, vd Supabase dev trước khi đưa vào
 *       Flyway): không biết phiên bản — chỉ cảnh báo.</li>
 * </ul>
 *
 * Chạy trong lúc dựng context ({@code @PostConstruct}), tức trước khi web server mở cổng.
 * {@code CRM_SCHEMA_GUARD=warn} hạ thành cảnh báo, {@code off} tắt — chỉ dùng khi biết rõ DB đã đủ
 * bằng đường khác.
 */
@Component
@Slf4j
public class KiemTraPhienBanSchema {

    private static final Pattern TEN_MIGRATION = Pattern.compile("^V(\\d+(?:[._]\\d+)*)__.*\\.sql$");

    private final DataSource dataSource;
    private final boolean flywayBat;
    private final String cheDo;

    public KiemTraPhienBanSchema(DataSource dataSource,
                                 @Value("${spring.flyway.enabled:true}") boolean flywayBat,
                                 @Value("${crm.schema.guard:${CRM_SCHEMA_GUARD:fail}}") String cheDo) {
        this.dataSource = dataSource;
        this.flywayBat = flywayBat;
        this.cheDo = cheDo == null ? "fail" : cheDo.trim().toLowerCase();
    }

    @PostConstruct
    void kiem() throws IOException {
        if (flywayBat || "off".equals(cheDo)) return;
        Optional<String> canCo = migrationCaoNhat();
        if (canCo.isEmpty()) return;

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Boolean coBang = jdbc.queryForObject(
                "select to_regclass('public.flyway_schema_history') is not null", Boolean.class);
        if (!Boolean.TRUE.equals(coBang)) {
            log.warn("DB không có flyway_schema_history — không kiểm được phiên bản schema. Code cần tới V{}.",
                    canCo.get());
            return;
        }
        List<String> daChay = jdbc.queryForList(
                "select version from flyway_schema_history where success and version is not null", String.class);
        String dangCo = daChay.stream().filter(Objects::nonNull)
                .max(Comparator.comparing(KiemTraPhienBanSchema::khoa, KiemTraPhienBanSchema::soSanh))
                .orElse("0");
        if (soSanh(khoa(dangCo), khoa(canCo.get())) >= 0) return;

        String thongDiep = "Database đang ở V" + dangCo + " nhưng code cần V" + canCo.get()
                + ". Chạy migration trước khi khởi động: cục bộ `crm\\tools\\local_db.ps1 up` hoặc đặt"
                + " CRM_FLYWAY_ENABLED=true; production dùng tools/prod_migrate.ps1."
                + " (CRM_SCHEMA_GUARD=warn để chỉ cảnh báo.)";
        if ("warn".equals(cheDo)) {
            log.error(thongDiep);
            return;
        }
        throw new IllegalStateException(thongDiep);
    }

    /** Phiên bản migration cao nhất đóng gói cùng code, vd {@code "44"}. */
    static Optional<String> migrationCaoNhat() throws IOException {
        Resource[] ds = new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*__*.sql");
        String max = null;
        for (Resource r : ds) {
            String ten = r.getFilename();
            if (ten == null) continue;
            Matcher m = TEN_MIGRATION.matcher(ten);
            if (!m.matches()) continue;
            String v = m.group(1).replace('_', '.');
            if (max == null || soSanh(khoa(v), khoa(max)) > 0) max = v;
        }
        return Optional.ofNullable(max);
    }

    /** "27.1" → [27, 1]; so theo số, không theo chữ ("9" < "41"). */
    static long[] khoa(String v) {
        String[] p = v.split("\\.");
        long[] k = new long[p.length];
        for (int i = 0; i < p.length; i++) k[i] = Long.parseLong(p[i]);
        return k;
    }

    static int soSanh(long[] a, long[] b) {
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long x = i < a.length ? a[i] : 0;
            long y = i < b.length ? b[i] : 0;
            if (x != y) return Long.compare(x, y);
        }
        return 0;
    }
}
