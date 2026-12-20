import clsx from "clsx";
import { ChevronLeft, Pause, Play, RotateCcw } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { Area, AreaChart, ReferenceDot, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { api } from "../lib/api";
import { dateTime, inr } from "../lib/format";
import { Container } from "../components/Layout";
import { Odometer } from "../components/Odometer";
import { Button, Empty, PageLoader } from "../components/ui";

const SPEEDS = [1, 4, 16];
const KIND = { AUTO: "proxy bid", AGENT: "AI agent", BUY_NOW: "bought it now", MANUAL: "bid" };

/** Plays an auction back bid by bid: price, leader and who was bidding at every step. */
export default function Replay() {
  const { id } = useParams();
  const q = useQuery({ queryKey: ["replay", id], queryFn: () => api(`/api/auctions/${id}/replay`) });
  const bids = q.data?.bids ?? [];
  const [step, setStep] = useState(0);
  const [playing, setPlaying] = useState(false);
  const [speed, setSpeed] = useState(1);

  useEffect(() => { if (bids.length) { setStep(0); setPlaying(true); } }, [bids.length]);
  useEffect(() => {
    if (!playing) return undefined;
    if (step >= bids.length) { setPlaying(false); return undefined; }
    const t = setTimeout(() => setStep((s) => s + 1), 700 / speed);
    return () => clearTimeout(t);
  }, [playing, step, speed, bids.length]);

  const series = useMemo(() => bids.map((b, i) => ({ i: i + 1, price: Number(b.amount), name: b.bidderName })), [bids]);
  if (q.isLoading) return <PageLoader />;
  if (q.error) return <Container className="py-20"><Empty title="This replay isn't available">{q.error.message}</Empty></Container>;
  const a = q.data.auction;
  if (!bids.length) return <Container className="py-20"><Empty title="Nothing to replay yet">This lot has no bids. Come back once the bidding starts.</Empty></Container>;

  const current = step > 0 ? bids[step - 1] : null;
  const price = current ? current.amount : a.startingPrice;
  const shown = series.slice(0, Math.max(step, 1));
  const bidders = new Set(bids.slice(0, step).map((b) => b.bidderId)).size;
  const recent = bids.slice(Math.max(0, step - 8), step).reverse();
  const done = step >= bids.length;

  return (
    <Container className="pt-6 pb-10">
      <Link to={`/auctions/${a.id}`} className="inline-flex items-center gap-1 text-sm text-mist hover:text-paper"><ChevronLeft className="size-4" />Back to the lot</Link>
      <div className="mt-5 grid lg:grid-cols-[1fr_22rem] gap-8 items-start">
        <div className="min-w-0">
          <div className="flex items-center gap-4">
            {a.imageUrls?.[0] && <img src={a.imageUrls[0]} alt="" className="size-16 rounded-2xl object-cover" />}
            <div className="min-w-0">
              <h1 className="text-2xl sm:text-3xl font-semibold leading-tight truncate">{a.title}</h1>
              <p className="text-sm text-mist">Replaying {bids.length} bids in the order the cluster accepted them</p>
            </div>
          </div>

          <div className="mt-8 flex flex-wrap items-end justify-between gap-6">
            <div>
              <div className="text-[13px] text-mist">{done ? (a.status === "SOLD" ? "Hammer price" : "Final bid") : `After bid ${step} of ${bids.length}`}</div>
              <Odometer value={inr(price)} className="board text-brass text-6xl sm:text-7xl mt-1" />
            </div>
            <dl className="flex gap-8 text-sm">
              <div><dt className="text-haze text-[13px]">Leading</dt><dd className="font-medium">{current?.bidderName ?? "nobody yet"}</dd></div>
              <div><dt className="text-haze text-[13px]">Bidders so far</dt><dd className="num">{bidders}</dd></div>
              <div><dt className="text-haze text-[13px]">Served by</dt><dd className="num">{current ? `node ${current.nodeId}` : "–"}</dd></div>
            </dl>
          </div>

          <div className="mt-6 h-72 panel p-3">
            <ResponsiveContainer width="100%" height="100%">
              <AreaChart data={shown} margin={{ top: 10, right: 12, bottom: 0, left: 0 }}>
                <defs>
                  <linearGradient id="replayFill" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" stopColor="#e9b949" stopOpacity={0.35} />
                    <stop offset="100%" stopColor="#e9b949" stopOpacity={0} />
                  </linearGradient>
                </defs>
                <XAxis dataKey="i" type="number" domain={[1, Math.max(bids.length, 2)]} tick={{ fill: "#7d7399", fontSize: 12 }} tickLine={false} axisLine={{ stroke: "#3a2f5c" }} />
                <YAxis domain={["dataMin", Number(bids[bids.length - 1].amount)]} tickFormatter={(v) => inr(v)} width={84} tick={{ fill: "#7d7399", fontSize: 12 }} tickLine={false} axisLine={false} />
                <Tooltip contentStyle={{ background: "#1c1530", border: "1px solid #3a2f5c", borderRadius: 12 }} labelFormatter={(i) => `Bid ${i}`}
                  formatter={(v, _, p) => [inr(v), p.payload.name]} />
                <Area type="stepAfter" dataKey="price" stroke="#e9b949" strokeWidth={2} fill="url(#replayFill)" isAnimationActive={false} />
                {current && <ReferenceDot x={step} y={Number(current.amount)} r={5} fill="#e9b949" stroke="#140f24" strokeWidth={2} />}
              </AreaChart>
            </ResponsiveContainer>
          </div>

          <div className="mt-4 flex flex-wrap items-center gap-3">
            {done
              ? <Button onClick={() => { setStep(0); setPlaying(true); }}><RotateCcw className="size-4" />Play again</Button>
              : <Button onClick={() => setPlaying((p) => !p)}>{playing ? <><Pause className="size-4" />Pause</> : <><Play className="size-4" />Play</>}</Button>}
            <div className="flex rounded-xl border border-seam overflow-hidden" role="group" aria-label="Playback speed">
              {SPEEDS.map((s) => (
                <button key={s} onClick={() => setSpeed(s)} aria-pressed={speed === s}
                  className={clsx("px-3 h-10 text-sm num", speed === s ? "bg-plush text-paper" : "text-haze hover:text-paper")}>{s}×</button>
              ))}
            </div>
            <input type="range" min={0} max={bids.length} value={step} onChange={(e) => { setPlaying(false); setStep(Number(e.target.value)); }}
              className="flex-1 min-w-40 accent-[#e9b949]" aria-label="Scrub through the bids" />
          </div>
        </div>

        <aside className="panel p-5 lg:sticky lg:top-24">
          <h2 className="font-semibold">Bid by bid</h2>
          <ol className="mt-3 space-y-2.5 min-h-[18rem]">
            {recent.map((b, k) => (
              <li key={b.id} className={clsx("text-sm grid grid-cols-[1fr_auto] gap-x-3", k === 0 ? "text-paper" : "text-haze")}>
                <span className="truncate">{b.bidderName} <span className="text-[13px] text-haze">{KIND[b.kind] ?? "bid"}</span></span>
                <span className={clsx("num", k === 0 && "text-brass font-semibold")}>{inr(b.amount)}</span>
                <span className="col-span-2 text-[12px] text-haze">{dateTime(b.createdAt)}, node {b.nodeId}{b.fenceToken > 0 && `, fence ${b.fenceToken}`}, Lamport {b.lamport}</span>
              </li>
            ))}
            {!recent.length && <li className="text-sm text-mist">Press play to start from the opening bid of {inr(a.startingPrice)}.</li>}
          </ol>
          <p className="mt-4 text-[13px] text-haze border-t border-seam pt-3">Each bid carries the fencing token of the lock it was placed under. Tokens only go up, which is why this order is exact even though three servers took the bids.</p>
        </aside>
      </div>
    </Container>
  );
}
