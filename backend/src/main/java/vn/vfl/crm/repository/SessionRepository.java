package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.booking.Session;

public interface SessionRepository extends JpaRepository<Session, Long> {
}
