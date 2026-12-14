import clsx from "clsx";
import { Gavel, Heart } from "lucide-react";
import { Link } from "react-router-dom";
import { inr } from "../lib/format";
import { Countdown } from "./Countdown";
import { StatusChip } from "./ui";

export function AuctionCard({ a, reason, className }) {
  const ended = a.status !== "ACTIVE";
  return (
    <Link to={`/auctions/${a.id}`} className={clsx("group block", className)}>
      <div className="relative aspect-[4/3] overflow-hidden rounded-[var(--radius-lot)] bg-plush">
        {a.imageUrls?.[0] ? (
          <img src={a.imageUrls[0].replace("w=1200", "w=600")} alt="" loading="lazy"
            className="size-full object-cover transition duration-500 group-hover:scale-[1.04]" />
        ) : <div className="size-full grid place-items-center text-haze"><Gavel className="size-10" /></div>}
        <div className="absolute inset-x-0 bottom-0 h-1/2 bg-gradient-to-t from-ink/80 to-transparent" />
        <div className="absolute left-3 bottom-3 flex items-center gap-2">
          {ended ? <StatusChip status={a.status} /> : (
            <span className="chip bg-ink/80 backdrop-blur text-paper"><Countdown end={a.endTime} /></span>
          )}
        </div>
        {a.myStatus && <StatusChip status={a.myStatus} className="absolute right-3 top-3" />}
        {a.watching && !a.myStatus && <Heart className="absolute right-3 top-3 size-5 fill-live text-live" />}
      </div>
      <div className="pt-3 px-0.5">
        <h3 className="font-sans font-medium text-[15px] leading-snug line-clamp-2 text-paper group-hover:text-brass transition-colors" style={{ letterSpacing: 0 }}>{a.title}</h3>
        <div className="mt-1.5 flex items-baseline justify-between gap-2">
          <span className="price text-xl">{inr(a.finalPrice ?? a.currentPrice)}</span>
          <span className="text-[13px] text-haze">{a.bidCount ? `${a.bidCount} bid${a.bidCount > 1 ? "s" : ""}` : "No bids yet"}</span>
        </div>
        {reason && <p className="text-[13px] text-mist mt-1">{reason}</p>}
      </div>
    </Link>
  );
}

export function CardGrid({ items, reasons, cols = "sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4" }) {
  return (
    <div className={clsx("grid gap-x-5 gap-y-8", cols)}>
      {items.map((a) => <AuctionCard key={a.id} a={a} reason={reasons?.[a.id]} />)}
    </div>
  );
}

export function CardSkeleton({ n = 8 }) {
  return (
    <div className="grid gap-x-5 gap-y-8 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
      {Array.from({ length: n }).map((_, i) => (
        <div key={i} className="animate-pulse">
          <div className="aspect-[4/3] rounded-[var(--radius-lot)] bg-plush" />
          <div className="h-4 bg-plush rounded mt-3 w-4/5" /><div className="h-5 bg-plush rounded mt-2 w-1/3" />
        </div>
      ))}
    </div>
  );
}
