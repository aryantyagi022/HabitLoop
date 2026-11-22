package com.habitloop.activity.domain;

/** Ordered by "goodness" so a partner event can upgrade but never downgrade a day. */
public enum LogStatus {
    MISSED, PARTIAL, DONE;

    public LogStatus best(LogStatus other) {
        return other != null && other.ordinal() > ordinal() ? other : this;
    }
}
