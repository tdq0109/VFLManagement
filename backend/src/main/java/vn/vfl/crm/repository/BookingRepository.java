package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.booking.Booking;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    /**
     * Units currently held by open bookings on an entitlement (BE-07).
     *
     * <p>Only {@code pending}, {@code confirmed} and {@code checked_in} hold units —
     * {@code ck_bookings_3} forces {@code reserved_units = 0} in every other status, so a
     * cancelled or completed booking cannot keep a hold.
     */
    @Query("""
            SELECT COALESCE(SUM(b.reservedUnits), 0) FROM Booking b
            WHERE b.tenant.id = :tenantId
              AND b.entitlement.id = :entitlementId
              AND b.status IN ('pending', 'confirmed', 'checked_in')
            """)
    int reservedUnitsForEntitlement(@Param("tenantId") Long tenantId,
                                    @Param("entitlementId") Long entitlementId);

    /**
     * Bookings a participant still holds in the future (BE-10B).
     *
     * <p>Counted from the session's start, and limited to statuses that still occupy a slot —
     * a cancelled or completed booking is not something a transfer has to deal with.
     */
    @Query("""
            SELECT COUNT(b) FROM Booking b
              JOIN b.session s
            WHERE b.tenant.id = :tenantId
              AND b.participant.id = :participantId
              AND b.status IN ('pending', 'waitlisted', 'confirmed')
              AND s.startsAt > :at
            """)
    long countFutureForParticipant(@Param("tenantId") Long tenantId,
                                   @Param("participantId") Long participantId,
                                   @Param("at") java.time.OffsetDateTime at);
}
