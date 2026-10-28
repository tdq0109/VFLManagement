package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.hr.ShiftTemplate;

public interface ShiftTemplateRepository extends JpaRepository<ShiftTemplate, Long> {
}
