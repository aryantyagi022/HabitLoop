package com.habitloop.activity.service;

import com.habitloop.activity.client.ChallengeClient;
import com.habitloop.activity.domain.*;
import com.habitloop.activity.repo.ActivityLogRepository;
import com.habitloop.activity.repo.ActivityRepository;
import com.habitloop.activity.web.Dtos.*;
import com.habitloop.common.error.ApiException;
import com.habitloop.common.security.AuthUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ActivityService {
    static final int MAX_BACKFILL_DAYS = 60;

    private final ActivityRepository activities;
    private final ActivityLogRepository logs;
    private final ChallengeClient challengeClient;
    private final ActivityEventPublisher events;

    public ActivityService(ActivityRepository activities, ActivityLogRepository logs, ChallengeClient challengeClient,
                           ActivityEventPublisher events) {
        this.activities = activities;
        this.logs = logs;
        this.challengeClient = challengeClient;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<ActivityDto> list(AuthUser user) {
        return mine(user).stream().map(ActivityDto::of).toList();
    }

    @Transactional(readOnly = true)
    public ActivityDto get(AuthUser user, UUID id) {
        return ActivityDto.of(owned(user, id));
    }

    @Transactional
    public ActivityDto create(AuthUser user, ActivityRequest req) {
        Activity a = new Activity(user.tenantId(), user.userId());
        apply(user, a, req);
        activities.save(a);
        events.activityChanged("ActivityCreated", a);
        return ActivityDto.of(a);
    }

    @Transactional
    public ActivityDto update(AuthUser user, UUID id, ActivityRequest req) {
        Activity a = owned(user, id);
        apply(user, a, req);
        events.activityChanged("ActivityUpdated", a);
        return ActivityDto.of(a);
    }

    /** Used when a user accepts a timing/frequency recommendation. */
    @Transactional
    public ActivityDto updateSchedule(AuthUser user, UUID id, ScheduleRequest req) {
        Activity a = owned(user, id);
        validateDays(req.frequency(), req.daysOfWeek());
        a.setSchedule(req.frequency(), req.daysOfWeek(), req.preferredTime());
        events.activityChanged("ActivityScheduleChanged", a);
        return ActivityDto.of(a);
    }

    @Transactional
    public void delete(AuthUser user, UUID id) {
        Activity a = owned(user, id);
        a.setActive(false);
        events.activityChanged("ActivityArchived", a);
    }

    @Transactional(readOnly = true)
    public List<TodayItem> today(AuthUser user) {
        List<Activity> list = mine(user);
        Map<UUID, ActivityLog> byActivity = new HashMap<>();
        // Each activity has its own timezone, so "today" is computed per activity.
        Map<LocalDate, List<Activity>> byDate = list.stream()
                .collect(Collectors.groupingBy(a -> LocalDate.now(ZoneId.of(a.getTimezone()))));
        byDate.forEach((date, acts) -> logs.findByActivityIdInAndDate(acts.stream().map(Activity::getId).toList(), date)
                .forEach(l -> byActivity.put(l.getActivityId(), l)));
        return list.stream().map(a -> new TodayItem(ActivityDto.of(a),
                a.isScheduledOn(LocalDate.now(ZoneId.of(a.getTimezone()))),
                Optional.ofNullable(byActivity.get(a.getId())).map(LogDto::of).orElse(null))).toList();
    }

    @Transactional
    public LogDto logManual(AuthUser user, UUID activityId, LogRequest req) {
        Activity a = owned(user, activityId);
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of(a.getTimezone()));
        LocalDate date = req.date() != null ? req.date() : now.toLocalDate();
        if (date.isAfter(now.toLocalDate())) throw ApiException.badRequest("Cannot log a future date");
        if (date.isBefore(now.toLocalDate().minusDays(MAX_BACKFILL_DAYS)))
            throw ApiException.badRequest("Logs older than " + MAX_BACKFILL_DAYS + " days are not allowed");
        int hour = req.time() != null ? req.time().getHour()
                : date.equals(now.toLocalDate()) ? now.getHour() : a.getPreferredTime().getHour();

        // Manual log is authoritative for that day: it overwrites any previous status.
        ActivityLog log = logs.findByActivityIdAndDate(a.getId(), date).orElseGet(() -> new ActivityLog(a, date));
        log.record(req.status(), req.value(), req.note(), LogSource.MANUAL, null, hour);
        logs.save(log);
        events.activityLogged(a, log);
        return LogDto.of(log);
    }

    /**
     * Applies a normalized partner (wearable) event. Partner data may arrive late or more than once,
     * so it merges: value = max(old, new) and status can only be upgraded (MISSED < PARTIAL < DONE).
     */
    @Transactional
    public Optional<LogDto> logFromPartner(UUID tenantId, UUID userId, UUID activityId, LocalDate date, int hour,
                                           LogStatus status, java.math.BigDecimal value, String sourceEventId) {
        Optional<Activity> found = activities.findByTenantIdAndUserIdAndId(tenantId, userId, activityId)
                .filter(Activity::isActive);
        if (found.isEmpty()) return Optional.empty();
        Activity a = found.get();
        ActivityLog log = logs.findByActivityIdAndDate(a.getId(), date).orElse(null);
        if (log == null) {
            log = new ActivityLog(a, date);
            log.record(status, value, "Synced from wearable", LogSource.PARTNER, sourceEventId, hour);
        } else {
            LogStatus merged = log.getStatus().best(status);
            java.math.BigDecimal mergedValue = log.getValue() == null ? value
                    : value == null ? log.getValue() : log.getValue().max(value);
            boolean upgraded = merged != log.getStatus();
            log.record(merged, mergedValue, log.getNote(), upgraded ? LogSource.PARTNER : log.getSource(),
                    sourceEventId, upgraded ? hour : log.getHourOfDay());
        }
        logs.save(log);
        events.activityLogged(a, log);
        return Optional.of(LogDto.of(log));
    }

    @Transactional(readOnly = true)
    public List<LogDto> logs(AuthUser user, UUID activityId, LocalDate from, LocalDate to) {
        Activity a = owned(user, activityId);
        LocalDate today = LocalDate.now(ZoneId.of(a.getTimezone()));
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : end.minusDays(30);
        if (start.isAfter(end)) throw ApiException.badRequest("'from' must be before 'to'");
        return logs.findByTenantIdAndActivityIdAndDateBetweenOrderByDateDesc(user.tenantId(), a.getId(), start, end)
                .stream().map(LogDto::of).toList();
    }

    private List<Activity> mine(AuthUser user) {
        return activities.findByTenantIdAndUserIdAndActiveTrueOrderByPreferredTime(user.tenantId(), user.userId());
    }

    private Activity owned(AuthUser user, UUID id) {
        return activities.findByTenantIdAndUserIdAndId(user.tenantId(), user.userId(), id)
                .filter(Activity::isActive)
                .orElseThrow(() -> ApiException.notFound("Activity"));
    }

    private void apply(AuthUser user, Activity a, ActivityRequest req) {
        validateDays(req.frequency(), req.daysOfWeek());
        String tz = req.timezone() == null || req.timezone().isBlank() ? "UTC" : req.timezone();
        try {
            ZoneId.of(tz);
        } catch (DateTimeException e) {
            throw ApiException.badRequest("Unknown timezone: " + tz);
        }
        if (req.challengeId() != null && !req.challengeId().equals(a.getChallengeId())) {
            challengeClient.assertAccessible(req.challengeId());
        }
        a.setName(req.name().trim());
        a.setDescription(req.description());
        a.setCategory(req.category() == null || req.category().isBlank() ? "GENERAL" : req.category().toUpperCase());
        a.setSchedule(req.frequency(), req.daysOfWeek(), req.preferredTime());
        a.setDurationMinutes(req.durationMinutes() == null ? 30 : req.durationMinutes());
        a.setTargetValue(req.targetValue());
        a.setTargetUnit(req.targetUnit());
        a.setTimezone(tz);
        a.setChallengeId(req.challengeId());
    }

    private static void validateDays(Frequency f, List<DayOfWeek> days) {
        if (f == Frequency.WEEKLY && (days == null || days.isEmpty()))
            throw ApiException.badRequest("WEEKLY activities need at least one day in daysOfWeek");
    }

}
