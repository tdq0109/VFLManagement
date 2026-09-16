package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.booking.BookingEvent;

public interface BookingEventRepository extends JpaRepository<BookingEvent, Long> {
}
