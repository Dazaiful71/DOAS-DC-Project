import { Bot, Gavel, Heart, Store, Trophy } from "lucide-react";
import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { api } from "../lib/api";
import { useAuth } from "../lib/auth";
import { ago, inr } from "../lib/format";
import { Container } from "../components/Layout";
import { CardGrid, CardSkeleton } from "../components/AuctionCard";
import { Button, Empty, Tabs } from "../components/ui";

export default function Dashboard() {
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();
  const tab = params.get("tab") ?? "bids";
  const bids = useQuery({ queryKey: ["my-bids"], queryFn: () => api("/api/me/bids") });
  const selling = useQuery({ queryKey: ["my-selling"], queryFn: () => api("/api/me/selling") });
  const won = useQuery({ queryKey: ["my-won"], queryFn: () => api("/api/me/won") });
  const watch = useQuery({ queryKey: ["my-watch"], queryFn: () => api("/api/me/watchlist") });
  const agents = useQuery({ queryKey: ["my-agents"], queryFn: () => api("/api/agents") });

  const winning = (bids.data ?? []).filter((a) => a.myStatus === "LEADING").length;
  const outbid = (bids.data ?? []).filter((a) => a.myStatus === "OUTBID").length;

  return (
    <Container className="pt-10">
      <div className="flex flex-wrap items-end justify-between gap-6">
        <div>
          <h1 className="text-4xl sm:text-5xl font-bold">Hi, {user.displayName.split(" ")[0]}</h1>
          <p className="text-mist mt-2">
            {winning > 0 ? `You're winning ${winning} auction${winning > 1 ? "s" : ""}` : "You're not winning anything right now"}
            {outbid > 0 && <span className="text-live">, and you've been outbid on {outbid}</span>}.
          </p>
        </div>
        <div className="flex gap-3">
          <div className="panel px-5 py-3"><div className="text-[13px] text-mist">Available</div><div className="price text-2xl">{inr(user.available)}</div></div>
          <div className="panel px-5 py-3"><div className="text-[13px] text-mist">Held by your bids</div><div className="font-display num text-2xl font-semibold">{inr(user.held)}</div></div>
        </div>
      </div>

      <Tabs className="mt-10" value={tab} onChange={(t) => setParams({ tab: t })} tabs={[
        { value: "bids", label: "Bidding", icon: Gavel, count: bids.data?.filter((a) => a.status === "ACTIVE").length },
        { value: "watch", label: "Watchlist", icon: Heart, count: watch.data?.length },
        { value: "won", label: "Won", icon: Trophy, count: won.data?.length },
        { value: "selling", label: "Selling", icon: Store, count: selling.data?.length },
        { value: "agents", label: "AI agents", icon: Bot, count: agents.data?.length },
      ]} />
      <div className="pt-8">
        {tab === "bids" && <List q={bids} empty={<Empty icon={Gavel} title="No bids yet" action={<Link to="/explore"><Button>Find something to bid on</Button></Link>}>Lots you bid on appear here with live winning or outbid status.</Empty>} />}
        {tab === "watch" && <List q={watch} empty={<Empty icon={Heart} title="Nothing watched">Tap the heart on any lot to keep an eye on it.</Empty>} />}
        {tab === "won" && <List q={won} empty={<Empty icon={Trophy} title="No wins yet">Your wins will show up here. Their orders live under Orders.</Empty>} />}
        {tab === "selling" && <List q={selling} empty={<Empty icon={Store} title="You're not selling anything" action={<Link to="/sell"><Button>List an item</Button></Link>}>It takes a minute with the AI listing assistant.</Empty>} />}
        {tab === "agents" && <Agents q={agents} />}
      </div>
    </Container>
  );
}

function List({ q, empty }) {
  if (q.isLoading) return <CardSkeleton n={4} />;
  if (!q.data?.length) return empty;
  return <CardGrid items={q.data} />;
}

function Agents({ q }) {
  if (q.isLoading) return <CardSkeleton n={2} />;
  if (!q.data?.length) return <Empty icon={Bot} title="No agents yet">Open any live lot and set up an AI bidding agent with a budget and a strategy in plain words.</Empty>;
  return (
    <div className="grid md:grid-cols-2 gap-4">
      {q.data.map((a) => (
        <Link key={a.id} to={`/auctions/${a.auctionId}`} className="panel p-5 hover:border-brass/50 transition-colors">
          <div className="flex items-start justify-between gap-3">
            <h3 className="font-semibold leading-snug">{a.auctionTitle}</h3>
            <span className="chip bg-plush text-mist shrink-0">{a.status.toLowerCase()}</span>
          </div>
          <p className="text-sm text-mist mt-2 italic line-clamp-2">“{a.strategy}”</p>
          <div className="flex justify-between text-sm mt-3"><span className="text-haze">Budget</span><span className="num">{inr(a.maxBudget)}</span></div>
          {a.log?.[0] && <p className="text-[13px] text-haze mt-2">Last: {a.log[0].reasoning} ({ago(a.log[0].createdAt)})</p>}
        </Link>
      ))}
    </div>
  );
}


