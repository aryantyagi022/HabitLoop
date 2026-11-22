package com.habitloop.integration.domain;

import java.util.List;

/** Simulated partners. Each exposes a set of metrics that can be mapped to habits. */
public enum Provider {
    FITBIT_SIM("Fitbit (simulated)", List.of(Metric.STEPS, Metric.ACTIVE_MINUTES, Metric.SLEEP_HOURS)),
    GARMIN_SIM("Garmin (simulated)", List.of(Metric.STEPS, Metric.DISTANCE_KM, Metric.WORKOUT_MINUTES)),
    STRAVA_SIM("Strava (simulated)", List.of(Metric.DISTANCE_KM, Metric.WORKOUT_MINUTES));

    private final String displayName;
    private final List<Metric> metrics;

    Provider(String displayName, List<Metric> metrics) {
        this.displayName = displayName;
        this.metrics = metrics;
    }

    public String displayName() { return displayName; }
    public List<Metric> metrics() { return metrics; }
    public boolean supports(Metric m) { return metrics.contains(m); }
}
