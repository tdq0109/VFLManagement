package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.kpi.KpiTarget;

public interface KpiTargetRepository extends JpaRepository<KpiTarget, Long> {
}
