import { Link } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { api } from "../../lib/api";
import { compact, inr } from "../../lib/format";
import { Head } from "./Admin";
import { EventFeed } from "./ClusterView";

export default function Overview() {
  const { data } = useQuery({ queryKey: ["admin-stats"], queryFn: () => api("/api/admin/stats"), refetchInterval: 10000 });
  const ai = useQuery({ queryKey: ["ai-status"], queryFn: () => api("/api/ai/status"), refetchInterval: 15000 });
  const tiles = data ? [
    ["Live auctions", data.liveAuctions], ["Bids, last 24h", compact(data.bidsLast24h)], ["Gross sales", inr(data.gmv)], ["Members", data.members],
    ["In escrow", data.ordersInEscrow, "/admin/disputes"], ["Open disputes", data.openDisputes, "/admin/disputes"],
    ["Awaiting review", data.pendingReview, "/admin/moderation"], ["Fraud flags", data.openFraudFlags, "/admin/fraud"],
    ["2PC commits", data.twoPcCommitted, "/admin/transactions"], ["2PC aborts", data.twoPcAborted, "/admin/transactions"],
  ] : [];
  return (
    <>
      <Head title="Overview" sub="The marketplace and the cluster at a glance." />
      <div className="grid grid-cols-2 md:grid-cols-5 gap-px bg-seam/60 rounded-2xl overflow-hidden border border-seam/60">
        {tiles.map(([l, v, to]) => {
          const body = <><div className="text-[13px] text-mist">{l}</div><div className="font-display num text-2xl font-semibold mt-1">{v}</div></>;
          return to ? <Link key={l} to={to} className="bg-ink p-4 hover:bg-velvet">{body}</Link> : <div key={l} className="bg-ink p-4">{body}</div>;
        })}
      </div>
      {ai.data && (
        <div className="mt-6 panel p-4 flex flex-wrap gap-x-8 gap-y-2 text-sm">
          <span><span className="text-mist">AI provider</span> {ai.data.provider} {ai.data.enabled ? <span className="text-win">connected</span> : <span className="text-live">off, using rule-based fallbacks</span>}</span>
          <span><span className="text-mist">Models</span> {ai.data.fastModel} for interactive, {ai.data.model} for agents</span>
          <span><span className="text-mist">Calls</span> <span className="num">{ai.data.calls}</span>, failures <span className="num">{ai.data.failures}</span>, avg <span className="num">{ai.data.avgLatencyMs} ms</span></span>
        </div>
      )}
      <h3 className="text-xl font-semibold mt-10 mb-4">Cluster activity</h3>
      <EventFeed limit={12} />
    </>
  );
}
