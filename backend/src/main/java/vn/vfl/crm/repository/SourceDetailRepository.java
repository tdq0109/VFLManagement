package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.customer.SourceDetail;

public interface SourceDetailRepository extends JpaRepository<SourceDetail, Long> {
}
