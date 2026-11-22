#!/usr/bin/env bash
# Seeds a realistic demo account for the UI walkthrough / recording.
#   ./scripts/seed-demo.sh                          -> http://localhost:8088
#   BASE_URL=https://dxxxx.cloudfront.net ./scripts/seed-demo.sh
# Login afterwards: demo@habitloop.dev / Passw0rd!   (a friend account joins the same tenant)
set -euo pipefail
BASE=${BASE_URL:-http://localhost:8088}
PASS='Passw0rd!'
api() { # api TOKEN METHOD PATH [JSON]
  local args=(-sS -f -X "$2" "$BASE$3" -H "Content-Type: application/json")
  [[ -n "$1" ]] && args+=(-H "Authorization: Bearer $1")
  [[ $# -ge 4 ]] && args+=(-d "$4")
  curl "${args[@]}"
}

if api "" POST /api/auth/login "{\"email\":\"demo@habitloop.dev\",\"password\":\"$PASS\"}" >/dev/null 2>&1; then
  echo "demo@habitloop.dev already exists - nothing to do"; exit 0
fi

echo "Creating demo tenant + users"
REG=$(api "" POST /api/auth/register "{\"email\":\"demo@habitloop.dev\",\"password\":\"$PASS\",\"displayName\":\"Aryan\",\"timezone\":\"Asia/Kolkata\",\"tenantName\":\"Loop Runners\"}")
T=$(echo "$REG" | jq -r .token); CODE=$(echo "$REG" | jq -r .tenant.joinCode)
F=$(api "" POST /api/auth/register "{\"email\":\"friend@habitloop.dev\",\"password\":\"$PASS\",\"displayName\":\"Riya\",\"timezone\":\"Asia/Kolkata\",\"tenantJoinCode\":\"$CODE\"}" | jq -r .token)

echo "Challenges"
CH=$(api "$T" POST /api/challenges "{\"name\":\"30-Day Move More\",\"description\":\"Move at least 3 times a week\",\"category\":\"FITNESS\",\"visibility\":\"PUBLIC\",\"startDate\":\"$(date -d '-40 days' +%F)\",\"endDate\":\"$(date -d '+20 days' +%F)\",\"targetPerWeek\":3}" | jq -r .id)
api "$F" POST "/api/challenges/$CH/join" >/dev/null
PRIV=$(api "$F" POST /api/challenges "{\"name\":\"Mindful Mornings\",\"description\":\"Invite-only meditation circle\",\"category\":\"MINDFULNESS\",\"visibility\":\"PRIVATE\",\"startDate\":\"$(date +%F)\",\"endDate\":\"$(date -d '+30 days' +%F)\",\"targetPerWeek\":5}" | jq -r .id)
api "$F" POST "/api/challenges/$PRIV/invites" '{"email":"demo@habitloop.dev"}' >/dev/null   # pending invite for the demo user

echo "Activities"
mk() { api "$1" POST /api/activities "$2" | jq -r .id; }
RUN=$(mk "$T" "{\"name\":\"Morning run\",\"category\":\"FITNESS\",\"frequency\":\"WEEKLY\",\"daysOfWeek\":[\"MONDAY\",\"WEDNESDAY\",\"FRIDAY\"],\"preferredTime\":\"07:00\",\"durationMinutes\":30,\"targetValue\":30,\"targetUnit\":\"minutes\",\"timezone\":\"Asia/Kolkata\",\"challengeId\":\"$CH\"}")
READ=$(mk "$T" '{"name":"Read 20 pages","category":"LEARNING","frequency":"DAILY","preferredTime":"22:30","durationMinutes":25,"targetValue":20,"targetUnit":"pages","timezone":"Asia/Kolkata"}')
WATER=$(mk "$T" '{"name":"Drink 2L water","category":"HEALTH","frequency":"DAILY","preferredTime":"09:00","targetValue":2,"targetUnit":"litres","timezone":"Asia/Kolkata"}')
FRUN=$(mk "$F" "{\"name\":\"Evening walk\",\"category\":\"FITNESS\",\"frequency\":\"DAILY\",\"preferredTime\":\"18:30\",\"durationMinutes\":30,\"timezone\":\"Asia/Kolkata\",\"challengeId\":\"$CH\"}")

echo "Six weeks of history (patterns the recommender can spot)"
log() { api "$1" POST "/api/activities/$2/logs" "{\"date\":\"$3\",\"time\":\"$4\",\"status\":\"$5\"}" >/dev/null || true; }
for i in $(seq 42 -1 1); do
  d=$(date -d "-$i days" +%F); dow=$(date -d "$d" +%u)
  # Run: planned 07:00 but actually done in the evening; mornings get missed -> TIME_SHIFT
  case $dow in 1|3|5) if (( i % 3 == 0 )); then log "$T" "$RUN" "$d" 07:10 MISSED; else log "$T" "$RUN" "$d" 19:20 DONE; fi;; esac
  # Reading: daily target, Fri-Sun usually skipped -> FREQUENCY_ADJUST
  if (( dow >= 5 )); then log "$T" "$READ" "$d" 22:40 MISSED; elif (( i % 5 == 0 )); then log "$T" "$READ" "$d" 22:45 PARTIAL; else log "$T" "$READ" "$d" 22:35 DONE; fi
  # Water: solid streak
  (( i % 9 == 0 )) && log "$T" "$WATER" "$d" 21:00 PARTIAL || log "$T" "$WATER" "$d" 20:30 DONE
  # Friend's walk keeps the challenge feed lively
  (( i % 4 == 0 )) || log "$F" "$FRUN" "$d" 18:40 DONE
done

echo "Wearable connection (FITBIT_SIM -> Morning run)"
api "$T" POST /api/integrations/connections "{\"provider\":\"FITBIT_SIM\",\"timezone\":\"Asia/Kolkata\",\"mappings\":[{\"metric\":\"ACTIVE_MINUTES\",\"activityId\":\"$RUN\",\"targetValue\":30}]}" >/dev/null

echo "Done. Log in as demo@habitloop.dev / $PASS (analytics catch up within a few seconds)."
