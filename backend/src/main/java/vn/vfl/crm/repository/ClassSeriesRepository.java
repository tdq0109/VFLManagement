package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.booking.ClassSeries;

public interface ClassSeriesRepository extends JpaRepository<ClassSeries, Long> {
}
