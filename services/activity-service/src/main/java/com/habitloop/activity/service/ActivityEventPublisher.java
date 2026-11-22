package com.habitloop.activity.service;

import com.habitloop.activity.domain.Activity;
import com.habitloop.activity.domain.ActivityLog;
import com.habitloop.common.events.EventPublisher;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the event payloads published to EventBridge. ActivityLogged carries a denormalised snapshot
 * (schedule, hour, weekday) so analytics never needs to call back into activity-service.
 */
@Component
public class ActivityEventPublisher {
    private final EventPublisher publisher;

    public ActivityEventPublisher(EventPublisher publisher) {
        this.publisher = publisher;
    }

    public void activityLogged(Activity a, ActivityLog log) {
        Map<String, Object> d = base(a);
        d.put("logId", log.getId());
        d.put("date", log.getDate().toString());
        d.put("status", log.getStatus().name());
        d.put("value", log.getValue());
        d.put("hour", log.getHourOfDay());
        d.put("weekday", log.getDate().getDayOfWeek().name());
        d.put("source", log.getSource().name());
        d.put("sourceEventId", log.getSourceEventId());
        publisher.publish("ActivityLogged", a.getTenantId(), d);
    }

    public void activityChanged(String type, Activity a) {
        publisher.publish(type, a.getTenantId(), base(a));
    }

    private static Map<String, Object> base(Activity a) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("activityId", a.getId());
        d.put("activityName", a.getName());
        d.put("userId", a.getUserId());
        d.put("tenantId", a.getTenantId());
        // Omitted (not null) when unlinked so the EventBridge rule can filter with {"exists": true}
        if (a.getChallengeId() != null) d.put("challengeId", a.getChallengeId());
        d.put("frequency", a.getFrequency().name());
        d.put("daysOfWeek", a.getDaysOfWeek());
        d.put("preferredTime", a.getPreferredTime().toString());
        d.put("timezone", a.getTimezone());
        d.put("createdDate", a.getCreatedAt().atZone(java.time.ZoneId.of(a.getTimezone())).toLocalDate().toString());
        d.put("active", a.isActive());
        return d;
    }
}
