# Load test results

Run on 2026-12-20 21:09 UTC: 3 nodes, 61 virtual bidders, 180 s of bidding, 4 nodes killed with SIGKILL during the run.

| Metric | Value |
|---|---|
| Bids accepted | **5,478** (30.4 per second) |
| Bids attempted | 15,175 |
| Rejected by the rules (too low, already leading, closing) | 9,636 |
| Failed (5xx or no answer, mostly on the node being killed) | 61 (0.40%) |
| Accepted bid latency p50 / p95 / p99 | 218 / 671 / 2006 ms |
| Bids the server acknowledged / missing from the database afterwards | 8,460 / **0** |
| Auctions closed by 2PC during the run | 25 |
| Leader failovers measured | 2 |
| Time to a new agreed leader (median / worst) | 13.7 s / 14.9 s |
| Correctness checks passed | **16 / 16** |

## Correctness checks

| # | Invariant | Violations | Result |
|---|---|---|---|
| 1 | bid counter matches stored bids | 0 | PASS |
| 2 | every new request outbid the previous one | 0 | PASS |
| 3 | bids inside one request never go down | 0 | PASS |
| 4 | no bid was written twice | 0 | PASS |
| 5 | price equals the last bid | 0 | PASS |
| 6 | leader is whoever placed the last bid | 0 | PASS |
| 7 | no bid landed after the auction closed | 0 | PASS |
| 8 | sold auctions went to the leader at the final price | 0 | PASS |
| 9 | every sold auction has exactly one order | 0 | PASS |
| 10 | unsold auctions have no order | 0 | PASS |
| 11 | each auction won through 2PC charged the winner exactly once | 0 | PASS |
| 12 | wallet balance equals the sum of its ledger | 0 | PASS |
| 13 | no negative balances | 0 | PASS |
| 14 | held money never exceeds the balance | 0 | PASS |
| 15 | no expired auction left open | 0 | PASS |
| 16 | no two-phase commit left undecided | 0 | PASS |

## Chaos timeline

```text
[02:35:27] bids are flowing, starting chaos
[02:35:38] round 1: kill -9 node 3 (leader)
[02:35:51]   new leader: node 2 after 12475 ms
[02:36:03]   restart node 3
[02:36:24] round 2: kill -9 node 1 (node)
[02:36:38]   restart node 1
[02:36:58] round 3: kill -9 node 3 (leader)
[02:37:13]   new leader: node 2 after 14902 ms
[02:37:26]   restart node 3
[02:37:47] round 4: kill -9 node 3 (node)
[02:38:00]   restart node 3
[02:38:21] chaos finished after 4 rounds
```

Reproduce with `loadtest/run.sh` (defaults: 60 bidders, 3 minutes, chaos on). Measured on a Windows laptop running all three nodes, Postgres, Redis, nginx, Prometheus and Grafana in Docker Desktop, so treat the absolute numbers as a floor.
