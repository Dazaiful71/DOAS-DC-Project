#!/usr/bin/env bash
# One-command load + chaos + correctness run on a throwaway copy of the cluster.
#
#   loadtest/run.sh                 # 3 minute run, 60 virtual bidders
#   DURATION=5m VUS=100 loadtest/run.sh
#   KEEP=1 loadtest/run.sh          # leave the test cluster running afterwards
#   CHAOS=0 loadtest/run.sh         # load only, no node kills
#
# It never touches your normal stack: everything runs in the compose project "doas-loadtest"
# with its own database volumes, on port 8088, and is deleted at the end (unless KEEP=1).
set -euo pipefail
cd "$(dirname "$0")/.."

PROJECT=doas-loadtest
PORT=${LOADTEST_PORT:-8088}
DURATION=${DURATION:-3m}
VUS=${VUS:-60}
CHAOS=${CHAOS:-1}
OUT=loadtest/results
mkdir -p "$OUT"

secs() { local d=$1; case $d in *m) echo $(( ${d%m} * 60 ));; *s) echo "${d%s}";; *) echo "$d";; esac; }
compose() {
  WEB_PORT=$PORT SEED_DEMO_DATA=true \
  RATE_LIMIT_PER_MINUTE=1000000 BID_RATE_LIMIT_PER_MINUTE=1000000 AUTH_RATE_LIMIT_PER_MINUTE=1000000 \
  CORS_ORIGINS="http://localhost:$PORT" \
    docker compose -p "$PROJECT" "$@"
}

echo "==> Starting the test cluster ($PROJECT on :$PORT)"
compose up -d --build postgres redis auction-server-1 auction-server-2 auction-server-3 web prometheus grafana
for i in $(seq 1 90); do
  n=$(compose ps --format '{{.Service}} {{.Health}}' | grep -c 'auction-server-[123] healthy' || true)
  [ "$n" = "3" ] && break
  sleep 2
done
echo "    $n/3 nodes healthy"
sleep 8   # first election and seeding

NET="${PROJECT}_doas"
RUN_ID=$(date +%H%M%S)

if [ "$CHAOS" = "1" ]; then
  echo "==> Chaos: killing nodes during the run (log in $OUT/chaos.log)"
  bash loadtest/chaos.sh "$PROJECT" "http://localhost:$PORT" "$(secs "$DURATION")" "$OUT" &
  CHAOS_PID=$!
else
  : > "$OUT/chaos.log"; : > "$OUT/failovers.txt"
fi

echo "==> k6: $VUS bidders for $DURATION"
MSYS_NO_PATHCONV=1 docker run --rm --network "$NET" -v "$(pwd -W 2>/dev/null || pwd)/loadtest:/scripts:ro" \
  -v "$(pwd -W 2>/dev/null || pwd)/$OUT:/results" \
  -e BASE_URL=http://web -e VUS="$VUS" -e DURATION="$DURATION" -e RUN_ID="$RUN_ID" \
  grafana/k6:0.55.0 run --quiet --log-output=stdout --log-format=raw /scripts/bids.js > "$OUT/k6.txt" 2>&1 || true
grep -v '^ACK ' "$OUT/k6.txt" || true
grep -o '^ACK [0-9a-f-]*' "$OUT/k6.txt" | cut -d' ' -f2 | sort -u > "$OUT/acked.txt" || true

[ -n "${CHAOS_PID:-}" ] && wait "$CHAOS_PID" || true

echo "==> Making sure every node is back and letting settlements drain"
compose start auction-server-1 auction-server-2 auction-server-3 >/dev/null 2>&1 || true
sleep 45

echo "==> Correctness checks"
compose exec -T postgres psql -U auctionuser -d auctiondb -P pager=off -f - < loadtest/check.sql | tee "$OUT/check.txt"

echo "==> Every acknowledged bid must be in the database"
{
  echo "CREATE TEMP TABLE acked(id uuid PRIMARY KEY);"
  echo "COPY acked FROM STDIN;"
  cat "$OUT/acked.txt"
  echo '\.'
  echo "SELECT (SELECT count(*) FROM acked) AS acknowledged, (SELECT count(*) FROM acked a WHERE NOT EXISTS (SELECT 1 FROM bids b WHERE b.id = a.id)) AS missing;"
} | compose exec -T postgres psql -U auctionuser -d auctiondb -At -F ' ' | tail -n 1 | tee "$OUT/acked-check.txt"

python loadtest/report.py "$OUT" "$(secs "$DURATION")" | tee "$OUT/RESULTS.md"

if [ "${KEEP:-0}" != "1" ]; then
  echo "==> Removing the test cluster"
  compose down -v >/dev/null 2>&1
fi

grep -q "FAIL" "$OUT/check.txt" && { echo "Correctness check FAILED"; exit 1; }
[ "$(cut -d' ' -f2 "$OUT/acked-check.txt")" = "0" ] || { echo "Acknowledged bids are MISSING"; exit 1; }
echo "All correctness checks passed."
