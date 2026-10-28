package vn.vfl.crm.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.service.membership.MembershipScheduleJob;
import vn.vfl.crm.support.RequiresTestDatabase;

import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Job kích hoạt gói đã hẹn chạy trên luồng scheduler — KHÔNG có người đăng nhập.
 *
 * <p>Trước khi loại nó khỏi TenantContextAspect, mọi lượt đều ném "Tenant context required for
 * @Transactional method: MembershipScheduleJob.chay()" (5 phút một lần trong log), nên gói hẹn
 * ngày không bao giờ tự sống. Unit test không thấy lỗi này vì chúng không đi qua aspect.
 */
@RequiresTestDatabase
@DisplayName("Job kích hoạt gói đã hẹn chạy được khi không có phiên đăng nhập")
class MembershipScheduleJobIT {

    @Autowired private MembershipScheduleJob job;
    @Autowired private vn.vfl.crm.service.membership.transfer.NguoiNhanChuyenNhuong nguoiNhan;
    @Autowired private org.springframework.transaction.PlatformTransactionManager txManager;

    @Test
    void chayKhongCanPhienDangNhap() {
        SecurityContextHolder.clearContext();
        assertThatCode(job::chay).doesNotThrowAnyException();
    }

    /** Truy vấn điều kiện người nhận chuyển nhượng chạy được trên schema thật (unit test mock nó). */
    @Test
    void truyVanNguoiNhanChayTrenSchemaThat() {
        assertThatCode(() -> new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(st -> nguoiNhan.kiemDuDieuKien(1L, -1L, java.time.OffsetDateTime.now())))
                .doesNotThrowAnyException();
    }
}
