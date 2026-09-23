package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.AppRole;

import java.util.List;

public interface AppRoleRepository extends JpaRepository<AppRole, Long> {
    Page<AppRole> findByTenantId(Long tenantId, Pageable pageable);

    List<AppRole> findByTenantIdOrderByCodeAsc(Long tenantId);

    /**
     * Vai trò thuộc tenant này trong số các id được gửi lên.
     *
     * <p>Điều kiện tenant là bắt buộc, không phải tối ưu: {@code app_roles} không bật RLS, nên
     * một {@code findAllById} trần sẽ gán được vai trò của tenant khác vào tài khoản ở đây.
     * Bên gọi so sánh kích thước kết quả với danh sách gửi lên để phát hiện id lạ.
     */
    List<AppRole> findByTenantIdAndIdIn(Long tenantId, List<Long> ids);
}
