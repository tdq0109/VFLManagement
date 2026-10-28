package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.booking.TrialOutcome;

public interface TrialOutcomeRepository extends JpaRepository<TrialOutcome, Long> {
}
