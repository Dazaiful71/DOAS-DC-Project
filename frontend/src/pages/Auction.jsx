import clsx from "clsx";
import { AnimatePresence, motion } from "framer-motion";
import { Bot, ChevronLeft, Eye, History, Users, Gavel, Heart, Pause, Play, Pencil, ShieldCheck, Sparkles, Square, Timer, Zap } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Area, AreaChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { toast } from "sonner";
import { api, del, post } from "../lib/api";
import { useAuth } from "../lib/auth";
import { ago, conditionLabel, dateTime, inr } from "../lib/format";
import { useTopic } from "../lib/socket";
import { Container } from "../components/Layout";
import { Countdown } from "../components/Countdown";
import { Avatar, Button, Empty, Modal, PageLoader, Spinner, Stars, StatusChip, Tabs } from "../components/ui";
import { Odometer } from "../components/Odometer";
import { usePresence } from "../lib/presence";

const PUBLIC_FIELDS = ["currentPrice", "bidCount", "minNextBid", "endTime", "extensionCount", "status", "reserveMet", "buyNowPrice",
  "leaderId", "watchCount", "winnerId", "finalPrice", "viewCount"];

export default function AuctionPage() {
  const { id } = useParams();
  const { user, refresh } = useAuth();
  const qc = useQueryClient();
  const q = useQuery({ queryKey: ["auction", id], queryFn: () => api(`/api/auctions/${id}`) });
  const bids = useQuery({ queryKey: ["bids", id], queryFn: () => api(`/api/auctions/${id}/bids?limit=100`) });

  useTopic(`/topic/auctions/${id}`, (pub) => {
    qc.setQueryData(["auction", id], (old) => {
      if (!old) return old;
      const next = { ...old };
      PUBLIC_FIELDS.forEach((k) => { next[k] = pub[k]; });
      const mine = user && pub.leaderId === user.id;
      next.leaderName = mine ? "You" : pub.leaderName;
      if (!mine) next.myMaxBid = null;
      if (old.myStatus) next.myStatus = pub.status !== "ACTIVE" ? (user && pub.winnerId === user.id ? "WON" : "LOST") : mine ? "LEADING" : "OUTBID";
      if (old.status === "ACTIVE" && pub.status !== "ACTIVE") refresh();
      return next;
    });
  });
  useTopic(`/topic/auctions/${id}/bids`, (b) => {
    const mine = user && b.bidderId === user.id;
    qc.setQueryData(["bids", id], (old = []) => [{ ...b, bidderName: mine ? "You" : b.bidderName }, ...old.filter((x) => x.id !== b.id)]);
  });

  if (q.isLoading) return <PageLoader />;
  if (q.error) return <Container className="py-20"><Empty icon={Gavel} title="This lot isn't available">{q.error.message}</Empty></Container>;
  const a = q.data;
  const isSeller = user?.id === a.seller?.id;

  return (
    <Container className="pt-6">
      <Link to="/explore" className="inline-flex items-center gap-1 text-sm text-mist hover:text-paper"><ChevronLeft className="size-4" />All lots</Link>
      <div className="mt-4 grid lg:grid-cols-[1.25fr_1fr] gap-8 xl:gap-12 items-start">
        <div className="min-w-0">
          <Gallery images={a.imageUrls} title={a.title} />
          <div className="mt-8">
            <div className="flex flex-wrap items-center gap-2 text-sm text-mist">
              <Link to={`/explore?category=${a.category}`} className="chip bg-plush text-paper hover:bg-seam">{a.categoryLabel}</Link>
              <span className="chip border border-seam">{conditionLabel[a.condition]}</span>
              {a.tags?.map((t) => <Link key={t} to={`/explore?q=${encodeURIComponent(t)}`} className="chip text-haze hover:text-paper">#{t}</Link>)}
            </div>
            <h1 className="mt-4 text-3xl sm:text-[2.6rem] font-semibold leading-[1.05]">{a.title}</h1>
            <Link to={`/users/${a.seller.id}`} className="mt-5 flex items-center gap-3 w-fit group">
              <Avatar user={a.seller} size="size-10" />
              <span>
                <span className="block font-medium group-hover:text-brass">{a.seller.displayName}</span>
                <Stars value={a.seller.ratingAvg} count={a.seller.ratingCount} />
              </span>
            </Link>
          </div>
          <DetailTabs a={a} bids={bids.data ?? []} />
        </div>

        <div id="bid-panel" className="lg:sticky lg:top-24 space-y-5 scroll-mt-20">
          <BidPanel a={a} isSeller={isSeller} />
          <EstimateCard id={a.id} current={a.currentPrice} />
          {user && !isSeller && a.status === "ACTIVE" && <AgentPanel a={a} />}
        </div>
      </div>
      {a.status === "ACTIVE" && !isSeller && (
        <div className="lg:hidden h-20" aria-hidden />
      )}
      {a.status === "ACTIVE" && !isSeller && (
        <div className="lg:hidden fixed inset-x-0 bottom-0 z-30 bg-ink/90 backdrop-blur-md border-t border-seam px-4 pt-3 flex items-center gap-3"
          style={{ paddingBottom: "max(0.75rem, env(safe-area-inset-bottom))" }}>
          <div className="flex-1 min-w-0">
            <Odometer value={inr(a.currentPrice)} className="board text-brass text-3xl" />
            <div className="text-xs text-mist mt-1 flex items-center gap-1"><Countdown end={a.endTime} /> left, {a.bidCount} bids</div>
          </div>
          <Button onClick={() => document.getElementById("bid-panel")?.scrollIntoView({ behavior: "smooth", block: "start" })}>
            <Gavel className="size-4" />{a.myStatus === "LEADING" ? "You're winning" : `Bid ${inr(a.minNextBid)}`}
          </Button>
        </div>
      )}
    </Container>
  );
}

function Gallery({ images, title }) {
  const [i, setI] = useState(0);
  const list = images?.length ? images : [null];
  return (
    <div>
      <div className="relative aspect-[4/3] rounded-3xl overflow-hidden bg-plush">
        {list[i] ? <img src={list[i]} alt={title} className="size-full object-cover" /> : <div className="size-full grid place-items-center"><Gavel className="size-16 text-haze" /></div>}
      </div>
      {list.length > 1 && (
        <div className="mt-3 flex gap-2">
          {list.map((src, k) => (
            <button key={k} onClick={() => setI(k)} className={clsx("size-20 rounded-xl overflow-hidden border-2", k === i ? "border-brass" : "border-transparent opacity-70 hover:opacity-100")}>
              <img src={src} alt="" className="size-full object-cover" />
            </button>
          ))}
        </div>
      )}
    </div>
  );
}

/** Rings the clock and says so when a late bid pushes the deadline back. */
function useExtensionRing(count) {
  const prev = useRef(count);
  const [ring, setRing] = useState(0);
  useEffect(() => {
    if (count > prev.current) {
      setRing((r) => r + 1);
      toast("Late bid: the clock got 2 more minutes", { icon: <Timer className="size-4 text-brass" /> });
    }
    prev.current = count;
  }, [count]);
  return ring;
}

function BidPanel({ a, isSeller }) {
  const { user, refresh } = useAuth();
  const qc = useQueryClient();
  const nav = useNavigate();
  const [amount, setAmount] = useState("");
  const [proxy, setProxy] = useState(false);
  const [max, setMax] = useState("");
  const [confirmBuy, setConfirmBuy] = useState(false);
  const active = a.status === "ACTIVE";
  const min = Number(a.minNextBid ?? 0);
  const ring = useExtensionRing(a.extensionCount);
  const watchingNow = usePresence(a.id);

  useEffect(() => { if (min) setAmount((cur) => (!cur || Number(cur) < min ? String(min) : cur)); }, [min]);

  const done = (res) => {
    qc.setQueryData(["auction", a.id], res.auction);
    qc.invalidateQueries({ queryKey: ["bids", a.id] });
    refresh();
    (res.leading ? toast.success : toast.warning)(res.message);
    setMax("");
  };
  const bid = useMutation({
    mutationFn: () => post(`/api/auctions/${a.id}/bids`, { amount: Number(amount), maxAmount: proxy && max ? Number(max) : undefined }),
    onSuccess: done,
    onError: (e) => { toast.error(e.message); qc.invalidateQueries({ queryKey: ["auction", a.id] }); },
  });
  const raise = useMutation({
    mutationFn: () => post(`/api/auctions/${a.id}/bids`, { amount: min, maxAmount: Number(max) }),
    onSuccess: done,
    onError: (e) => toast.error(e.message),
  });
  const buy = useMutation({ mutationFn: () => post(`/api/auctions/${a.id}/buy-now`), onSuccess: (r) => { setConfirmBuy(false); done(r); }, onError: (e) => toast.error(e.message) });
  const watch = useMutation({
    mutationFn: () => (a.watching ? del(`/api/auctions/${a.id}/watch`) : post(`/api/auctions/${a.id}/watch`)),
    onSuccess: (res) => qc.setQueryData(["auction", a.id], (old) => ({ ...old, watching: res.watching, watchCount: res.watchCount })),
  });
  const cancel = useMutation({ mutationFn: () => del(`/api/auctions/${a.id}`), onSuccess: (r) => { qc.setQueryData(["auction", a.id], r); toast.success("Listing cancelled"); }, onError: (e) => toast.error(e.message) });

  const quick = useMemo(() => {
    if (!min) return [];
    const step = Number(a.minNextBid) - Number(a.currentPrice) || 10;
    return [min, min + step * 4, Math.round((min * 1.1) / 10) * 10];
  }, [min, a.minNextBid, a.currentPrice]);

  return (
    <div className="panel p-5 sm:p-6 bg-velvet">
      <div className="flex items-center justify-between gap-3">
        <StatusChip status={a.myStatus ?? a.status} />
        <span className="flex items-center gap-3 text-[13px] text-haze">
          {watchingNow > 0 && <span className="flex items-center gap-1 text-paper" title="People on this page right now"><Users className="size-3.5 text-win" />{watchingNow} here now</span>}
          <span className="flex items-center gap-1"><Eye className="size-3.5" />{a.viewCount}</span>
          <span className="flex items-center gap-1"><Heart className="size-3.5" />{a.watchCount}</span>
        </span>
      </div>

      <div className="mt-4">
        <div className="text-[13px] text-mist">{active ? (a.bidCount ? "Current bid" : "Opening bid") : a.status === "SOLD" ? "Sold for" : "Final price"}</div>
        <Odometer value={inr(a.finalPrice ?? a.currentPrice)} className="board text-brass text-6xl sm:text-[4.25rem] mt-1" />
        <div className="mt-2 flex flex-wrap gap-x-4 gap-y-1 text-sm text-mist">
          <span>{a.bidCount} bid{a.bidCount === 1 ? "" : "s"}</span>
          {a.leaderName && <span>Leading: <span className={a.leaderName === "You" ? "text-win font-medium" : "text-paper"}>{a.leaderName}</span></span>}
          {a.hasReserve && <span className={a.reserveMet ? "text-win" : "text-brass"}>{a.reserveMet ? "Reserve met" : "Reserve not met"}</span>}
        </div>
      </div>

      {active ? (
        <div className="mt-5">
          <div key={ring} className={clsx("w-fit", ring > 0 && "extend-ring")}><Countdown end={a.endTime} big /></div>
          <p className="mt-2 text-[13px] text-haze flex items-center gap-1.5">
            <Timer className="size-3.5" />Ends {dateTime(a.endTime)}{a.extensionCount > 0 && <span className="text-brass">, extended {a.extensionCount}× by late bids</span>}
          </p>
        </div>
      ) : (
        <p className="mt-5 text-sm text-mist">{a.status === "SOLD" ? `Won by ${a.winnerName ?? "a bidder"} ${ago(a.endTime)}.` : `Ended ${ago(a.endTime)}.`}</p>
      )}
      {a.bidCount > 0 && (
        <Link to={`/auctions/${a.id}/replay`} className="mt-3 inline-flex items-center gap-1.5 text-sm link">
          <History className="size-4" />Replay every bid
        </Link>
      )}

      {a.myStatus === "LEADING" && a.myMaxBid && (
        <div className="mt-4 rounded-xl bg-win/10 border border-win/30 px-3.5 py-2.5 text-sm text-win flex gap-2">
          <ShieldCheck className="size-4 mt-0.5 shrink-0" />You're winning. We'll bid for you automatically up to your maximum of {inr(a.myMaxBid)}.
        </div>
      )}
      {a.myStatus === "OUTBID" && active && (
        <div className="mt-4 rounded-xl bg-live/10 border border-live/30 px-3.5 py-2.5 text-sm text-live">Someone outbid you. Bid {inr(a.minNextBid)} or more to get back in.</div>
      )}

      {active && !isSeller && user && a.myStatus === "LEADING" && (
        <form className="mt-5" onSubmit={(e) => { e.preventDefault(); raise.mutate(); }}>
          <label className="label" htmlFor="raise-max">Raise your secret maximum</label>
          <div className="flex gap-2">
            <div className="relative flex-1">
              <span className="absolute left-3.5 top-1/2 -translate-y-1/2 text-mist">₹</span>
              <input id="raise-max" className="field pl-8 num" inputMode="numeric" placeholder={a.myMaxBid ? `More than ${inr(a.myMaxBid)}` : "New maximum"}
                value={max} onChange={(e) => setMax(e.target.value.replace(/[^\d]/g, ""))} />
            </div>
            <Button type="submit" variant="soft" loading={raise.isPending} disabled={!max}>Raise</Button>
          </div>
          <p className="mt-3 text-[13px] text-haze">Available to bid: <span className="text-mist num">{inr(user.available)}</span>. <Link to="/wallet" className="link">Top up</Link></p>
        </form>
      )}

      {active && !isSeller && a.myStatus !== "LEADING" && (
        user ? (
          <form className="mt-5" onSubmit={(e) => { e.preventDefault(); bid.mutate(); }}>
            <label className="label" htmlFor="bid-amount">Your bid (minimum {inr(min)})</label>
            <div className="relative">
              <span className="absolute left-3.5 top-1/2 -translate-y-1/2 text-mist">₹</span>
              <input id="bid-amount" className="field pl-8 h-12 text-lg num font-semibold" inputMode="numeric" value={amount}
                onChange={(e) => setAmount(e.target.value.replace(/[^\d]/g, ""))} />
            </div>
            <div className="flex gap-2 mt-2">
              {quick.map((v) => (
                <button type="button" key={v} onClick={() => setAmount(String(v))} className="chip border border-seam text-mist hover:text-paper hover:border-brass/60 num">{inr(v)}</button>
              ))}
            </div>
            <label className="mt-4 flex items-center gap-2.5 text-sm cursor-pointer select-none">
              <input type="checkbox" checked={proxy} onChange={(e) => setProxy(e.target.checked)} className="accent-[#e9b949] size-4" />
              Bid automatically up to a secret maximum
            </label>
            <AnimatePresence>
              {proxy && (
                <motion.div initial={{ height: 0, opacity: 0 }} animate={{ height: "auto", opacity: 1 }} exit={{ height: 0, opacity: 0 }} className="overflow-hidden">
                  <div className="relative mt-2.5">
                    <span className="absolute left-3.5 top-1/2 -translate-y-1/2 text-mist">₹</span>
                    <input className="field pl-8 num" inputMode="numeric" placeholder="Your maximum" value={max} onChange={(e) => setMax(e.target.value.replace(/[^\d]/g, ""))} aria-label="Maximum bid" />
                  </div>
                  <p className="text-[13px] text-haze mt-1.5">Other bidders never see it. You only pay one increment above the runner-up.</p>
                </motion.div>
              )}
            </AnimatePresence>
            <Button type="submit" size="lg" className="w-full mt-4" loading={bid.isPending} disabled={!amount || Number(amount) < min}>
              <Gavel className="size-4" />Place bid of {inr(amount || 0)}
            </Button>
            {a.buyNowPrice && (
              <Button type="button" variant="ghost" size="lg" className="w-full mt-2" onClick={() => setConfirmBuy(true)}>
                <Zap className="size-4 text-brass" />Buy it now for {inr(a.buyNowPrice)}
              </Button>
            )}
            <p className="mt-3 text-[13px] text-haze">Available to bid: <span className="text-mist num">{inr(user.available)}</span>. <Link to="/wallet" className="link">Top up</Link></p>
          </form>
        ) : (
          <Button size="lg" className="w-full mt-5" onClick={() => nav(`/login?next=/auctions/${a.id}`)}>Log in to bid</Button>
        )
      )}

      {isSeller && (
        <div className="mt-5 rounded-xl bg-plush/60 p-4 text-sm">
          <p className="text-mist">This is your listing.{a.moderationNote && <span className="block mt-1 text-sky">Review note: {a.moderationNote}</span>}</p>
          {(active || a.status === "PENDING_REVIEW") && a.bidCount === 0 && (
            <div className="flex gap-2 mt-3">
              <Link to={`/auctions/${a.id}/edit`}><Button size="sm" variant="soft"><Pencil className="size-3.5" />Edit</Button></Link>
              <Button size="sm" variant="ghost" loading={cancel.isPending} onClick={() => confirm("Cancel this listing?") && cancel.mutate()}>Cancel listing</Button>
            </div>
          )}
        </div>
      )}

      {user && !isSeller && (
        <button onClick={() => watch.mutate()} className="mt-4 w-full flex items-center justify-center gap-2 text-sm text-mist hover:text-paper py-1">
          <Heart className={clsx("size-4", a.watching && "fill-live text-live")} />{a.watching ? "Watching" : "Add to watchlist"}
        </button>
      )}

      <Modal open={confirmBuy} onClose={() => setConfirmBuy(false)} title="Buy it now?">
        <p className="text-mist">You'll win <span className="text-paper">{a.title}</span> immediately for <span className="price">{inr(a.buyNowPrice)}</span>. The amount is held in escrow until you confirm delivery.</p>
        <div className="flex justify-end gap-2 mt-6">
          <Button variant="ghost" onClick={() => setConfirmBuy(false)}>Not now</Button>
          <Button loading={buy.isPending} onClick={() => buy.mutate()}>Buy for {inr(a.buyNowPrice)}</Button>
        </div>
      </Modal>
    </div>
  );
}

function DetailTabs({ a, bids }) {
  const [tab, setTab] = useState("about");
  const chart = useMemo(() => [...bids].reverse().map((b) => ({ t: new Date(b.createdAt).getTime(), amount: Number(b.amount) })), [bids]);
  return (
    <div className="mt-10">
      <Tabs value={tab} onChange={setTab} tabs={[
        { value: "about", label: "About this item" },
        { value: "bids", label: "Bid history", count: bids.length },
        { value: "chart", label: "Price chart" },
      ]} />
      <div className="pt-6">
        {tab === "about" && <p className="text-[16px] leading-relaxed text-paper/90 whitespace-pre-line max-w-[68ch]">{a.description}</p>}
        {tab === "bids" && (bids.length === 0 ? <p className="text-mist">No bids yet. Be the first.</p> : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead><tr className="text-left text-haze text-[13px]">
                <th className="font-medium pb-2">Bidder</th><th className="font-medium pb-2">Amount</th><th className="font-medium pb-2">Type</th>
                <th className="font-medium pb-2">When</th><th className="font-medium pb-2" title="Lamport logical timestamp and the node that accepted the bid">Order</th>
              </tr></thead>
              <tbody>
                {bids.map((b, i) => (
                  <tr key={b.id} className="border-t border-seam/60">
                    <td className={clsx("py-2.5", b.bidderName === "You" && "text-win font-medium")}>{b.bidderName}</td>
                    <td className={clsx("py-2.5 num font-semibold", i === 0 ? "text-brass" : "text-paper")}>{inr(b.amount)}</td>
                    <td className="py-2.5 text-mist">{{ MANUAL: "Bid", AUTO: "Proxy", AGENT: "AI agent", BUY_NOW: "Buy now" }[b.kind]}</td>
                    <td className="py-2.5 text-mist" title={dateTime(b.createdAt)}>{ago(b.createdAt)}</td>
                    <td className="py-2.5 text-haze num text-[13px]">L{b.lamport} on node {b.nodeId}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ))}
        {tab === "chart" && (chart.length < 2 ? <p className="text-mist">The chart appears after a couple of bids.</p> : (
          <div className="h-72">
            <ResponsiveContainer>
              <AreaChart data={chart} margin={{ left: 8, right: 8, top: 8 }}>
                <defs><linearGradient id="g" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stopColor="#e9b949" stopOpacity={.35} /><stop offset="1" stopColor="#e9b949" stopOpacity={0} /></linearGradient></defs>
                <CartesianGrid stroke="#3a2f5c" strokeDasharray="3 6" vertical={false} />
                <XAxis dataKey="t" type="number" domain={["dataMin", "dataMax"]} tickFormatter={(t) => new Date(t).toLocaleDateString("en-IN", { day: "numeric", month: "short" })} stroke="#7d7399" fontSize={12} tickLine={false} axisLine={false} />
                <YAxis tickFormatter={(v) => inr(v)} stroke="#7d7399" fontSize={12} width={84} tickLine={false} axisLine={false} />
                <Tooltip contentStyle={{ background: "#1c1530", border: "1px solid #3a2f5c", borderRadius: 12 }} labelFormatter={(t) => dateTime(t)} formatter={(v) => [inr(v), "Bid"]} />
                <Area type="stepAfter" dataKey="amount" stroke="#e9b949" strokeWidth={2} fill="url(#g)" />
              </AreaChart>
            </ResponsiveContainer>
          </div>
        ))}
      </div>
    </div>
  );
}

function EstimateCard({ id, current }) {
  const q = useQuery({ queryKey: ["estimate", id], queryFn: () => api(`/api/ai/estimate/${id}`), staleTime: 5 * 60_000 });
  const e = q.data;
  const pos = e?.low && e?.high ? Math.min(100, Math.max(0, ((Number(current) - e.low) / (e.high - e.low)) * 100)) : null;
  return (
    <div className="panel p-5">
      <div className="flex items-center justify-between">
        <h3 className="font-semibold flex items-center gap-2"><Sparkles className="size-4 text-brass" />AI price estimate</h3>
        {e && <span className="text-xs text-haze">{e.source === "gemini" ? "Gemini" : "From sales data"}</span>}
      </div>
      {q.isLoading && <div className="flex items-center gap-2 text-sm text-mist mt-4"><Spinner className="size-4" />Checking comparable sales…</div>}
      {e && (e.low ? (
        <>
          <div className="mt-3 flex items-baseline gap-2">
            <span className="font-display num text-2xl font-semibold">{inr(e.low)}</span><span className="text-haze">to</span>
            <span className="font-display num text-2xl font-semibold">{inr(e.high)}</span>
          </div>
          {pos != null && (
            <div className="mt-3">
              <div className="relative h-2 rounded-full bg-gradient-to-r from-win/40 via-brass/50 to-live/40">
                <span className="absolute -top-1 size-4 rounded-full bg-paper border-2 border-ink shadow" style={{ left: `calc(${pos}% - 8px)` }} title="Current bid" aria-label="Current bid position" />
              </div>
              <p className="text-[13px] text-mist mt-2">
                {Number(current) < e.low ? "The current bid is below the expected range." : Number(current) > e.high ? "The current bid is already above the expected range." : "The current bid is inside the expected range."}
              </p>
            </div>
          )}
          <p className="text-sm text-mist mt-3 leading-relaxed">{e.rationale}</p>
          {e.comparables?.length > 0 && (
            <div className="mt-4">
              <div className="text-[13px] text-haze mb-2">Recently sold here</div>
              <div className="space-y-1.5">
                {e.comparables.slice(0, 3).map((c) => (
                  <Link key={c.id} to={`/auctions/${c.id}`} className="flex items-center justify-between gap-3 text-sm hover:text-brass">
                    <span className="truncate text-mist">{c.title}</span><span className="num shrink-0">{inr(c.finalPrice)}</span>
                  </Link>
                ))}
              </div>
            </div>
          )}
        </>
      ) : <p className="text-sm text-mist mt-3">{e.rationale}</p>)}
    </div>
  );
}

const STRATEGIES = [
  "Wait until the last 3 minutes, then bid the minimum each time I'm outbid.",
  "Stay in the lead from now on, raising by the minimum increment.",
  "Only bid if the price is still below the AI estimate; stop otherwise.",
];

function AgentPanel({ a }) {
  const qc = useQueryClient();
  const { data: agent, isLoading } = useQuery({
    queryKey: ["agent", a.id],
    queryFn: () => api(`/api/agents/auction/${a.id}`),
    refetchInterval: (q) => (q.state.data?.status === "ACTIVE" ? 8000 : false),
  });
  const [budget, setBudget] = useState("");
  const [strategy, setStrategy] = useState(STRATEGIES[0]);
  const [open, setOpen] = useState(false);
  const create = useMutation({
    mutationFn: () => post(`/api/agents/auction/${a.id}`, { maxBudget: Number(budget), strategy }),
    onSuccess: (r) => { qc.setQueryData(["agent", a.id], r); setOpen(false); toast.success("Your bidding agent is on the job"); },
    onError: (e) => toast.error(e.message),
  });
  const control = useMutation({
    mutationFn: (action) => post(`/api/agents/${agent.id}/${action}`),
    onSuccess: (r) => qc.setQueryData(["agent", a.id], r),
    onError: (e) => toast.error(e.message),
  });
  if (isLoading) return null;
  const running = agent && (agent.status === "ACTIVE" || agent.status === "PAUSED");

  return (
    <div className="panel p-5 relative overflow-hidden">
      <div className="absolute -right-10 -top-10 size-32 rounded-full bg-sky/10 blur-2xl" aria-hidden />
      <div className="relative flex items-center justify-between gap-3">
        <h3 className="font-semibold flex items-center gap-2"><Bot className="size-4 text-sky" />AI bidding agent</h3>
        {agent && <span className={clsx("chip", agent.status === "ACTIVE" ? "bg-sky/15 text-sky" : "bg-plush text-mist")}>{agent.status.toLowerCase()}</span>}
      </div>
      {!running ? (
        <>
          <p className="relative text-sm text-mist mt-2">Tell it your budget and how to play. It watches the auction and bids for you, never going over budget.</p>
          {!open ? <Button variant="soft" className="mt-4 w-full" onClick={() => { setBudget(String(Math.round(Number(a.minNextBid ?? a.currentPrice) * 1.3))); setOpen(true); }}>Set up an agent</Button> : (
            <form className="mt-4 space-y-3" onSubmit={(e) => { e.preventDefault(); create.mutate(); }}>
              <div>
                <label className="label" htmlFor="agent-budget">Budget, the most it may spend</label>
                <input id="agent-budget" className="field num" inputMode="numeric" value={budget} onChange={(e) => setBudget(e.target.value.replace(/\D/g, ""))} />
              </div>
              <div>
                <label className="label" htmlFor="agent-strategy">Strategy, in your words</label>
                <textarea id="agent-strategy" rows={3} className="field resize-none" value={strategy} onChange={(e) => setStrategy(e.target.value)} />
                <div className="flex flex-wrap gap-1.5 mt-2">
                  {["Snipe late", "Stay ahead", "Value only"].map((l, i) => (
                    <button type="button" key={l} onClick={() => setStrategy(STRATEGIES[i])} className="chip border border-seam text-mist hover:text-paper">{l}</button>
                  ))}
                </div>
              </div>
              <div className="flex gap-2">
                <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
                <Button type="submit" className="flex-1" loading={create.isPending} disabled={!budget}>Start agent</Button>
              </div>
            </form>
          )}
          {agent && <AgentLog log={agent.log} />}
        </>
      ) : (
        <>
          <div className="relative mt-3 text-sm">
            <div className="flex justify-between"><span className="text-mist">Budget</span><span className="num font-semibold">{inr(agent.maxBudget)}</span></div>
            <p className="text-mist mt-2 italic">“{agent.strategy}”</p>
          </div>
          <div className="relative flex gap-2 mt-4">
            {agent.status === "ACTIVE"
              ? <Button size="sm" variant="soft" onClick={() => control.mutate("pause")}><Pause className="size-3.5" />Pause</Button>
              : <Button size="sm" variant="soft" onClick={() => control.mutate("resume")}><Play className="size-3.5" />Resume</Button>}
            <Button size="sm" variant="ghost" onClick={() => control.mutate("stop")}><Square className="size-3.5" />Stop</Button>
          </div>
          <AgentLog log={agent.log} />
        </>
      )}
    </div>
  );
}

function AgentLog({ log }) {
  if (!log?.length) return null;
  return (
    <div className="relative mt-4 border-t border-seam pt-3 space-y-2.5 max-h-64 overflow-y-auto">
      {log.slice(0, 12).map((l, i) => (
        <div key={i} className="text-[13px]">
          <div className="flex justify-between gap-2">
            <span className={clsx("font-medium", l.action === "BID" ? "text-brass" : l.action.includes("REJECT") ? "text-live" : "text-paper")}>
              {{ BID: `Bid ${inr(l.amount)}`, WAIT: "Waiting", CREATED: "Started", BID_REJECTED: "Bid rejected" }[l.action] ?? l.action.toLowerCase()}
            </span>
            <span className="text-haze shrink-0">{ago(l.createdAt)}</span>
          </div>
          <p className="text-mist leading-snug">{l.reasoning}{l.provider === "gemini" && <span className="text-sky"> (Gemini)</span>}</p>
        </div>
      ))}
    </div>
  );
}
