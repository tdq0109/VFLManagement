package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.booking.Booking;

public interface BookingRepository extends JpaRepository<Booking, Long> {
}
