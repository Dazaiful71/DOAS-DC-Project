import clsx from "clsx";
import { AnimatePresence, motion } from "framer-motion";
import { Activity, ArrowUpRight, Gavel, Power, Radio, Server, Zap } from "lucide-react";
import { useEffect, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post } from "../lib/api";
import { ago } from "../lib/format";
import { useTopic } from "../lib/socket";
import { Container } from "../components/Layout";
import { Odometer } from "../components/Odometer";
import { Button, PageLoader } from "../components/ui";

/** What each coordination event means, in plain words. */
function describe(e) {
  const n = `Node ${e.nodeId}`;
  switch (e.type) {
    case "NODE_STARTED": return [`${n} started and joined the cluster`, "text-win"];
    case "ELECTION_STARTED": return [`${n} called an election`, "text-sky"];
    case "LEADER_ELECTED": case "COORDINATOR": return [`${n} announced a new leader for epoch ${e.epoch}`, "text-brass"];
    case "LEADER_FAILURE_DETECTED": return [`${n} stopped hearing the leader's heartbeat`, "text-live"];
    case "LEADER_STEPPED_DOWN": return [`${n} stepped down as leader`, "text-live"];
    case "FAILURE_INJECTED": return [`${n} was crashed on purpose`, "text-live"];
    case "NODE_DOWN": return [`${n} marked a peer as down`, "text-live"];
    case "NODE_UP": return [`${n} saw a peer come back`, "text-win"];
    case "TWO_PC_COMMIT": return [`${n} closed an auction: every node voted yes`, "text-win"];
    case "TWO_PC_ABORT": return [`${n} aborted closing an auction, it will retry`, "text-live"];
    case "TWO_PC_RECOVERED": return [`${n} recovered a stuck transaction from the log`, "text-sky"];
    case "CLOCK_SYNC": return [`${n} synchronised the cluster clocks`, "text-haze"];
    case "STALE_COORDINATOR_REJECTED": return [`${n} rejected an old leader's message`, "text-live"];
    case "LEASE_LOST": return [`${n} lost the leader lease`, "text-live"];
    default: return [`${n}: ${e.type.toLowerCase().replaceAll("_", " ")}`, "text-mist"];
  }
}

const fmtUptime = (s) => (s == null ? "–" : s < 120 ? `${s} s` : s < 7200 ? `${Math.round(s / 60)} min` : `${Math.round(s / 3600)} h`);

/** Heartbeats travelling between the three nodes; a dead node's lines go dark and dashed. */
function Wires({ nodes }) {
  const xs = { 1: 200, 2: 600, 3: 1000 }; // centres of the three equal columns
  const pairs = [[1, 2], [2, 3], [1, 3]];
  const alive = Object.fromEntries(nodes.map((n) => [n.id, n.alive]));
  return (
    <svg viewBox="0 0 1200 60" className="hidden md:block w-full -mb-2" aria-hidden>
      {pairs.map(([a, b]) => {
        const live = alive[a] && alive[b];
        const arc = a === 1 && b === 3;
        const d = arc ? `M ${xs[a]} 44 Q 600 -16 ${xs[b]} 44` : `M ${xs[a]} 44 L ${xs[b]} 44`;
        return (
          <g key={`${a}${b}`}>
            <path d={d} fill="none" stroke={live ? "#4fe0b0" : "#3a2f5c"} strokeOpacity={live ? 0.35 : 1} strokeWidth="1.5" strokeDasharray={live ? "" : "4 6"} />
            {live && [0, 1].map((k) => (
              <circle key={k} r="3.5" fill="#4fe0b0">
                <animateMotion dur="2s" begin={`${k}s`} repeatCount="indefinite" path={d} keyPoints={k ? "1;0" : "0;1"} keyTimes="0;1" />
              </circle>
            ))}
          </g>
        );
      })}
      {Object.entries(xs).map(([id, x]) => (
        <circle key={id} cx={x} cy="44" r="6" fill={alive[id] ? "#4fe0b0" : "#ff4f7b"} />
      ))}
    </svg>
  );
}

