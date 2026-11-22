"""AWS Lambda entry point: EventBridge rule (PartnerEventReceived) -> validate/enrich -> publish result.

Idempotency: the outgoing envelope eventId is derived deterministically from the partner event id
("norm-<id>" / "rej-<id>"), so if EventBridge retries this Lambda or integration-service's outbox
re-publishes the same raw event, downstream consumers dedupe on eventId (inbox / processed_events table).
"""
from __future__ import annotations

import json
import logging
import os
from datetime import datetime, timezone

import boto3

from normalizer import normalize

log = logging.getLogger()
log.setLevel(logging.INFO)

SOURCE = "habitloop.normalizer"
_client = None


def _events():
    global _client
    if _client is None:
        kwargs = {}
        endpoint = os.environ.get("EVENTS_ENDPOINT_URL") or os.environ.get("AWS_ENDPOINT_URL")
        if endpoint:
            kwargs["endpoint_url"] = endpoint
        _client = boto3.client("events", **kwargs)
    return _client


def build_entry(event: dict, now: datetime | None = None) -> tuple[dict, bool, str | None]:
    detail = event.get("detail") or {}
    if isinstance(detail, str):
        detail = json.loads(detail)
    tenant_id = detail.get("tenantId")
    data = detail.get("data") or {}
    result = normalize(data, now)
    pid = data.get("partnerEventId") or detail.get("eventId")
    detail_type = "PartnerEventNormalized" if result.accepted else "PartnerEventRejected"
    payload = dict(result.data) if result.data else {"partnerEventId": pid}
    if not result.accepted:
        payload["reason"] = result.reason
    envelope = {
        "eventId": f"{'norm' if result.accepted else 'rej'}-{pid}",
        "eventType": detail_type,
        "tenantId": tenant_id,
        "occurredAt": (now or datetime.now(timezone.utc)).isoformat().replace("+00:00", "Z"),
        "causationId": detail.get("eventId"),
        "data": payload,
    }
    entry = {
        "Source": SOURCE,
        "DetailType": detail_type,
        "Detail": json.dumps(envelope),
        "EventBusName": os.environ.get("EVENT_BUS_NAME", "habitloop-bus"),
    }
    return entry, result.accepted, result.reason


def lambda_handler(event, context):
    entry, accepted, reason = build_entry(event)
    env = json.loads(entry["Detail"])
    res = _events().put_events(Entries=[entry])
    if res.get("FailedEntryCount", 0):
        # Raise so Lambda's async retry policy (and then the on-failure DLQ) kicks in
        raise RuntimeError(f"put_events failed: {res['Entries']}")
    # Structured log line -> CloudWatch metric filters (NORMALIZER_ACCEPTED / NORMALIZER_REJECTED)
    log.info(json.dumps({"msg": "NORMALIZER_ACCEPTED" if accepted else "NORMALIZER_REJECTED",
                         "reason": reason, "eventId": env["eventId"], "tenantId": env["tenantId"]}))
    return {"eventId": env["eventId"], "accepted": accepted, "reason": reason}
