#!/usr/bin/env bash
# Crashes real nodes while the load test runs: every round it SIGKILLs one auction server (the
# leader every other round, so failover gets exercised), waits, and starts it again.
# When the leader dies it measures how long the cluster takes to agree on a new one.
#
#   loadtest/chaos.sh <compose-project> <base-url> <seconds-to-run> <results-dir>
set -uo pipefail

PROJECT=${1:-doas-loadtest}
BASE=${2:-http://localhost:8088}
RUN_FOR=${3:-180}
OUT=${4:-loadtest/results}
DOWN_FOR=${DOWN_FOR:-12}
GAP=${GAP:-18}

log="$OUT/chaos.log"
failovers="$OUT/failovers.txt"
: > "$log"; : > "$failovers"

now_ms() { date +%s%3N; }
summary() { curl -s --max-time 2 "$BASE/api/cluster/summary"; }
# Leader id, but only once every live node agrees on it.
agreed_leader() {
  local out
  out=$(summary | python -c '
import json,sys
try:
    s=json.load(sys.stdin)
    l=s.get("leaderId",-1)
    print(l if l and l>0 and not s.get("electing") else -1)
except Exception:
    print(-1)' 2>/dev/null | tr -d '\r' | tail -n 1)
  [[ "$out" =~ ^-?[0-9]+$ ]] && echo "$out" || echo -1
}

say() { echo "[$(date +%H:%M:%S)] $*" | tee -a "$log"; }

# Wait until the load test has finished its setup and bids are really flowing.
bids_last_hour() { curl -s --max-time 2 "$BASE/api/stats/public" | python -c 'import json,sys
try: print(int(json.load(sys.stdin).get("bidsLastHour",0)))
except Exception: print(0)' 2>/dev/null | tr -d '\r' | tail -n 1; }
start=$(bids_last_hour)
for i in $(seq 1 300); do
  [ "$(bids_last_hour)" -gt $(( ${start:-0} + 200 )) ] && break
  sleep 2
done
say "bids are flowing, starting chaos"
sleep 10
end=$(( $(date +%s) + RUN_FOR - 50 ))
round=0
while [ "$(date +%s)" -lt "$end" ]; do
  round=$((round + 1))
  leader=$(agreed_leader)
  if [ $((round % 2)) -eq 1 ] && [ "$leader" -gt 0 ]; then
    victim=$leader; kind="leader"
  else
    victim=$(( (RANDOM % 3) + 1 )); kind="node"
    [ "$victim" = "$leader" ] && kind="leader"
  fi
  container="${PROJECT}-auction-server-${victim}-1"
  say "round $round: kill -9 node $victim ($kind)"
  t0=$(now_ms)
  docker kill --signal KILL "$container" >/dev/null 2>&1

  if [ "$kind" = "leader" ]; then
    # Poll until a different, agreed leader is reported.
    while :; do
      l=$(agreed_leader)
      if [ "$l" -gt 0 ] && [ "$l" != "$victim" ]; then
        ms=$(( $(now_ms) - t0 ))
        say "  new leader: node $l after ${ms} ms"
        echo "$ms" >> "$failovers"
        break
      fi
      [ $(( $(now_ms) - t0 )) -gt 60000 ] && { say "  no new leader within 60 s"; echo "60000" >> "$failovers"; break; }
      sleep 0.2
    done
  fi

  sleep "$DOWN_FOR"
  say "  restart node $victim"
  docker start "$container" >/dev/null 2>&1
  sleep "$GAP"
done
say "chaos finished after $round rounds"
