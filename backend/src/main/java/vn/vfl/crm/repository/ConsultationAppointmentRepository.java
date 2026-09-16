package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.booking.ConsultationAppointment;

public interface ConsultationAppointmentRepository extends JpaRepository<ConsultationAppointment, Long> {
}
