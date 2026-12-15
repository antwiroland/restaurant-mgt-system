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

    java.util.List<ReservationEntity> findByStatusAndPaymentDueByBefore(ReservationStatus status, Instant cutoff);

    java.util.Optional<ReservationEntity> findByReference(String reference);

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
              and r.status in ('PENDING_PAYMENT', 'PENDING', 'CONFIRMED', 'SEATED')
              and (:excludeId is null or r.id <> :excludeId)
              and r.reservedAt < :end
              and FUNCTION('TIMESTAMPADD', MINUTE, r.durationMins, r.reservedAt) > :start
            """)
    boolean existsClash(@Param("tableId") UUID tableId, @Param("start") Instant start, @Param("end") Instant end,
                        @Param("excludeId") UUID excludeId);

    /**
     * Active, not yet seated reservations that should be holding their table now: the booked time is at or before
     * {@code holdFrom} (now + lead time) and the party is not yet a no-show (booked time at or after {@code noShowCutoff}).
     */
    @Query("""
            SELECT r FROM ReservationEntity r
            JOIN FETCH r.table
            WHERE r.status IN ('PENDING', 'CONFIRMED')
              AND r.seatedAt IS NULL
              AND r.reservedAt <= :holdFrom
              AND r.reservedAt >= :noShowCutoff
            """)
    List<ReservationEntity> findDueToHold(@Param("holdFrom") Instant holdFrom,
                                          @Param("noShowCutoff") Instant noShowCutoff);

    /** Reservations still holding a table although they were cancelled or the party did not turn up in time. */
    @Query("""
            SELECT r FROM ReservationEntity r
            JOIN FETCH r.table
            WHERE r.tableHeldAt IS NOT NULL
              AND r.seatedAt IS NULL
              AND (r.status = 'CANCELLED' OR r.reservedAt < :noShowCutoff)
            """)
    List<ReservationEntity> findHoldsToRelease(@Param("noShowCutoff") Instant noShowCutoff);

    /** Whether another active reservation is due to hold this table now (so releasing it would be wrong). */
    @Query("""
            SELECT COUNT(r) > 0 FROM ReservationEntity r
            WHERE r.table.id = :tableId
              AND r.id <> :excludeId
              AND r.status IN ('PENDING', 'CONFIRMED')
              AND r.seatedAt IS NULL
              AND r.reservedAt <= :holdFrom
              AND r.reservedAt >= :noShowCutoff
            """)
    boolean existsOtherDueToHold(@Param("tableId") UUID tableId,
                                 @Param("excludeId") UUID excludeId,
                                 @Param("holdFrom") Instant holdFrom,
                                 @Param("noShowCutoff") Instant noShowCutoff);

    /** Active reservations currently holding this table: the ones a party seated at it belongs to. */
    @Query("""
            SELECT r FROM ReservationEntity r
            WHERE r.table.id = :tableId
              AND r.tableHeldAt IS NOT NULL
              AND r.seatedAt IS NULL
              AND r.status IN ('PENDING', 'CONFIRMED')
            """)
    List<ReservationEntity> findActiveHoldsForTable(@Param("tableId") UUID tableId);

    /** Puts a free table on RESERVED. Never touches a table that is OCCUPIED (a guest is still using it) or CLOSED. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update RestaurantTableEntity t
               set t.status = com.restaurantmanager.core.table.TableStatus.RESERVED
             where t.id = :tableId
               and t.status = com.restaurantmanager.core.table.TableStatus.AVAILABLE
            """)
    int holdTableIfAvailable(@Param("tableId") UUID tableId);

    /** Hands a RESERVED table back. A table staff have since seated someone at (OCCUPIED) is left alone. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update RestaurantTableEntity t
               set t.status = com.restaurantmanager.core.table.TableStatus.AVAILABLE
             where t.id = :tableId
               and t.status = com.restaurantmanager.core.table.TableStatus.RESERVED
            """)
    int releaseTableIfReserved(@Param("tableId") UUID tableId);
}
