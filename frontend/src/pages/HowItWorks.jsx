import { Link } from "react-router-dom";
import { Clock, Gavel, Lock, Network, ShieldCheck, Timer, Vote, Workflow } from "lucide-react";
import { Container } from "../components/Layout";

function Point({ icon: Icon, title, children }) {
  return (
    <div>
      <Icon className="size-6 text-brass" />
      <h3 className="text-xl font-semibold mt-3">{title}</h3>
      <p className="text-mist mt-2 leading-relaxed">{children}</p>
    </div>
  );
}

export default function HowItWorks() {
  return (
    <Container className="pt-12 max-w-5xl">
      <h1 className="text-5xl sm:text-6xl font-bold leading-[.95]">How bidding works here</h1>
      <p className="text-lg text-mist mt-5 max-w-2xl">Fair rules for buyers, safe payouts for sellers, and a cluster underneath that keeps the price right even when a server fails.</p>

      <div className="mt-14 grid sm:grid-cols-2 gap-x-12 gap-y-12">
        <Point icon={Gavel} title="Proxy bidding">Enter the most you'd pay. We bid on your behalf, one increment at a time, only as far as needed to keep you in front. Nobody else sees your maximum, and if two maximums tie, the earlier bid wins.</Point>
        <Point icon={Timer} title="No sniping">A bid in the final two minutes adds two minutes to the clock. Auctions end when the bidding actually stops, not when someone's script fires.</Point>
        <Point icon={ShieldCheck} title="Escrow">When you win, the money moves into escrow. The seller ships, you confirm it arrived, and only then are they paid. If something's wrong, open a dispute and the funds stay put.</Point>
        <Point icon={Clock} title="Increments">Bids step up by ₹10 under ₹500, ₹25 under ₹2,000, ₹100 under ₹10,000, ₹250 under ₹50,000, ₹500 under ₹2 lakh, and ₹1,000 above that, unless the seller sets their own.</Point>
      </div>

      <section id="cluster" className="mt-24 scroll-mt-24">
        <h2 className="text-4xl font-bold">The cluster behind it</h2>
        <p className="text-mist mt-3 max-w-2xl">DOAS runs as three equal servers behind a load balancer. Any of them can take your bid. These are the pieces that make that safe. You can also <Link to="/cluster" className="link">watch the cluster live and crash a server yourself</Link>.</p>
        <figure className="mt-10 panel p-6 overflow-x-auto">
          <svg viewBox="0 0 860 350" className="min-w-[640px] w-full" role="img" aria-label="Architecture: browsers connect through nginx to three auction nodes, which share PostgreSQL and Redis and talk to each other over RMI">
            <defs>
              <marker id="ar" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M0 0L10 5L0 10z" fill="#7d7399" /></marker>
            </defs>
            <g fontFamily="Instrument Sans Variable, sans-serif" fontSize="14">
              <rect x="20" y="135" width="120" height="56" rx="14" fill="#251c3f" stroke="#3a2f5c" /><text x="80" y="168" textAnchor="middle" fill="#f6f1ff">Browsers</text>
              <rect x="190" y="135" width="130" height="56" rx="14" fill="#251c3f" stroke="#3a2f5c" /><text x="255" y="160" textAnchor="middle" fill="#f6f1ff">nginx</text><text x="255" y="178" textAnchor="middle" fill="#7d7399" fontSize="12">least connections</text>
              <line x1="140" y1="163" x2="186" y2="163" stroke="#7d7399" markerEnd="url(#ar)" />
              {[0, 1, 2].map((i) => (
                <g key={i}>
                  <rect x="390" y={40 + i * 100} width="170" height="62" rx="14" fill={i === 2 ? "#3a2f1a" : "#251c3f"} stroke={i === 2 ? "#e9b949" : "#3a2f5c"} />
                  <text x="475" y={66 + i * 100} textAnchor="middle" fill="#f6f1ff">Auction node {i + 1}</text>
                  <text x="475" y={86 + i * 100} textAnchor="middle" fill={i === 2 ? "#e9b949" : "#7d7399"} fontSize="12">{i === 2 ? "coordinator (elected)" : "Spring Boot + STOMP"}</text>
                  <line x1="320" y1="163" x2="386" y2={71 + i * 100} stroke="#7d7399" markerEnd="url(#ar)" />
                  <line x1="560" y1={71 + i * 100} x2="636" y2={i === 0 ? 90 : i === 1 ? 163 : 236} stroke="#7d7399" markerEnd="url(#ar)" />
                </g>
              ))}
              <path d="M392 102 q-30 50 0 100" fill="none" stroke="#7fb4ff" strokeDasharray="5 5" /><path d="M392 202 q-30 50 0 100" fill="none" stroke="#7fb4ff" strokeDasharray="5 5" />
              <text x="475" y="336" textAnchor="middle" fill="#7fb4ff" fontSize="12">dashed: RMI heartbeats, elections and 2PC votes</text>
              <rect x="640" y="60" width="190" height="62" rx="14" fill="#251c3f" stroke="#3a2f5c" /><text x="735" y="87" textAnchor="middle" fill="#f6f1ff">PostgreSQL</text><text x="735" y="106" textAnchor="middle" fill="#7d7399" fontSize="12">row locks, decision log</text>
              <rect x="640" y="205" width="190" height="62" rx="14" fill="#251c3f" stroke="#3a2f5c" /><text x="735" y="232" textAnchor="middle" fill="#f6f1ff">Redis</text><text x="735" y="251" textAnchor="middle" fill="#7d7399" fontSize="12">locks, lease, event bus</text>
            </g>
          </svg>
        </figure>
        <div className="mt-12 grid sm:grid-cols-2 gap-x-12 gap-y-10">
          <Point icon={Vote} title="Leader election">Nodes ping each other over Java RMI. When the coordinator goes quiet, the survivors run the Bully or Ring algorithm. The winner takes a numbered epoch and a lease in Redis, and an old leader that wakes up with a stale epoch is refused.</Point>
          <Point icon={Lock} title="Locks with fencing">Each bid takes a short Redis lock that hands out an ever-increasing fencing token, then locks the auction row in PostgreSQL. A request holding an expired lock can't overwrite a newer one.</Point>
          <Point icon={Workflow} title="Two-phase commit">Closing an auction is a vote. The coordinator asks every node to freeze the lot and finish any bid in flight; only if all agree is the winner charged and the order created. The decision is logged so a crashed node can recover it.</Point>
          <Point icon={Network} title="Ordered events">Every bid carries a Lamport timestamp and the id of the node that took it, and updates fan out through Redis to every node's WebSocket clients. Physical clocks are kept in step with the Berkeley algorithm.</Point>
        </div>
      </section>
    </Container>
  );
}
