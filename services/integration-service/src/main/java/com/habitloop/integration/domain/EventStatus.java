package com.habitloop.integration.domain;

/**
 * Lifecycle of a partner event. Ordered so out-of-order SQS deliveries never move an event backwards:
 * RECEIVED -> NORMALIZED -> APPLIED, or RECEIVED/NORMALIZED -> REJECTED (terminal).
 */
public enum EventStatus {
    RECEIVED(0), NORMALIZED(1), APPLIED(2), REJECTED(2);

    private final int rank;
    EventStatus(int rank) { this.rank = rank; }

    public boolean canMoveTo(EventStatus next) {
        if (this == next) return false;
        if (this == REJECTED || this == APPLIED) return false;
        return next.rank > this.rank;
    }
}
