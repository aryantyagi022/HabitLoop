package com.habitloop.activity.domain;

public enum LogStatus {
    MISSED, PARTIAL, DONE;

    public LogStatus best(LogStatus other) {
        return other != null && other.ordinal() > ordinal() ? other : this;
    }
}
