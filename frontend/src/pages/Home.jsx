import clsx from "clsx";
import { AnimatePresence, motion } from "framer-motion";
import { ArrowUpRight, Bot, Clock, Gavel, ShieldCheck, Sparkles, TrendingUp } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { api } from "../lib/api";
import { useAuth } from "../lib/auth";
import { ago, compact, inr } from "../lib/format";
import { useTopic } from "../lib/socket";
import { Container } from "../components/Layout";
import { Countdown } from "../components/Countdown";
import { AuctionCard, CardGrid, CardSkeleton } from "../components/AuctionCard";
import { Button } from "../components/ui";
import { Odometer } from "../components/Odometer";

function TheBlock({ lot }) {
  const qc = useQueryClient();
  const [a, setA] = useState(lot);
  const bids = useQuery({ queryKey: ["bids", lot.id, 6], queryFn: () => api(`/api/auctions/${lot.id}/bids?limit=6`) });
  useEffect(() => setA(lot), [lot]);
  useTopic(`/topic/auctions/${lot.id}`, (next) => { setA((prev) => ({ ...prev, ...next })); });
  useTopic(`/topic/auctions/${lot.id}/bids`, (b) => qc.setQueryData(["bids", lot.id, 6], (old = []) => [b, ...old.filter((x) => x.id !== b.id)].slice(0, 6)));

  return (
    <div className="relative">
      <div className="absolute -inset-6 bg-brass/10 blur-3xl rounded-full pointer-events-none" aria-hidden />
      <Link to={`/auctions/${a.id}`} className="relative block panel bg-velvet overflow-hidden group">
        <div className="relative aspect-[16/10] overflow-hidden">
          <img src={a.imageUrls?.[0]} alt="" className="size-full object-cover transition duration-700 group-hover:scale-[1.03]" />
          <div className="absolute inset-0 bg-gradient-to-t from-velvet via-velvet/20 to-transparent" />
          <span className="absolute left-4 top-4 chip bg-live text-white"><span className="size-1.5 rounded-full bg-white animate-pulse-dot" />On the block</span>
        </div>
        <div className="relative -mt-20 px-5 sm:px-6 pb-6">
          <h2 className="text-xl sm:text-2xl font-semibold leading-tight line-clamp-2 max-w-[90%]">{a.title}</h2>
          <div className="mt-4 flex flex-wrap items-end justify-between gap-4">
            <div>
              <div className="text-[13px] text-mist">Current bid, {a.bidCount} so far</div>
              <Odometer value={inr(a.currentPrice)} className="board text-brass text-6xl sm:text-7xl mt-1" />
            </div>
            <Countdown end={a.endTime} big />
          </div>
          <div className="mt-5 border-t border-seam pt-4 space-y-2 min-h-[7.5rem]">
            <AnimatePresence initial={false}>
              {(bids.data ?? []).slice(0, 4).map((b, i) => (
                <motion.div key={b.id} layout initial={{ opacity: 0, x: -12 }} animate={{ opacity: 1, x: 0 }} exit={{ opacity: 0 }}
                  className={clsx("flex items-center justify-between text-sm", i === 0 ? "text-paper" : "text-haze")}>
                  <span className="flex items-center gap-2">
                    <Gavel className={clsx("size-3.5", i === 0 ? "text-brass" : "text-seam")} />
                    {b.bidderName}{b.kind === "AUTO" && <span className="text-xs text-haze">proxy</span>}{b.kind === "AGENT" && <span className="text-xs text-sky">AI agent</span>}
                  </span>
                  <span className="num">{inr(b.amount)} <span className="text-haze text-xs ml-1">{ago(b.createdAt)}</span></span>
                </motion.div>
              ))}
            </AnimatePresence>
            {bids.data?.length === 0 && <p className="text-sm text-mist">No bids yet. Opening bid {inr(a.startingPrice)}.</p>}
          </div>
        </div>
      </Link>
    </div>
  );
}

