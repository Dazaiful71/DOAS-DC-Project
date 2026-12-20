"""Turns one load-test run (k6 summary, chaos log, checker output) into a short Markdown report."""
import json
import re
import statistics
import sys
from datetime import datetime, timezone
from pathlib import Path

out = Path(sys.argv[1] if len(sys.argv) > 1 else "loadtest/results")
summary = json.loads((out / "k6-summary.json").read_text())
m = summary["metrics"]
total_secs = summary["state"]["testRunDurationMs"] / 1000
# Rates are over the bidding window, not k6's setup (registering users and listing lots).
secs = float(sys.argv[2]) if len(sys.argv) > 2 else total_secs
acked, missing = (out / "acked-check.txt").read_text().split()[:2] if (out / "acked-check.txt").exists() else ("?", "?")


def val(name, key, default=0):
    return m.get(name, {}).get("values", {}).get(key, default)


accepted = val("bids_accepted", "count")
rejected = val("bids_rejected", "count")
failed = val("bids_failed", "count")
attempted = accepted + rejected + failed
failovers = [int(x) for x in (out / "failovers.txt").read_text().split()] if (out / "failovers.txt").exists() else []
kills = sum(1 for line in (out / "chaos.log").read_text().splitlines() if "kill -9" in line) if (out / "chaos.log").exists() else 0

checks = []
for line in (out / "check.txt").read_text().splitlines():
    parts = [p.strip() for p in line.split("|")]
    if len(parts) == 4 and parts[0].isdigit():
        checks.append(parts)
passed = sum(1 for c in checks if c[3] == "PASS")

print(f"# Load test results\n")
print(f"Run on {datetime.now(timezone.utc):%Y-%m-%d %H:%M} UTC: 3 nodes, {int(val('vus_max', 'value'))} virtual bidders, "
      f"{secs:.0f} s of bidding, {kills} nodes killed with SIGKILL during the run.\n")
print("| Metric | Value |")
print("|---|---|")
print(f"| Bids accepted | **{accepted:,.0f}** ({accepted / secs:.1f} per second) |")
print(f"| Bids attempted | {attempted:,.0f} |")
print(f"| Rejected by the rules (too low, already leading, closing) | {rejected:,.0f} |")
print(f"| Failed (5xx or no answer, mostly on the node being killed) | {failed:,.0f} ({(failed / attempted * 100) if attempted else 0:.2f}%) |")
print(f"| Accepted bid latency p50 / p95 / p99 | {val('bid_latency', 'med'):.0f} / {val('bid_latency', 'p(95)'):.0f} / {val('bid_latency', 'p(99)'):.0f} ms |")
print(f"| Bids the server acknowledged / missing from the database afterwards | {int(acked):,} / **{missing}** |" if acked != "?" else "| Acknowledged bids checked | not run |")
print(f"| Auctions closed by 2PC during the run | {val('auctions_closed', 'count'):.0f} |")
if failovers:
    print(f"| Leader failovers measured | {len(failovers)} |")
    print(f"| Time to a new agreed leader (median / worst) | {statistics.median(failovers) / 1000:.1f} s / {max(failovers) / 1000:.1f} s |")
print(f"| Correctness checks passed | **{passed} / {len(checks)}** |")
print()
print("## Correctness checks\n")
print("| # | Invariant | Violations | Result |")
print("|---|---|---|---|")
for c in checks:
    print(f"| {c[0]} | {c[1]} | {c[2]} | {c[3]} |")
