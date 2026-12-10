package com.restaurantmanager.core.order;

import com.restaurantmanager.core.order.CustomerOrderProgress.Stage;
import com.restaurantmanager.core.order.CustomerOrderProgress.StepState;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CustomerOrderProgressTest {

    @Test
    void newUnpaidPickupWaitsForPayment() {
        var p = CustomerOrderProgress.of(OrderType.PICKUP, OrderStatus.PENDING, false);
        assertThat(p.stage()).isEqualTo(Stage.ORDER_CONFIRMED);
        assertThat(states(p)).containsExactly(StepState.DONE, StepState.CURRENT, StepState.UPCOMING, StepState.UPCOMING, StepState.UPCOMING);
        assertThat(p.steps().get(3).stage()).isEqualTo(Stage.READY_FOR_PICKUP);
    }

    @Test
    void paidOrderBeingPrepared() {
        var p = CustomerOrderProgress.of(OrderType.PICKUP, OrderStatus.PREPARING, true);
        assertThat(p.stage()).isEqualTo(Stage.PREPARING);
        assertThat(states(p)).containsExactly(StepState.DONE, StepState.DONE, StepState.DONE, StepState.CURRENT, StepState.UPCOMING);
    }

    @Test
    void payOnCollectionOrderIsNotStuckOnPayment() {
        var p = CustomerOrderProgress.of(OrderType.PICKUP, OrderStatus.READY, false);
        assertThat(p.stage()).isEqualTo(Stage.READY_FOR_PICKUP);
        assertThat(states(p)).containsExactly(StepState.DONE, StepState.UPCOMING, StepState.DONE, StepState.DONE, StepState.CURRENT);
    }

    @Test
    void deliveryReadyIsStillWaitingForTheRider() {
        var ready = CustomerOrderProgress.of(OrderType.DELIVERY, OrderStatus.READY, true);
        assertThat(ready.stage()).isEqualTo(Stage.PREPARING);
        var out = CustomerOrderProgress.of(OrderType.DELIVERY, OrderStatus.OUT_FOR_DELIVERY, true);
        assertThat(out.stage()).isEqualTo(Stage.OUT_FOR_DELIVERY);
    }

    @Test
    void finishedOrdersAreCompleteEvenIfPaymentWasCash() {
        var p = CustomerOrderProgress.of(OrderType.DELIVERY, OrderStatus.DELIVERED, false);
        assertThat(p.stage()).isEqualTo(Stage.COMPLETED);
        assertThat(states(p)).containsOnly(StepState.DONE);
    }

    @Test
    void cancelledOrdersShowCancelled() {
        var p = CustomerOrderProgress.of(OrderType.PICKUP, OrderStatus.CANCELLED, true);
        assertThat(p.stage()).isEqualTo(Stage.CANCELLED);
        assertThat(p.steps()).extracting(CustomerOrderProgress.Step::stage).containsExactly(Stage.ORDER_CONFIRMED, Stage.CANCELLED);
    }

    private static List<StepState> states(CustomerOrderProgress.Progress p) {
        return p.steps().stream().map(CustomerOrderProgress.Step::state).toList();
    }
}
