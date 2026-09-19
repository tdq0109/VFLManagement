package vn.vfl.crm.entity.tenant;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "tenants")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Tenant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 50)
    private String code;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    // varchar(3), NOT char(3), even though CRM_Phase_1_v2.dbml declares char(3).
    //
    // The running database stores this as varchar. Mapping it to CHAR makes Hibernate's
    // ddl-auto=validate reject the real schema at startup, which is how BE-13 broke the
    // application: it matched the entity to the generated test schema instead of to the
    // database the application actually connects to. Changing the column type is a migration
    // on live data and a decision for the schema owner, not a side effect of a test fix.
    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings", nullable = false, columnDefinition = "jsonb")
    private String settings;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (status == null) status = "active";
        if (timezone == null) timezone = "Asia/Ho_Chi_Minh";
        if (currency == null) currency = "VND";
        if (settings == null) settings = "{}";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