function LiveWire() {
  const [events, setEvents] = useState([]);
  useTopic("/topic/feed", (e) => setEvents((prev) => [{ ...e, key: `${Date.now()}-${Math.random()}` }, ...prev].slice(0, 14)));
  const recent = useQuery({ queryKey: ["home-recent"], queryFn: () => api("/api/auctions?sort=popular&size=10") });
  const items = useMemo(() => {
    if (events.length) return events;
    return (recent.data?.items ?? []).map((a) => ({ key: a.id, type: "BID", auctionId: a.id, title: a.title, imageUrl: a.imageUrls?.[0], bid: { amount: a.currentPrice, bidderName: a.leaderName ?? "opening" } }));
  }, [events, recent.data]);
  if (!items.length) return null;
  const row = [...items, ...items];
  return (
    <div className="border-y border-seam/60 bg-velvet/50 overflow-hidden" aria-label="Live activity">
      <div className="flex w-max animate-marquee hover:[animation-play-state:paused]">
        {row.map((e, i) => (
          <Link key={`${e.key}-${i}`} to={`/auctions/${e.auctionId}`} className="flex items-center gap-3 px-6 py-3 border-r border-seam/50 whitespace-nowrap hover:bg-plush/40">
            {e.imageUrl && <img src={e.imageUrl.replace("w=1200", "w=80")} alt="" className="size-8 rounded-md object-cover" />}
            <span className="text-sm text-mist max-w-[16rem] truncate">{e.title}</span>
            {e.type === "BID" && <span className="text-sm"><span className="price">{inr(e.bid?.amount)}</span> <span className="text-haze">by {e.bid?.bidderName}</span></span>}
            {e.type === "LISTED" && <span className="text-sm text-sky">just listed at {inr(e.price)}</span>}
            {e.type === "SOLD" && <span className="text-sm text-win">sold for {inr(e.price)}</span>}
            {e.type === "ENDED" && <span className="text-sm text-haze">ended unsold</span>}
          </Link>
        ))}
      </div>
    </div>
  );
}

function Stats() {
  const { data } = useQuery({ queryKey: ["stats-public"], queryFn: () => api("/api/stats/public"), refetchInterval: 15000 });
  if (!data) return null;
  const items = [
    [data.liveAuctions, "lots open right now"],
    [compact(data.totalBids), "bids placed"],
    [data.bidsLastHour, "bids in the last hour"],
    [inr(data.gmv).replace("₹", "₹ "), "hammered down so far"],
  ];
  return (
    <dl className="grid grid-cols-2 lg:grid-cols-4 gap-px bg-seam/60 rounded-2xl overflow-hidden border border-seam/60">
      {items.map(([v, l]) => (
        <div key={l} className="bg-ink px-5 py-6">
          <dt className="text-[13px] text-mist order-2">{l}</dt>
          <dd className="font-display num text-3xl font-semibold mt-1">{v}</dd>
        </div>
      ))}
    </dl>
  );
}

function Categories() {
  const { data } = useQuery({ queryKey: ["categories"], queryFn: () => api("/api/categories") });
  const list = (data ?? []).filter((c) => c.activeCount > 0).sort((a, b) => b.activeCount - a.activeCount);
  return (
    <div className="flex flex-wrap gap-x-2 gap-y-3">
      {list.map((c) => (
        <Link key={c.key} to={`/explore?category=${c.key}`}
          className="group inline-flex items-baseline gap-2 rounded-full border border-seam px-4 py-2 hover:border-brass hover:bg-brass/5 transition-colors">
          <span className="font-display text-lg font-medium group-hover:text-brass transition-colors">{c.label}</span>
          <span className="text-[13px] text-haze num">{c.activeCount}</span>
        </Link>
      ))}
    </div>
  );
}

function Section({ title, sub, to, children }) {
  return (
    <section className="mt-20">
      <div className="flex items-end justify-between gap-4 mb-6">
        <div>
          <h2 className="text-3xl sm:text-[2.5rem] font-semibold leading-none">{title}</h2>
          {sub && <p className="text-mist mt-2">{sub}</p>}
        </div>
        {to && <Link to={to} className="hidden sm:flex items-center gap-1 text-sm text-mist hover:text-brass shrink-0">See all<ArrowUpRight className="size-4" /></Link>}
      </div>
      {children}
    </section>
  );
}

