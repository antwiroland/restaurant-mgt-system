package com.restaurantmanager.core.reservation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ReservationRepository extends JpaRepository<ReservationEntity, UUID> {
    List<ReservationEntity> findAllByCustomerUserIdOrderByReservedAtAsc(UUID customerUserId);
    List<ReservationEntity> findAllByCustomerPhoneOrderByReservedAtAsc(String customerPhone);

    java.util.Optional<ReservationEntity> findByManageCodeHash(String manageCodeHash);

    boolean existsByManageCodeHash(String manageCodeHash);

    boolean existsByReference(String reference);

    /** Row lock on the table: serialises bookings for one table so clash checks cannot race. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RestaurantTableEntity t where t.id = :tableId")
    java.util.Optional<com.restaurantmanager.core.table.RestaurantTableEntity> lockTable(@Param("tableId") UUID tableId);

    /** True when another reservation still holding the table overlaps [start, end). */
    @Query("""
            select count(r) > 0 from ReservationEntity r
            where r.table.id = :tableId
              and r.status in ('PENDING', 'CONFIRMED', 'SEATED')
              and (:excludeId is null or r.id <> :excludeId)
              and r.reservedAt < :end
              and FUNCTION('TIMESTAMPADD', MINUTE, r.durationMins, r.reservedAt) > :start
            """)
    boolean existsClash(@Param("tableId") UUID tableId, @Param("start") Instant start, @Param("end") Instant end,
                        @Param("excludeId") UUID excludeId);

    /**
     * Find active reservations whose window starts within the next {@code windowEnd} instant
     * and has not yet expired (reservedAt + durationMins >= now).
     */
    @Query("""
            SELECT r FROM ReservationEntity r
            JOIN FETCH r.table
            WHERE r.status IN ('PENDING', 'CONFIRMED')
              AND r.reservedAt <= :windowEnd
              AND FUNCTION('TIMESTAMPADD', MINUTE, r.durationMins, r.reservedAt) >= :now
            """)
    List<ReservationEntity> findUpcoming(@Param("now") Instant now, @Param("windowEnd") Instant windowEnd);

    @Modifying
    @Query("""
            update RestaurantTableEntity t
               set t.status = 'RESERVED'
             where t.id = :tableId
               and t.status <> 'RESERVED'
               and exists (
                   select r.id from ReservationEntity r
                    where r.id = :reservationId
                      and r.table.id = :tableId
                      and r.status in ('PENDING', 'CONFIRMED')
                      and r.reservedAt <= :windowEnd
                      and FUNCTION('TIMESTAMPADD', MINUTE, r.durationMins, r.reservedAt) >= :now
               )
            """)
    int reserveTableIfReservationStillActive(@Param("reservationId") UUID reservationId,
                                             @Param("tableId") UUID tableId,
                                             @Param("now") Instant now,
                                             @Param("windowEnd") Instant windowEnd);
}