function NodeColumn({ n, leaderId, onCrash, crashing, cooldown }) {
  const down = !n.alive;
  const leader = !down && n.id === leaderId;
  return (
    <motion.div layout className={clsx("relative rounded-3xl border p-6 flex flex-col gap-5 transition-colors",
      down ? "border-live/50 border-dashed bg-live/5" : leader ? "border-brass/60 bg-gradient-to-b from-brass/10 to-velvet" : "border-seam bg-velvet/70")}>
      <div className="flex items-start justify-between gap-3">
        <div>
          <div className="board text-5xl leading-none">Node {n.id}</div>
          <div className={clsx("mt-2 text-sm font-medium flex items-center gap-1.5", down ? "text-live" : leader ? "text-brass" : "text-win")}>
            {down ? <><Power className="size-4" />Down, not answering heartbeats</> : leader
              ? <><Gavel className="size-4" />Leader: closes auctions and runs settlement</>
              : <><Radio className="size-4" />Follower: takes bids, votes in commits</>}
          </div>
        </div>
        {n.self && <span className="chip border border-seam text-haze shrink-0" title="The load balancer sent this page's request to this node">serving you</span>}
      </div>

      <div>
        <div className="text-[13px] text-mist">Lamport clock</div>
        {/* Plain digits: this ticks several times a second, too fast for a rolling counter to read. */}
        <div className={clsx("board text-4xl mt-1 leading-none", down ? "text-haze" : "text-paper")}>{n.lamport ?? 0}</div>
      </div>

      <dl className="grid grid-cols-2 gap-x-4 gap-y-3 text-sm">
        <div><dt className="text-haze text-[13px]">Epoch it follows</dt><dd className="num">{n.epoch ?? "–"}</dd></div>
        <div><dt className="text-haze text-[13px]">Round trip</dt><dd className="num">{n.self ? "local" : n.rttMillis >= 0 ? `${n.rttMillis} ms` : "–"}</dd></div>
        <div><dt className="text-haze text-[13px]">Bids handled</dt><dd className="num">{n.bidsServed ?? "–"}</dd></div>
        <div><dt className="text-haze text-[13px]">Up for</dt><dd className="num">{fmtUptime(n.uptimeSeconds)}</dd></div>
        <div><dt className="text-haze text-[13px]">Live connections</dt><dd className="num">{n.wsSessions ?? "–"}</dd></div>
        <div><dt className="text-haze text-[13px]">Clock offset</dt><dd className="num">{n.clockOffsetMillis != null ? `${n.clockOffsetMillis} ms` : "–"}</dd></div>
      </dl>

      <Button variant={down ? "ghost" : "danger"} className="mt-auto" onClick={() => onCrash(n.id)}
        loading={crashing === n.id} disabled={down || cooldown > 0}>
        <Zap className="size-4" />{down ? "Restarting by itself" : cooldown > 0 ? `Next crash in ${cooldown} s` : "Crash for 20 seconds"}
      </Button>
    </motion.div>
  );
}

