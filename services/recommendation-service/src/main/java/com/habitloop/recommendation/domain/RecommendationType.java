package com.habitloop.recommendation.domain;

public enum RecommendationType {
    /** Move the reminder to the hour the user actually completes the habit. */
    TIME_SHIFT,
    /** Drop consistently-missed weekdays, or add a day when the user is over-achieving. */
    FREQUENCY_ADJUST
}
