package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.ServiceType;

public interface ServiceTypeRepository extends JpaRepository<ServiceType, Long> {
}