export default function Home() {
  const { user } = useAuth();
  const ending = useQuery({ queryKey: ["home-ending"], queryFn: () => api("/api/auctions?sort=ending&size=12") });
  const fresh = useQuery({ queryKey: ["home-fresh"], queryFn: () => api("/api/auctions?sort=newest&size=8") });
  const recs = useQuery({ queryKey: ["recs"], queryFn: () => api("/api/ai/recommendations"), enabled: !!user });
  const lot = useMemo(() => {
    const items = ending.data?.items ?? [];
    return items.find((a) => a.bidCount > 0 && new Date(a.endTime) - Date.now() > 60_000) ?? items[0];
  }, [ending.data]);

  return (
    <>
      <Container className="pt-10 sm:pt-16 pb-14">
        <div className="grid lg:grid-cols-[1fr_1.05fr] gap-12 lg:gap-16 items-center">
          <div>
            <motion.h1 initial={{ opacity: 0, y: 20 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: .6, ease: [.2, .7, .2, 1] }}
              className="text-[3.25rem] sm:text-7xl xl:text-[5.5rem] font-bold leading-[.92] tracking-[-0.045em]">
              Every bid<br />lands in<br />order.
            </motion.h1>
            <motion.div initial={{ opacity: 0 }} animate={{ opacity: 1 }} transition={{ delay: .35, duration: .6 }}>
              <p className="text-lg text-mist mt-7 max-w-md leading-relaxed">
                Live auctions for watches, sneakers, cameras and art. Set a secret maximum and we bid for you, or hand the job to an AI agent with your budget.
              </p>
              <div className="mt-8 flex flex-wrap gap-3">
                <Link to="/explore"><Button size="lg">Browse live lots</Button></Link>
                <Link to="/sell"><Button size="lg" variant="ghost">Sell something</Button></Link>
              </div>
              <div className="mt-10 grid sm:grid-cols-3 gap-5 text-sm max-w-xl">
                <div className="flex gap-2.5"><ShieldCheck className="size-5 text-win shrink-0" /><span className="text-mist">Payment held in escrow until it arrives</span></div>
                <div className="flex gap-2.5"><Clock className="size-5 text-brass shrink-0" /><span className="text-mist">Late bids add 2 minutes, so no sniping</span></div>
                <div className="flex gap-2.5"><Bot className="size-5 text-sky shrink-0" /><span className="text-mist">AI price estimates on every lot</span></div>
              </div>
            </motion.div>
          </div>
          {lot ? <TheBlock lot={lot} /> : <div className="aspect-[16/12] rounded-2xl bg-velvet animate-pulse" />}
        </div>
      </Container>

      <LiveWire />

      <Container>
        {user && recs.data?.items?.length > 0 && (
          <Section title="Picked for you" sub="Based on what you bid on and watch.">
            <CardGrid items={recs.data.items.slice(0, 4)} reasons={recs.data.reasons} />
          </Section>
        )}

        <Section title="Closing soon" sub="Last chance on these. Bids in the final two minutes extend the clock." to="/explore?sort=ending">
          {ending.isLoading ? <CardSkeleton n={4} /> : (
            <div className="flex gap-5 overflow-x-auto scrollbar-none snap-x pb-2 -mx-4 px-4 sm:mx-0 sm:px-0">
              {(ending.data?.items ?? []).filter((a) => a.id !== lot?.id).slice(0, 10).map((a) => (
                <AuctionCard key={a.id} a={a} className="w-[17rem] shrink-0 snap-start" />
              ))}
            </div>
          )}
        </Section>

        <Section title="Browse by category">
          <Categories />
        </Section>

        <Section title="Fresh on the block" to="/explore?sort=newest">
          {fresh.isLoading ? <CardSkeleton n={8} /> : <CardGrid items={fresh.data?.items ?? []} />}
        </Section>

        <section className="mt-24 grid lg:grid-cols-[1fr_1.4fr] gap-10 items-start">
          <div>
            <h2 className="text-3xl sm:text-[2.5rem] font-semibold leading-none">Built so the hammer price is never wrong</h2>
            <p className="text-mist mt-4 max-w-md">Three servers share the work. If one dies mid-auction, the others elect a new coordinator in seconds and carry on. Every bid gets a logical timestamp and a fencing token, and closing an auction is a two-phase commit across the cluster.</p>
            <div className="mt-5 flex flex-wrap gap-x-6 gap-y-2">
              <Link to="/cluster" className="inline-flex items-center gap-1 link text-sm">Watch it live, and crash a server<ArrowUpRight className="size-4" /></Link>
              <Link to="/how-it-works#cluster" className="inline-flex items-center gap-1 link text-sm">How the cluster works<ArrowUpRight className="size-4" /></Link>
            </div>
          </div>
          <Stats />
        </section>

        <section className="mt-24 rounded-3xl border border-seam bg-gradient-to-br from-plush to-velvet p-8 sm:p-12 grid md:grid-cols-[1.3fr_1fr] gap-8 items-center overflow-hidden relative">
          <Sparkles className="absolute -right-6 -top-6 size-48 text-brass/10" strokeWidth={1} aria-hidden />
          <div className="relative">
            <h2 className="text-3xl sm:text-4xl font-semibold leading-tight">Snap a photo. Get a listing.</h2>
            <p className="text-mist mt-3 max-w-lg">Our AI identifies the item, writes the title and description, picks the category and suggests a starting price from what similar things actually sold for here.</p>
          </div>
          <div className="relative flex md:justify-end gap-3">
            <Link to="/sell"><Button size="lg"><TrendingUp className="size-4" />Start selling</Button></Link>
          </div>
        </section>
      </Container>
    </>
  );
}
