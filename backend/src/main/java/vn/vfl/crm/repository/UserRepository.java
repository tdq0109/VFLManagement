package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.platform.User;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * Danh sách tài khoản của một tenant cho màn Tài khoản.
     *
     * <p>{@code LEFT JOIN} chứ không {@code JOIN}: tài khoản kỹ thuật không gắn nhân viên nào,
     * và một {@code JOIN} thường sẽ lặng lẽ giấu đúng những tài khoản cần được nhìn nhất.
     *
     * <p>Lọc tenant nằm trong câu truy vấn vì {@code users} KHÔNG bật RLS — không có lưới đỡ ở
     * tầng dưới nếu quên điều kiện này.
     *
     * <h2>Vì sao nhận sẵn {@code pattern} thay vì tự dựng bằng {@code concat}</h2>
     *
     * Bản đầu viết {@code lower(u.login) LIKE lower(concat('%', :search, '%'))}. Khi
     * {@code :search} là {@code null}, PostgreSQL không suy được kiểu của tham số bên trong
     * {@code concat} — nó ra {@code unknown}, rồi {@code lower(unknown)} được phân giải thành
     * {@code lower(bytea)}, một hàm không tồn tại:
     *
     * <pre>ERROR: function lower(bytea) does not exist</pre>
     *
     * Nghĩa là mở màn Tài khoản mà KHÔNG gõ gì vào ô tìm kiếm thì nhận 500. Test tích hợp
     * không bắt được vì mọi ca có quyền đều truyền chuỗi tìm kiếm khác null.
     *
     * <p>So sánh {@code LIKE :pattern} thì kiểu suy ra từ vế trái ({@code text}), nên tham số
     * {@code null} không còn mơ hồ. Bên gọi dựng sẵn mẫu, kể cả phần {@code lower}.
     */
    @Query(value = """
        SELECT u FROM User u
        LEFT JOIN u.employee e
        WHERE u.tenant.id = :tenantId
          AND (:pattern IS NULL
               OR lower(u.login) LIKE :pattern
               OR vfl_fold(e.fullName) LIKE :pattern
               OR lower(e.employeeCode) LIKE :pattern)
          AND (:dangHoatDong IS NULL OR u.isActive = :dangHoatDong)
    """,
            countQuery = """
        SELECT count(u) FROM User u
        LEFT JOIN u.employee e
        WHERE u.tenant.id = :tenantId
          AND (:pattern IS NULL
               OR lower(u.login) LIKE :pattern
               OR vfl_fold(e.fullName) LIKE :pattern
               OR lower(e.employeeCode) LIKE :pattern)
          AND (:dangHoatDong IS NULL OR u.isActive = :dangHoatDong)
    """)
    Page<User> timTaiKhoan(@Param("tenantId") Long tenantId,
                           @Param("pattern") String pattern,
                           @Param("dangHoatDong") Boolean dangHoatDong,
                           Pageable pageable);

    /** Nhân viên này đã có tài khoản chưa — `ux` (tenant_id, employee_id) chỉ cho phép một. */
    boolean existsByTenantIdAndEmployeeId(Long tenantId, Long employeeId);

    /**
     * Find all users with a given login across all tenants.
     * Used during login (user logs in with login+password, may belong to multiple tenants).
     */
    @Query("SELECT u FROM User u JOIN FETCH u.tenant WHERE u.login = :login")
    List<User> findAllByLoginWithTenant(@Param("login") String login);

    /**
     * Find all users whose linked employee has this email (case-insensitive).
     * Frontend vfl-web logs in with the employee email.
     */
    @Query("SELECT u FROM User u JOIN FETCH u.tenant JOIN u.employee e WHERE lower(e.email) = lower(:email)")
    List<User> findAllByEmployeeEmailWithTenant(@Param("email") String email);

    /**
     * Find user by tenant and login.
     */
    Optional<User> findByTenantIdAndLogin(Long tenantId, String login);

    /**
     * Find user by tenant and id.
     */
    Optional<User> findByTenantIdAndId(Long tenantId, Long id);

    /**
     * The employee behind a login, or empty when the account is not tied to one.
     *
     * <p>Assignments are held by employees, not by users, so an assigned-only permission needs
     * this hop. An account with no employee reaches no assigned customer at all — which is the
     * safe direction.
     */
    @Query("SELECT u.employee.id FROM User u WHERE u.id = :userId AND u.employee IS NOT NULL")
    Optional<Long> findEmployeeIdByUserId(@Param("userId") Long userId);
}
