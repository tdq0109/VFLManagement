package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.hr.CompensationTerm;

public interface CompensationTermRepository extends JpaRepository<CompensationTerm, Long> {
}
