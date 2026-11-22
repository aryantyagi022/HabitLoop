"""Pure business logic for partner (wearable) event normalisation.

Kept free of AWS SDK calls so it can be unit-tested in isolation; handler.py does the I/O.
Input is the `data` block of a PartnerEventReceived envelope published by integration-service.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from decimal import Decimal, InvalidOperation
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

# Values beyond these limits are physically implausible for a single daily reading -> likely a faulty device
# or a malicious partner. Rejecting them protects streaks and leaderboards from poisoned data.
PLAUSIBLE_MAX = {
    "STEPS": Decimal("100000"),
    "ACTIVE_MINUTES": Decimal("1440"),
    "WORKOUT_MINUTES": Decimal("1440"),
    "SLEEP_HOURS": Decimal("24"),
    "DISTANCE_KM": Decimal("300"),
}
MAX_AGE = timedelta(days=7)
CLOCK_SKEW = timedelta(minutes=5)


@dataclass
class Result:
    accepted: bool
    reason: str | None = None
    data: dict = field(default_factory=dict)


def _parse_instant(text: str) -> datetime:
    dt = datetime.fromisoformat(text.replace("Z", "+00:00"))
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt


def _zone(name: str | None):
    try:
        return ZoneInfo(name or "UTC")
    except (ZoneInfoNotFoundError, ValueError):
        return timezone.utc


def normalize(data: dict, now: datetime | None = None) -> Result:
    now = now or datetime.now(timezone.utc)
    partner_event_id = data.get("partnerEventId")
    if not partner_event_id or not data.get("userId"):
        return Result(False, "MALFORMED_EVENT")

    base = {"partnerEventId": partner_event_id, "userId": data["userId"],
            "connectionId": data.get("connectionId"), "provider": data.get("provider"),
            "metric": data.get("metric")}

    if not data.get("activityId"):
        return Result(False, "UNMAPPED_METRIC", base)

    metric = data.get("metric")
    if metric not in PLAUSIBLE_MAX:
        return Result(False, "UNKNOWN_METRIC", base)
    try:
        value = Decimal(str(data.get("value")))
    except (InvalidOperation, TypeError):
        return Result(False, "INVALID_VALUE", base)
    if value.is_nan() or value < 0 or value > PLAUSIBLE_MAX[metric]:
        return Result(False, "IMPLAUSIBLE_VALUE", base)

    try:
        occurred = _parse_instant(str(data.get("occurredAt")))
    except ValueError:
        return Result(False, "INVALID_TIMESTAMP", base)
    if occurred > now + CLOCK_SKEW:
        return Result(False, "FUTURE_TIMESTAMP", base)
    if occurred < now - MAX_AGE:
        return Result(False, "STALE_EVENT", base)

    # Enrich: convert the instant into the user's local calendar day/hour (what habits and streaks care about)
    local = occurred.astimezone(_zone(data.get("timezone")))
    target = data.get("targetValue")
    try:
        target_dec = Decimal(str(target)) if target is not None else None
    except InvalidOperation:
        target_dec = None
    status = "DONE" if target_dec is None or value >= target_dec else "PARTIAL"

    return Result(True, None, {
        **base,
        "activityId": data["activityId"],
        "activityName": data.get("activityName"),
        "value": float(value),
        "targetValue": float(target_dec) if target_dec is not None else None,
        "occurredAt": occurred.astimezone(timezone.utc).isoformat().replace("+00:00", "Z"),
        "localDate": local.date().isoformat(),
        "localHour": local.hour,
        "status": status,
    })
