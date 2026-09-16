package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.customer.ClubVisit;

public interface ClubVisitRepository extends JpaRepository<ClubVisit, Long> {
}
