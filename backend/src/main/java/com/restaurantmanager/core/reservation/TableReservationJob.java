package com.restaurantmanager.core.reservation;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Every minute, holds tables for upcoming reservations and hands back tables held by cancelled or no-show
 * reservations. The rules live in {@link ReservationTableHolds}.
 */
@Component
public class TableReservationJob {

    private final ReservationTableHolds tableHolds;
    private final ReservationService reservationService;

    public TableReservationJob(ReservationTableHolds tableHolds, ReservationService reservationService) {
        this.tableHolds = tableHolds;
        this.reservationService = reservationService;
    }

    @Scheduled(fixedDelay = 60_000)
    public void syncReservedTables() {
        tableHolds.sync(Instant.now());
    }

    /** Releases bookings whose required deposit was not paid in time. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void releaseUnpaidBookings() {
        reservationService.releaseUnpaid(Instant.now());
    }
}
