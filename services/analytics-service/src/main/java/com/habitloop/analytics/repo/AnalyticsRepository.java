package com.habitloop.analytics.repo;

import com.habitloop.analytics.domain.ActivityMeta;
import com.habitloop.analytics.domain.DayRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.PutItemResponse;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Single-table design (PK/SK). Every partition key starts with TENANT#, so a query can never cross tenants.
 *
 *   TENANT#t#USER#u        META#a                  activity snapshot (schedule, timezone, ...)
 *   TENANT#t#USER#u        ACT#a#DAY#2025-01-31    one item per activity per day (latest event wins)
 *   TENANT#t#CHALLENGE#c   USER#u#ACT#a            challenge leaderboard row
 *   TENANT#t#COHORTS       COHORT#2025-W05         aggregate counters per signup-week cohort (no PII)
 *   EVENT#id               EVENT                   processed-event marker with TTL (idempotency)
 */
@Repository
public class AnalyticsRepository {
    private final DynamoDbClient dynamo;
    private final String table;

    public AnalyticsRepository(DynamoDbClient dynamo, @Value("${habitloop.analytics.table}") String table) {
        this.dynamo = dynamo;
        this.table = table;
    }

    public static String userPk(String tenantId, String userId) {
        return "TENANT#" + tenantId + "#USER#" + userId;
    }

    // ---- idempotency ----

    public boolean isProcessed(String eventId) {
        return dynamo.getItem(b -> b.tableName(table).key(key("EVENT#" + eventId, "EVENT"))).hasItem();
    }

    public void markProcessed(String eventId) {
        Map<String, AttributeValue> item = key("EVENT#" + eventId, "EVENT");
        item.put("ttl", n(Instant.now().plus(7, ChronoUnit.DAYS).getEpochSecond()));
        dynamo.putItem(b -> b.tableName(table).item(item));
    }

    // ---- activity meta ----

    /** Conditional on version so an older, re-delivered event cannot overwrite a newer schedule. */
    public void putMeta(ActivityMeta m, long occurredAtMillis) {
        Map<String, AttributeValue> item = key(userPk(m.tenantId(), m.userId()), "META#" + m.activityId());
        item.put("tenantId", s(m.tenantId()));
        item.put("userId", s(m.userId()));
        item.put("activityId", s(m.activityId()));
        item.put("name", s(m.name()));
        item.put("frequency", s(m.frequency()));
        item.put("daysOfWeek", s(m.daysOfWeek()));
        item.put("preferredTime", s(m.preferredTime()));
        item.put("timezone", s(m.timezone()));
        item.put("createdDate", s(m.createdDate() == null ? null : m.createdDate().toString()));
        item.put("challengeId", s(m.challengeId()));
        item.put("active", AttributeValue.fromBool(m.active()));
        item.put("occurredAt", n(occurredAtMillis));
        try {
            dynamo.putItem(b -> b.tableName(table).item(item)
                    .conditionExpression("attribute_not_exists(PK) OR occurredAt <= :o")
                    .expressionAttributeValues(Map.of(":o", n(occurredAtMillis))));
        } catch (ConditionalCheckFailedException stale) {
            // a newer snapshot is already stored
        }
    }

    public List<ActivityMeta> listMeta(String tenantId, String userId) {
        return query(userPk(tenantId, userId), "META#").stream().map(AnalyticsRepository::toMeta).toList();
    }

    public java.util.Optional<ActivityMeta> getMeta(String tenantId, String userId, String activityId) {
        var res = dynamo.getItem(b -> b.tableName(table).key(key(userPk(tenantId, userId), "META#" + activityId)));
        return res.hasItem() ? java.util.Optional.of(toMeta(res.item())) : java.util.Optional.empty();
    }

    // ---- days ----

    public record UpsertResult(boolean applied, String previousStatus) {
    }

    /** Last-writer-wins by event time, not arrival time: out-of-order deliveries are ignored. */
    public UpsertResult upsertDay(String tenantId, String userId, DayRecord d, String weekday, long occurredAtMillis) {
        Map<String, AttributeValue> item = key(userPk(tenantId, userId), "ACT#" + d.activityId() + "#DAY#" + d.date());
        item.put("activityId", s(d.activityId()));
        item.put("date", s(d.date().toString()));
        item.put("status", s(d.status()));
        if (d.value() != null) item.put("value", n(d.value()));
        if (d.hour() != null) item.put("hour", n(d.hour()));
        item.put("weekday", s(weekday));
        item.put("source", s(d.source()));
        item.put("occurredAt", n(occurredAtMillis));
        try {
            PutItemResponse res = dynamo.putItem(b -> b.tableName(table).item(item)
                    .conditionExpression("attribute_not_exists(PK) OR occurredAt <= :o")
                    .expressionAttributeValues(Map.of(":o", n(occurredAtMillis)))
                    .returnValues(ReturnValue.ALL_OLD));
            String prev = res.hasAttributes() && res.attributes().containsKey("status") ? res.attributes().get("status").s() : null;
            return new UpsertResult(true, prev);
        } catch (ConditionalCheckFailedException stale) {
            return new UpsertResult(false, null);
        }
    }

