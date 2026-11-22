import json
import os
import sys
import unittest
from datetime import datetime, timezone
from unittest import mock

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
sys.modules.setdefault("boto3", mock.MagicMock())

from normalizer import normalize  # noqa: E402
import handler  # noqa: E402

NOW = datetime(2025, 1, 10, 12, 0, tzinfo=timezone.utc)


def data(**over):
    d = {"partnerEventId": "p1", "connectionId": "c1", "provider": "FITBIT_SIM", "userId": "u1",
         "metric": "STEPS", "value": 9100, "occurredAt": "2025-01-10T06:30:00Z", "timezone": "Asia/Kolkata",
         "activityId": "a1", "activityName": "Walk", "targetValue": 8000}
    d.update(over)
    return d


class NormalizeTest(unittest.TestCase):
    def test_enriches_with_local_date_hour_and_done(self):
        r = normalize(data(), NOW)
        self.assertTrue(r.accepted)
        self.assertEqual(r.data["localDate"], "2025-01-10")
        self.assertEqual(r.data["localHour"], 12)  # 06:30Z = 12:00 IST
        self.assertEqual(r.data["status"], "DONE")

    def test_local_date_can_cross_midnight(self):
        r = normalize(data(occurredAt="2025-01-09T20:00:00Z"), NOW)
        self.assertEqual((r.data["localDate"], r.data["localHour"]), ("2025-01-10", 1))

    def test_partial_below_target(self):
        self.assertEqual(normalize(data(value=4000), NOW).data["status"], "PARTIAL")

    def test_no_target_counts_as_done(self):
        self.assertEqual(normalize(data(targetValue=None), NOW).data["status"], "DONE")

    def test_rejections(self):
        cases = {
            "UNMAPPED_METRIC": data(activityId=None),
            "IMPLAUSIBLE_VALUE": data(value=250000),
            "INVALID_VALUE": data(value="abc"),
            "FUTURE_TIMESTAMP": data(occurredAt="2025-01-11T00:00:00Z"),
            "STALE_EVENT": data(occurredAt="2024-12-01T00:00:00Z"),
            "INVALID_TIMESTAMP": data(occurredAt="yesterday"),
            "UNKNOWN_METRIC": data(metric="HEART_RATE"),
            "MALFORMED_EVENT": data(userId=None),
        }
        for reason, d in cases.items():
            with self.subTest(reason):
                r = normalize(d, NOW)
                self.assertFalse(r.accepted)
                self.assertEqual(r.reason, reason)

    def test_unknown_timezone_falls_back_to_utc(self):
        self.assertEqual(normalize(data(timezone="Mars/Base"), NOW).data["localHour"], 6)


class HandlerTest(unittest.TestCase):
    def event(self, **over):
        return {"detail-type": "PartnerEventReceived", "source": "habitloop.integration",
                "detail": {"eventId": "e1", "tenantId": "t1", "data": data(**over)}}

    def test_deterministic_event_id_for_idempotency(self):
        e1, ok, _ = handler.build_entry(self.event(), NOW)
        e2, _, _ = handler.build_entry(self.event(), NOW)
        self.assertTrue(ok)
        self.assertEqual(json.loads(e1["Detail"])["eventId"], "norm-p1")
        self.assertEqual(e1["Detail"], e2["Detail"])
        self.assertEqual(e1["DetailType"], "PartnerEventNormalized")
        self.assertEqual(e1["Source"], "habitloop.normalizer")

    def test_rejected_envelope(self):
        e, ok, reason = handler.build_entry(self.event(activityId=None), NOW)
        body = json.loads(e["Detail"])
        self.assertFalse(ok)
        self.assertEqual(e["DetailType"], "PartnerEventRejected")
        self.assertEqual(body["eventId"], "rej-p1")
        self.assertEqual(body["data"]["reason"], "UNMAPPED_METRIC")
        self.assertEqual(body["tenantId"], "t1")

    def test_handler_raises_on_failed_put_so_lambda_retries(self):
        client = mock.MagicMock()
        client.put_events.return_value = {"FailedEntryCount": 1, "Entries": [{"ErrorCode": "x"}]}
        with mock.patch.object(handler, "_events", return_value=client):
            with self.assertRaises(RuntimeError):
                handler.lambda_handler(self.event(), None)

    def test_handler_publishes(self):
        client = mock.MagicMock()
        client.put_events.return_value = {"FailedEntryCount": 0, "Entries": [{"EventId": "x"}]}
        with mock.patch.object(handler, "_events", return_value=client):
            recent = datetime.now(timezone.utc).replace(microsecond=0).isoformat()
            out = handler.lambda_handler(self.event(occurredAt=recent), None)
        self.assertEqual(out["eventId"], "norm-p1")
        client.put_events.assert_called_once()


if __name__ == "__main__":
    unittest.main()