export default function Cluster() {
  const qc = useQueryClient();
  const live = useQuery({ queryKey: ["cluster-live"], queryFn: () => api("/api/cluster/live"), refetchInterval: 1500 });
  useTopic("/topic/cluster", () => qc.invalidateQueries({ queryKey: ["cluster-live"] }));
  const [cooldown, setCooldown] = useState(0);
  useEffect(() => { if (live.data) setCooldown(live.data.crashCooldownSeconds ?? 0); }, [live.data]);
  useEffect(() => {
    if (cooldown <= 0) return undefined;
    const t = setTimeout(() => setCooldown((c) => Math.max(0, c - 1)), 1000);
    return () => clearTimeout(t);
  }, [cooldown]);
  const crash = useMutation({
    mutationFn: (id) => post(`/api/cluster/nodes/${id}/crash`),
    onSuccess: (r) => {
      toast(`Node ${r.node} is down for ${r.downForSeconds} s`, { description: "Watch the others notice and, if it was the leader, elect a new one." });
      qc.invalidateQueries({ queryKey: ["cluster-live"] });
    },
    onError: (e) => toast.error(e.message),
  });

  if (live.isLoading) return <PageLoader />;
  if (live.error) return <Container className="py-20"><p className="text-mist">The cluster status is unavailable: {live.error.message}</p></Container>;
  const v = live.data;
  const nodes = [...v.nodes].sort((a, b) => a.id - b.id);
  const aliveCount = nodes.filter((n) => n.alive).length;

  return (
    <Container className="pt-10 sm:pt-14 pb-10">
      <div className="grid lg:grid-cols-[1.2fr_1fr] gap-8 items-end">
        <div>
          <h1 className="text-5xl sm:text-6xl font-bold leading-[.95] tracking-[-0.04em]">The three servers<br />behind every bid</h1>
          <p className="text-mist text-lg mt-5 max-w-xl">This is the live cluster running this site. Crash any server and watch the others notice within seconds, elect a new leader if needed, and keep taking bids without losing one.</p>
        </div>
        <div className="flex flex-wrap lg:justify-end gap-x-8 gap-y-3">
          <div><div className="text-[13px] text-mist">Servers up</div><div className={clsx("board text-4xl", aliveCount === 3 ? "text-win" : "text-live")}>{aliveCount} of 3</div></div>
          <div><div className="text-[13px] text-mist">Leader</div><div className="board text-4xl text-brass">{v.leaderId > 0 ? `Node ${v.leaderId}` : v.electing ? "Electing" : "None"}</div></div>
          <div><div className="text-[13px] text-mist">Election epoch</div><Odometer value={v.epoch} className="board text-4xl" /></div>
        </div>
      </div>

      <div className="mt-12">
        <Wires nodes={nodes} />
        <div className="grid md:grid-cols-3 gap-4">
          {nodes.map((n) => (
            <NodeColumn key={n.id} n={n} leaderId={v.leaderId} onCrash={(id) => crash.mutate(id)}
              crashing={crash.isPending ? crash.variables : null} cooldown={cooldown} />
          ))}
        </div>
      </div>

      <div className="mt-14 grid lg:grid-cols-[1.3fr_1fr] gap-8 items-start">
        <section>
          <h2 className="text-2xl font-semibold flex items-center gap-2"><Activity className="size-5 text-brass" />What just happened</h2>
          <ol className="mt-4 panel divide-y divide-seam/50 max-h-[30rem] overflow-y-auto">
            <AnimatePresence initial={false}>
              {(v.events ?? []).map((e) => {
                const [text, cls] = describe(e);
                return (
                  <motion.li key={e.id} layout initial={{ opacity: 0, backgroundColor: "rgba(233,185,73,.14)" }}
                    animate={{ opacity: 1, backgroundColor: "rgba(0,0,0,0)" }} transition={{ duration: 1.2 }}
                    className="px-4 py-3 grid grid-cols-[1fr_auto] gap-x-4 gap-y-0.5">
                    <span className={clsx("text-sm font-medium", cls)}>{text}</span>
                    <span className="text-[13px] text-haze whitespace-nowrap">{ago(e.createdAt)}</span>
                    {e.detail && <span className="col-span-2 text-[13px] text-haze truncate" title={e.detail}>{e.detail}</span>}
                  </motion.li>
                );
              })}
            </AnimatePresence>
          </ol>
        </section>

        <section>
          <h2 className="text-2xl font-semibold flex items-center gap-2"><Server className="size-5 text-brass" />Auctions closed by vote</h2>
          <p className="text-sm text-mist mt-2">To close an auction the leader asks every server to freeze it and vote. Only if all say yes is the winner charged; otherwise nothing happens and it tries again.</p>
          <ul className="mt-4 space-y-2">
            {(v.transactions ?? []).map((t) => (
              <li key={t.txId} className="panel px-4 py-3 text-sm">
                <div className="flex items-center justify-between gap-3">
                  <span className={clsx("font-semibold", t.state === "COMMITTED" ? "text-win" : t.state === "ABORTED" ? "text-live" : "text-sky")}>
                    {t.state === "COMMITTED" ? "Committed" : t.state === "ABORTED" ? "Aborted" : "Voting"}
                  </span>
                  <span className="text-[13px] text-haze">{ago(t.createdAt)}, led by node {t.coordinatorId}</span>
                </div>
                <div className="mt-2 flex flex-wrap gap-1.5">
                  {Object.entries(t.votes ?? {}).map(([node, vote]) => (
                    <span key={node} className={clsx("chip", vote === "YES" ? "bg-win/15 text-win" : "bg-live/15 text-live")} title={vote}>
                      Node {node}: {vote === "YES" ? "yes" : "no"}
                    </span>
                  ))}
                </div>
              </li>
            ))}
            {!v.transactions?.length && <li className="text-sm text-mist">No auction has closed yet. The next one to end will show up here.</li>}
          </ul>
          <a href="/grafana/d/doas-cluster" className="mt-6 inline-flex items-center gap-1 link text-sm">Open the live metrics dashboard<ArrowUpRight className="size-4" /></a>
        </section>
      </div>
    </Container>
  );
}