    public List<DayRecord> listDays(String tenantId, String userId, String activityId) {
        return query(userPk(tenantId, userId), "ACT#" + activityId + "#DAY#").stream().map(AnalyticsRepository::toDay).toList();
    }

    public List<DayRecord> listAllDays(String tenantId, String userId) {
        return query(userPk(tenantId, userId), "ACT#").stream().map(AnalyticsRepository::toDay).toList();
    }

    // ---- challenge leaderboard ----

    public void putChallengeProgress(String tenantId, String challengeId, String userId, String activityId,
                                     String activityName, int doneDays, int currentStreak, int longestStreak,
                                     double completionRate, LocalDate lastLogDate) {
        Map<String, AttributeValue> item = key("TENANT#" + tenantId + "#CHALLENGE#" + challengeId, "USER#" + userId + "#ACT#" + activityId);
        item.put("userId", s(userId));
        item.put("activityId", s(activityId));
        item.put("activityName", s(activityName));
        item.put("doneDays", n(doneDays));
        item.put("currentStreak", n(currentStreak));
        item.put("longestStreak", n(longestStreak));
        item.put("completionRate", n(completionRate));
        item.put("lastLogDate", s(lastLogDate == null ? null : lastLogDate.toString()));
        dynamo.putItem(b -> b.tableName(table).item(item));
    }

    public List<Map<String, AttributeValue>> challengeProgress(String tenantId, String challengeId) {
        return query("TENANT#" + tenantId + "#CHALLENGE#" + challengeId, "USER#");
    }

    // ---- cohorts ----

    public void adjustCohort(String tenantId, String cohort, Map<String, Integer> deltas) {
        if (deltas.isEmpty()) return;
        StringBuilder expr = new StringBuilder("ADD ");
        Map<String, String> names = new HashMap<>();
        Map<String, AttributeValue> values = new HashMap<>();
        int i = 0;
        for (var e : deltas.entrySet()) {
            if (i > 0) expr.append(", ");
            expr.append("#f").append(i).append(" :v").append(i);
            names.put("#f" + i, e.getKey());
            values.put(":v" + i, n(e.getValue()));
            i++;
        }
        dynamo.updateItem(b -> b.tableName(table).key(key("TENANT#" + tenantId + "#COHORTS", "COHORT#" + cohort))
                .updateExpression(expr.toString())
                .expressionAttributeNames(names)
                .expressionAttributeValues(values));
    }

    public List<Map<String, AttributeValue>> listCohorts(String tenantId) {
        return query("TENANT#" + tenantId + "#COHORTS", "COHORT#");
    }

    // ---- helpers ----

    private List<Map<String, AttributeValue>> query(String pk, String skPrefix) {
        return dynamo.queryPaginator(b -> b.tableName(table)
                        .keyConditionExpression("PK = :pk AND begins_with(SK, :sk)")
                        .expressionAttributeValues(Map.of(":pk", s(pk), ":sk", s(skPrefix))))
                .items().stream().toList();
    }

    private static Map<String, AttributeValue> key(String pk, String sk) {
        Map<String, AttributeValue> m = new HashMap<>();
        m.put("PK", s(pk));
        m.put("SK", s(sk));
        return m;
    }

    static AttributeValue s(String v) {
        return v == null ? AttributeValue.fromNul(true) : AttributeValue.fromS(v);
    }

    static AttributeValue n(Number v) {
        return AttributeValue.fromN(String.valueOf(v));
    }

    public static String str(Map<String, AttributeValue> item, String k) {
        AttributeValue v = item.get(k);
        return v == null || Boolean.TRUE.equals(v.nul()) ? null : v.s();
    }

    public static Double num(Map<String, AttributeValue> item, String k) {
        AttributeValue v = item.get(k);
        return v == null || v.n() == null ? null : Double.valueOf(v.n());
    }

    private static ActivityMeta toMeta(Map<String, AttributeValue> i) {
        String created = str(i, "createdDate");
        AttributeValue active = i.get("active");
        return new ActivityMeta(str(i, "tenantId"), str(i, "userId"), str(i, "activityId"), str(i, "name"),
                str(i, "frequency"), str(i, "daysOfWeek"), str(i, "preferredTime"), str(i, "timezone"),
                created == null ? null : LocalDate.parse(created), str(i, "challengeId"),
                active == null || Boolean.TRUE.equals(active.bool()));
    }

    private static DayRecord toDay(Map<String, AttributeValue> i) {
        Double hour = num(i, "hour");
        return new DayRecord(str(i, "activityId"), LocalDate.parse(str(i, "date")), str(i, "status"),
                num(i, "value"), hour == null ? null : hour.intValue(), str(i, "source"));
    }
}
