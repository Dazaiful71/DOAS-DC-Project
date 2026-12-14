import clsx from "clsx";
import { parts } from "../lib/format";
import { useNow } from "../lib/hooks";

/** Live countdown. "big" renders the hero clock; otherwise a compact label that turns red in the last hour. */
export function Countdown({ end, big, className }) {
  const now = useNow(1000);
  const p = parts(new Date(end) - now);
  const urgent = p.total > 0 && p.total < 3600;
  const final = p.total > 0 && p.total <= 120;
  if (big) {
    const cells = p.d > 0 ? [[p.d, "days"], [p.h, "hrs"], [p.m, "min"]] : [[p.h, "hrs"], [p.m, "min"], [p.s, "sec"]];
    return (
      <div className={clsx("flex gap-2", className)} aria-label={`Time left ${p.d}d ${p.h}h ${p.m}m ${p.s}s`}>
        {cells.map(([v, l]) => (
          <div key={l} className={clsx("rounded-xl px-3 py-2 min-w-16 text-center border",
            final ? "border-live/60 bg-live/10" : "border-seam bg-ink/60")}>
            <div className={clsx("font-display num text-3xl font-semibold leading-none", final ? "text-live" : "text-paper")}>{String(v).padStart(2, "0")}</div>
            <div className="text-[11px] text-haze mt-1">{l}</div>
          </div>
        ))}
      </div>
    );
  }
  let label;
  if (p.total === 0) label = "Ended";
  else if (p.d > 0) label = `${p.d}d ${p.h}h`;
  else if (p.h > 0) label = `${p.h}h ${p.m}m`;
  else label = `${p.m}:${String(p.s).padStart(2, "0")}`;
  return (
    <span className={clsx("num inline-flex items-center gap-1.5", urgent ? "text-live" : "text-mist", className)}>
      {urgent && <span className="size-1.5 rounded-full bg-live animate-pulse-dot" />}
      {label}
    </span>
  );
}
