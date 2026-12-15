package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.customer.Member;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {

    @EntityGraph(attributePaths = {"customer", "homeBranch", "tenant"})
    Page<Member> findByTenantId(Long tenantId, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "homeBranch", "tenant"})
    Optional<Member> findByTenantIdAndId(Long tenantId, Long id);

    @EntityGraph(attributePaths = {"customer", "homeBranch", "tenant"})
    Optional<Member> findByTenantIdAndCustomerId(Long tenantId, Long customerId);

    /**
     * Scope-aware search.
     *
     * <p>A member matches a branch filter through its home branch <em>or</em> through an
     * approved, non-archived {@code customer_branches} relation — the same rule
     * {@code MemberScopeResolver} applies to a single record, so a row can never appear in a
     * list the caller may not open, and the count can never reveal out-of-scope members.
     *
     * <p>{@code branchIds} null means "no branch restriction" and is only ever passed for a
     * tenant-scoped grant. An empty collection is never passed — the caller denies first.
     */
    /*
     * CAST(:search AS String) is load-bearing, not tidying.
     *
     * `:search` is null whenever the caller lists without a search term. Hibernate then sends
     * an untyped null, and PostgreSQL cannot infer the operand type of `'%' || $1 || '%'`:
     * `||` is overloaded for text, bytea and arrays, so it resolves to bytea and the whole
     * statement dies with `function lower(bytea) does not exist`. Every unfiltered list call
     * returned 500. The cast pins the parameter to text so the operator resolves.
     *
     * Bộ lọc thêm 04/11/2026 (màn Hội viên):
     *   :goi       tình trạng gói — null | dang-dung | bao-luu | cho-kich-hoat | sap-het-han | het-buoi | chua-co-goi
     *   :loaiGoi   loại sản phẩm của gói — null | membership | pt_package
     *   :bayGio / :sapHetHan   cửa sổ "sắp hết hạn" (luôn có giá trị, không gửi null)
     *   :thamGiaTu / :thamGiaDen   ngày tham gia [từ, đến) — luôn có giá trị (mốc rất xa khi không lọc),
     *              để không bao giờ gửi một tham số thời gian null không rõ kiểu xuống PostgreSQL.
     * Gói được tính qua người dùng gói (membership_participants), đúng như hàm trạng thái hội viên của DB.
     */
    String DIEU_KIEN_HOI_VIEN = """
            WHERE m.tenant.id = :tenantId
              AND (CAST(:search AS String) IS NULL
                   OR vfl_fold(c.fullName) LIKE vfl_fold(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(COALESCE(c.phone, '')) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(m.memberCode) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')))
              AND (:status IS NULL OR m.status = :status)
              AND (:branchIds IS NULL
                   OR b.id IN :branchIds
                   OR EXISTS (SELECT 1 FROM CustomerBranch cb
                              WHERE cb.tenant.id = m.tenant.id
                                AND cb.customer.id = c.id
                                AND cb.archivedAt IS NULL
                                AND cb.branch.id IN :branchIds))
              AND m.joinedAt >= :thamGiaTu AND m.joinedAt < :thamGiaDen
              AND ((CAST(:goi AS String) IS NULL AND CAST(:loaiGoi AS String) IS NULL)
                   OR (CAST(:goi AS String) = 'chua-co-goi'
                       AND NOT EXISTS (SELECT 1 FROM MembershipParticipant pa
                                         JOIN pa.membership ms JOIN ms.orderItem oi JOIN oi.productVersion pv JOIN pv.product sp
                                        WHERE pa.tenant.id = m.tenant.id AND pa.customer.id = c.id
                                          AND (CAST(:loaiGoi AS String) IS NULL OR sp.productType = CAST(:loaiGoi AS String))))
                   OR (COALESCE(CAST(:goi AS String), '') <> 'chua-co-goi'
                       AND EXISTS (SELECT 1 FROM MembershipParticipant pa
                                     JOIN pa.membership ms JOIN ms.orderItem oi JOIN oi.productVersion pv JOIN pv.product sp
                                    WHERE pa.tenant.id = m.tenant.id AND pa.customer.id = c.id
                                      AND (CAST(:loaiGoi AS String) IS NULL OR sp.productType = CAST(:loaiGoi AS String))
                                      AND (CAST(:goi AS String) IS NULL
                                           OR (CAST(:goi AS String) = 'dang-dung' AND ms.status = 'active')
                                           OR (CAST(:goi AS String) = 'bao-luu' AND ms.status = 'frozen')
                                           OR (CAST(:goi AS String) = 'cho-kich-hoat' AND ms.status IN ('pending', 'scheduled'))
                                           OR (CAST(:goi AS String) = 'het-buoi' AND ms.status = 'exhausted')
                                           OR (CAST(:goi AS String) = 'sap-het-han' AND ms.status = 'active'
                                               AND ms.validUntil >= :bayGio AND ms.validUntil < :sapHetHan)))))
            """;

    /*
     * Thứ tự mặc định (27/11/2026): hội viên còn gói còn hạn trước — ngày hết hạn xa nhất của họ gần nhất đứng
     * đầu; rồi hội viên đã hết hạn — hết hạn gần đây trước; hội viên chưa từng có gói đứng cuối; cùng mức thì
     * id giảm dần (khoá phụ để trang ổn định). "Còn hạn" = gói active / frozen có validUntil sau :bayGio, khớp
     * HoiVienBoSungQuery.
     */
    String THU_TU_HOI_VIEN = """
             ORDER BY (SELECT MAX(ms1.validUntil) FROM MembershipParticipant pa1 JOIN pa1.membership ms1
                        WHERE pa1.tenant.id = m.tenant.id AND pa1.customer.id = c.id
                          AND ms1.status IN ('active', 'frozen') AND ms1.validUntil > :bayGio) ASC NULLS LAST,
                      (SELECT MAX(ms2.validUntil) FROM MembershipParticipant pa2 JOIN pa2.membership ms2
                        WHERE pa2.tenant.id = m.tenant.id AND pa2.customer.id = c.id
                          AND ms2.status IN ('active', 'frozen', 'expired', 'exhausted')) DESC NULLS LAST,
                      m.id DESC
            """;

    @Query(value = "SELECT m FROM Member m JOIN m.customer c JOIN m.homeBranch b " + DIEU_KIEN_HOI_VIEN + THU_TU_HOI_VIEN,
            countQuery = "SELECT COUNT(m) FROM Member m JOIN m.customer c JOIN m.homeBranch b " + DIEU_KIEN_HOI_VIEN)
    @EntityGraph(attributePaths = {"customer", "homeBranch", "tenant"})
    Page<Member> search(@Param("tenantId") Long tenantId,
                        @Param("search") String search,
                        @Param("status") String status,
                        @Param("branchIds") Collection<Long> branchIds,
                        @Param("goi") String goi,
                        @Param("loaiGoi") String loaiGoi,
                        @Param("bayGio") OffsetDateTime bayGio,
                        @Param("sapHetHan") OffsetDateTime sapHetHan,
                        @Param("thamGiaTu") OffsetDateTime thamGiaTu,
                        @Param("thamGiaDen") OffsetDateTime thamGiaDen,
                        Pageable pageable);

    /** Danh sách không lọc thêm — giữ hình dạng cũ cho các chỗ gọi chỉ cần tìm + trạng thái + CLB. */
    default Page<Member> search(Long tenantId, String search, String status, Collection<Long> branchIds, Pageable pageable) {
        return search(tenantId, search, status, branchIds, null, null, MOC_DAU, MOC_DAU, MOC_DAU, MOC_CUOI, pageable);
    }

    /** Mốc thời gian "không giới hạn" cho các tham số luôn phải có giá trị. */
    OffsetDateTime MOC_DAU = OffsetDateTime.parse("1900-01-01T00:00:00+07:00");
    OffsetDateTime MOC_CUOI = OffsetDateTime.parse("9999-01-01T00:00:00+07:00");

    /**
     * Serialize member provisioning per tenant for the rest of the transaction.
     *
     * <p>Guards two races at once: two requests minting the same member code, and two
     * requests creating a member for the same customer. The unique indexes
     * {@code (tenant_id, member_code)} and {@code (tenant_id, customer_id)} remain the real
     * backstop; this lock keeps concurrent callers from hitting them in the first place.
     *
     * <p>Transaction-scoped: released on commit or rollback, so no unlock call is needed.
     */
    @Query(value = "SELECT pg_advisory_xact_lock(:namespace, CAST(:tenantId AS int))",
            nativeQuery = true)
    void lockMemberProvisioning(@Param("namespace") int namespace, @Param("tenantId") Long tenantId);

    /**
     * Highest numeric suffix currently used by {@code HV-nnnn} codes in this tenant.
     * Must be called while holding {@link #lockMemberProvisioning}.
     */
    @Query(value = """
            SELECT COALESCE(MAX(CAST(SUBSTRING(member_code FROM '[0-9]+$') AS bigint)), 0)
            FROM members
            WHERE tenant_id = :tenantId
              AND member_code ~ '^HV-[0-9]+$'
            """, nativeQuery = true)
    Long findMaxMemberCodeSuffix(@Param("tenantId") Long tenantId);

    boolean existsByTenantIdAndMemberCode(Long tenantId, String memberCode);

    /**
     * Reconciliation: rows whose stored status is outside {@code active/blocked/archived}.
     *
     * <p>Should always be empty — {@code ck_members_1} forbids anything else — but the
     * pre-BE-03 service actively tried to write {@code frozen}/{@code expired}/{@code cancelled},
     * so a database created without that constraint may hold them. BE-03 reports such rows
     * instead of rewriting them; see {@code V3__members_status_reconciliation.sql}.
     */
    @Query("SELECT m FROM Member m WHERE m.tenant.id = :tenantId "
            + "AND m.status NOT IN ('active', 'frozen', 'expired', 'blocked', 'archived')")
    List<Member> findOutOfDomainStatuses(@Param("tenantId") Long tenantId);
}
