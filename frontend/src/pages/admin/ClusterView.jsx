import clsx from "clsx";
import { AnimatePresence, motion } from "framer-motion";
import { Clock, Crown, RefreshCw, Skull, Vote } from "lucide-react";
import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post } from "../../lib/api";
import { ago } from "../../lib/format";
import { useTopic } from "../../lib/socket";
import { Button } from "../../components/ui";
import { Head } from "./Admin";

const EVENT_STYLE = {
  LEADER_ELECTED: "text-brass", COORDINATOR: "text-brass", ELECTION_STARTED: "text-sky", NODE_DOWN: "text-live", NODE_UP: "text-win",
  NODE_STARTED: "text-win", FAILURE_INJECTED: "text-live", LEADER_STEPPED_DOWN: "text-live", STALE_COORDINATOR_REJECTED: "text-live",
  CLOCK_SYNC: "text-mist", TWO_PC_COMMIT: "text-win", TWO_PC_ABORT: "text-live", TWO_PC_RECOVERED: "text-sky", LEASE_LOST: "text-live",
};

function Topology({ view }) {
  const nodes = view.nodes;
  const R = 120, cx = 200, cy = 165;
  const pos = nodes.map((n, i) => {
    const ang = -Math.PI / 2 + (i * 2 * Math.PI) / nodes.length;
    return { ...n, x: cx + R * Math.cos(ang), y: cy + R * Math.sin(ang) };
  });
  return (
    <svg viewBox="0 0 400 330" className="w-full max-w-md mx-auto" role="img" aria-label="Cluster topology">
      {pos.map((a, i) => pos.slice(i + 1).map((b) => {
        const live = a.alive && b.alive;
        return (
          <line key={`${a.id}-${b.id}`} x1={a.x} y1={a.y} x2={b.x} y2={b.y} stroke={live ? "#4fe0b0" : "#3a2f5c"} strokeOpacity={live ? .5 : 1}
            strokeWidth={live ? 2 : 1.5} strokeDasharray="4 8" className={live ? "[animation:dash_1.2s_linear_infinite]" : ""} />
        );
      }))}
      <style>{"@keyframes dash { to { stroke-dashoffset: -24; } }"}</style>
      {pos.map((n) => (
        <g key={n.id} transform={`translate(${n.x},${n.y})`}>
          {n.leader && n.alive && <circle r="52" fill="#e9b949" opacity=".12"><animate attributeName="r" values="44;56;44" dur="2.4s" repeatCount="indefinite" /></circle>}
          <circle r="40" fill={!n.alive ? "#2a1424" : n.leader ? "#3a2f1a" : "#251c3f"} stroke={!n.alive ? "#ff4f7b" : n.leader ? "#e9b949" : "#4fe0b0"} strokeWidth="2.5" strokeDasharray={n.alive ? "" : "6 5"} />
          <text textAnchor="middle" y="-2" fontSize="22" fontWeight="700" fill="#f6f1ff" fontFamily="Bricolage Grotesque Variable, sans-serif">N{n.id}</text>
          <text textAnchor="middle" y="18" fontSize="11" fill={!n.alive ? "#ff4f7b" : n.leader ? "#e9b949" : "#b3aacb"} fontFamily="Instrument Sans Variable, sans-serif">
            {!n.alive ? "down" : n.leader ? "coordinator" : "follower"}
          </text>
          {n.self && <text textAnchor="middle" y="60" fontSize="11" fill="#7d7399" fontFamily="Instrument Sans Variable, sans-serif">answering you</text>}
        </g>
      ))}
    </svg>
  );
}

export function EventFeed({ limit = 40 }) {
  const qc = useQueryClient();
  const { data } = useQuery({ queryKey: ["admin-events", limit], queryFn: () => api(`/api/admin/events?limit=${limit}`), refetchInterval: 4000 });
  useTopic("/topic/cluster", (e) => qc.setQueryData(["admin-events", limit], (old = []) => [e, ...old.filter((x) => x.id !== e.id)].slice(0, limit)));
  return (
    <div className="panel divide-y divide-seam/50 max-h-[32rem] overflow-y-auto">
      <AnimatePresence initial={false}>
        {(data ?? []).map((e) => (
          <motion.div key={e.id} layout initial={{ opacity: 0, backgroundColor: "rgba(233,185,73,.12)" }} animate={{ opacity: 1, backgroundColor: "rgba(0,0,0,0)" }}
            transition={{ duration: 1.2 }} className="px-4 py-2.5 grid grid-cols-[auto_1fr_auto] gap-x-3 text-sm items-baseline">
            <span className={clsx("font-semibold text-[12px] w-44 truncate", EVENT_STYLE[e.type] ?? "text-mist")}>{e.type.replaceAll("_", " ").toLowerCase()}</span>
            <span className="text-paper/90 min-w-0 break-words">{e.detail}</span>
            <span className="text-[12px] text-haze num whitespace-nowrap text-right">N{e.nodeId}, e{e.epoch}, L{e.lamport}<br />{ago(e.createdAt)}</span>
          </motion.div>
        ))}
      </AnimatePresence>
    </div>
  );
}

