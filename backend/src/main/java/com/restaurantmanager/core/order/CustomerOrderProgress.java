package com.restaurantmanager.core.order;

import java.util.ArrayList;
import java.util.List;

/**
 * Customer-facing view of the existing order lifecycle. There is no second status machine: this only maps
 * {@link OrderStatus} (plus whether the order is paid) onto the steps a customer understands.
 */
public final class CustomerOrderProgress {
    private CustomerOrderProgress() {
    }

    public enum Stage {
        ORDER_CONFIRMED,
        PAYMENT_CONFIRMED,
        PREPARING,
        READY_FOR_PICKUP,
        OUT_FOR_DELIVERY,
        COMPLETED,
        CANCELLED
    }

    public enum StepState { DONE, CURRENT, UPCOMING }

    public record Step(Stage stage, String label, StepState state) {
    }

    public record Progress(Stage stage, String label, List<Step> steps) {
    }

    public static Progress of(OrderType type, OrderStatus status, boolean paid) {
        boolean delivery = type == OrderType.DELIVERY;
        Stage handover = delivery ? Stage.OUT_FOR_DELIVERY : Stage.READY_FOR_PICKUP;
        List<Stage> order = List.of(Stage.ORDER_CONFIRMED, Stage.PAYMENT_CONFIRMED, Stage.PREPARING, handover, Stage.COMPLETED);

        if (status == OrderStatus.CANCELLED) {
            return new Progress(Stage.CANCELLED, label(Stage.CANCELLED),
                    List.of(new Step(Stage.ORDER_CONFIRMED, label(Stage.ORDER_CONFIRMED), StepState.DONE),
                            new Step(Stage.CANCELLED, label(Stage.CANCELLED), StepState.CURRENT)));
        }

        int reached = switch (status) {
            case PENDING, CONFIRMED -> 0;
            case PREPARING -> 2;
            case READY -> delivery ? 2 : 3; // a delivery order that is READY is still waiting for its rider
            case OUT_FOR_DELIVERY -> 3;
            case DELIVERED, COMPLETED -> 4;
            default -> 0;
        };
        // Payment is its own step: it is done when paid, or implied once the order is finished.
        boolean paymentDone = paid || reached == 4;

        List<Step> steps = new ArrayList<>();
        Stage current = null;
        for (int i = 0; i < order.size(); i++) {
            Stage stage = order.get(i);
            boolean done = i == 0 || (i == 1 ? paymentDone : i <= reached);
            if (i == 4 && reached == 4) {
                done = true;
            }
            StepState state;
            if (done) {
                state = StepState.DONE;
            } else if (current == null && (i != 1 || reached < 2)) {
                state = StepState.CURRENT;
                current = stage;
            } else {
                state = StepState.UPCOMING;
            }
            steps.add(new Step(stage, label(stage), state));
        }
        Stage headline = reached == 4 ? Stage.COMPLETED : order.get(Math.max(reached, paymentDone ? 1 : 0));
        return new Progress(headline, label(headline), steps);
    }

    public static String label(Stage stage) {
        return switch (stage) {
            case ORDER_CONFIRMED -> "Order confirmed";
            case PAYMENT_CONFIRMED -> "Payment confirmed";
            case PREPARING -> "Preparing your order";
            case READY_FOR_PICKUP -> "Ready for pickup";
            case OUT_FOR_DELIVERY -> "Out for delivery";
            case COMPLETED -> "Completed";
            case CANCELLED -> "Cancelled";
        };
    }
}
