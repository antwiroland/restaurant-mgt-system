package com.restaurantmanager.core.reservation.deposit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ReservationLedgerRepository extends JpaRepository<ReservationLedgerEntity, UUID> {
    List<ReservationLedgerEntity> findByReservationIdOrderByCreatedAtAsc(UUID reservationId);

    boolean existsByPaymentIdAndEntryType(UUID paymentId, ReservationLedgerEntity.EntryType entryType);

    /** [entryType, count, total] for entries made in [from, to). */
    @Query("""
            select l.entryType, count(l), coalesce(sum(l.amount), 0) from ReservationLedgerEntity l
            where l.createdAt >= :from and l.createdAt < :to
            group by l.entryType
            """)
    List<Object[]> totalsByType(@Param("from") Instant from, @Param("to") Instant to);
}