export default function ClusterView() {
  const qc = useQueryClient();
  const [seconds, setSeconds] = useState(30);
  const { data: view } = useQuery({ queryKey: ["admin-cluster"], queryFn: () => api("/api/admin/cluster"), refetchInterval: 2000 });
  const run = useMutation({
    mutationFn: ({ path, body }) => post(path, body),
    onSuccess: (_, v) => { toast.success(v.done); setTimeout(() => qc.invalidateQueries({ queryKey: ["admin-cluster"] }), 800); },
    onError: (e) => toast.error(e.message),
  });

  return (
    <>
      <Head title="Cluster" sub="Live membership, elections and clocks. Every action here really happens across the nodes.">
        <Button variant="soft" size="sm" onClick={() => run.mutate({ path: "/api/admin/cluster/election", body: { algorithm: "BULLY" }, done: "Bully election started" })}><Vote className="size-4" />Run Bully election</Button>
        <Button variant="soft" size="sm" onClick={() => run.mutate({ path: "/api/admin/cluster/election", body: { algorithm: "RING" }, done: "Ring election started" })}><RefreshCw className="size-4" />Run Ring election</Button>
        <Button variant="soft" size="sm" onClick={() => run.mutate({ path: "/api/admin/cluster/clock-sync", done: "Berkeley clock sync done" })}><Clock className="size-4" />Sync clocks</Button>
      </Head>
      {view && (
        <div className="grid xl:grid-cols-[1fr_1.1fr] gap-6">
          <div className="panel p-5">
            <Topology view={view} />
            <div className="grid grid-cols-3 gap-3 text-center mt-2 text-sm">
              <div><div className="text-haze text-[12px]">Coordinator</div><div className="font-display text-xl font-semibold flex items-center justify-center gap-1"><Crown className="size-4 text-brass" />N{view.leaderId > 0 ? view.leaderId : "?"}</div></div>
              <div><div className="text-haze text-[12px]">Epoch</div><div className="font-display text-xl font-semibold num">{view.epoch}</div></div>
              <div><div className="text-haze text-[12px]">Last election</div><div className="font-display text-xl font-semibold">{view.electing ? <span className="text-sky">running…</span> : view.algorithm?.toLowerCase() ?? "none"}</div></div>
            </div>
          </div>
          <div className="space-y-3">
            {view.nodes.map((n) => (
              <div key={n.id} className={clsx("panel p-4", !n.alive && "border-live/40")}>
                <div className="flex items-center justify-between gap-3">
                  <div className="flex items-center gap-2.5">
                    <span className={clsx("size-2.5 rounded-full", n.alive ? "bg-win animate-pulse-dot" : "bg-live")} />
                    <span className="font-display text-lg font-semibold">Node {n.id}</span>
                    {n.leader && <span className="chip bg-brass/15 text-brass"><Crown className="size-3" />coordinator</span>}
                    {n.self && <span className="chip bg-plush text-mist">this node</span>}
                  </div>
                  <Button size="sm" variant="ghost" disabled={!n.alive}
                    onClick={() => run.mutate({ path: `/api/admin/cluster/nodes/${n.id}/fail`, body: { seconds }, done: `Node ${n.id} is down for ${seconds}s. Watch the election.` })}>
                    <Skull className="size-3.5" />Crash for {seconds}s
                  </Button>
                </div>
                <dl className="mt-3 grid grid-cols-3 sm:grid-cols-6 gap-3 text-sm">
                  {[["Lamport", n.lamport], ["Epoch", n.epoch], ["Sees leader", n.seesLeader > 0 ? `N${n.seesLeader}` : "none"], ["Clock offset", `${n.clockOffsetMillis} ms`], ["RTT", n.self ? "local" : `${n.rttMillis} ms`], ["Up", fmtUp(n.uptimeSeconds)]].map(([k, v]) => (
                    <div key={k}><dt className="text-[12px] text-haze">{k}</dt><dd className="num">{n.alive ? v : "—"}</dd></div>
                  ))}
                </dl>
                <div className="mt-2 text-[12px] text-haze num">{n.alive ? `${n.wsSessions} live sockets, ${n.bidsServed} bids served since start` : "Not answering heartbeats"}</div>
              </div>
            ))}
            <div className="flex items-center gap-3 text-sm text-mist">
              Outage length
              {[15, 30, 60].map((s) => <button key={s} onClick={() => setSeconds(s)} className={clsx("chip border", s === seconds ? "border-brass text-brass" : "border-seam")}>{s}s</button>)}
            </div>
            {view.participant?.frozenAuctions?.length > 0 && <p className="text-sm text-sky">Frozen for 2PC on this node: {view.participant.frozenAuctions.length} auction(s)</p>}
          </div>
        </div>
      )}
      <h3 className="text-xl font-semibold mt-10 mb-4">Event log</h3>
      <p className="text-sm text-mist -mt-2 mb-4">Each entry shows the node that recorded it, its epoch and its Lamport time.</p>
      <EventFeed />
    </>
  );
}

function fmtUp(s) {
  if (s < 120) return `${s}s`;
  if (s < 7200) return `${Math.floor(s / 60)}m`;
  return `${Math.floor(s / 3600)}h`;
}
