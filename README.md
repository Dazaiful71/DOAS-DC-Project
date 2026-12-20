<div align="center">

<img src="frontend/public/favicon.svg" width="76" alt="DOAS logo" />

# DOAS

### Live auctions on a cluster that never loses a bid.

A real-time auction marketplace running on three equal servers. Bids are ordered with Lamport clocks, guarded by fenced distributed locks, and every auction is settled with two-phase commit, so a server can crash mid-auction and the hammer price is still right. On top sits a Gemini layer: it writes your listing from a photo, prices items against real sales, searches in plain English, bids for you within a budget, explains fraud cases and answers questions about the cluster.

<a href="#live-demo"><img src="https://img.shields.io/badge/▶_Live_demo-open_it-e9b949?style=for-the-badge" alt="Live demo" /></a>
&nbsp;
<a href="#proven-under-load-and-chaos"><img src="https://img.shields.io/badge/0_of_8,460-acknowledged_bids_lost-3ddc97?style=for-the-badge" alt="0 of 8,460 acknowledged bids lost" /></a>

[![CI](https://github.com/Dazaiful71/DOAS-DC-Project/actions/workflows/ci.yml/badge.svg)](https://github.com/Dazaiful71/DOAS-DC-Project/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-e9b949?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.4-6db33f?logo=springboot&logoColor=white)
![React 19](https://img.shields.io/badge/React-19-61dafb?logo=react&logoColor=black)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169e1?logo=postgresql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-7-dc382d?logo=redis&logoColor=white)
![Gemini](https://img.shields.io/badge/AI-Google_Gemini-8e75b2?logo=googlegemini&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ed?logo=docker&logoColor=white)
![Tests](https://img.shields.io/badge/tests-45_passing-3ddc97?logo=junit5&logoColor=white)
![Testcontainers](https://img.shields.io/badge/Testcontainers-real_Postgres_%2B_Redis-291a3f?logo=testcontainers&logoColor=white)
![Prometheus](https://img.shields.io/badge/Prometheus-metrics-e6522c?logo=prometheus&logoColor=white)
![Grafana](https://img.shields.io/badge/Grafana-dashboard-f46800?logo=grafana&logoColor=white)
![k6](https://img.shields.io/badge/k6-load_%2B_chaos-7d64ff?logo=k6&logoColor=white)
![License](https://img.shields.io/badge/license-MIT-b3aacb)

<br />

<img src="docs/screenshots/home.jpg" alt="DOAS home page with a live lot, countdown and bid ticker" width="100%" />

<br />

| 🔨 Bids accepted under fire | ⚡ Median bid latency | 💀 Nodes killed mid-run | 🗳️ New leader agreed in | ✅ Invariants held | 🧾 Acknowledged bids lost |
|:---:|:---:|:---:|:---:|:---:|:---:|
| **5,478** in 3 min | **218 ms** | **4** (2 leaders) | **12.5 – 14.9 s** | **16 / 16** | **0** of 8,460 |

<sub>60 simulated bidders against all three nodes on one laptop, while a script <code>kill -9</code>'d a server every 20 seconds. Reproduce it with <code>loadtest/run.sh</code>; details in <a href="#proven-under-load-and-chaos">Proven under load and chaos</a>.</sub>

</div>

---

## Contents

- [Live demo](#live-demo)
- [What's inside](#whats-inside)
- [Tour](#tour)
- [Run it in two minutes](#run-it-in-two-minutes)
- [Architecture](#architecture)
- [Life of a bid](#life-of-a-bid)
- [The distributed core](#the-distributed-core)
- [AI, powered by Gemini](#ai-powered-by-gemini)
- [Marketplace rules](#marketplace-rules)
- [Break it on purpose](#break-it-on-purpose)
- [Proven under load and chaos](#proven-under-load-and-chaos)
- [Observability](#observability)
- [Data model](#data-model)
- [MCP server: let an AI assistant bid](#mcp-server-let-an-ai-assistant-bid)
- [API](#api)
- [Configuration](#configuration)
- [Deploying](#deploying)
- [Project layout](#project-layout)
- [Testing](#testing)
- [Troubleshooting](#troubleshooting)

---

## Live demo

> **[Open the live demo](https://excitement-scanned-gym-survivors.trycloudflare.com)** · sign in as `aarav` / `Demo@12345`, or press **Cluster** in the top bar and crash a server yourself.

The demo is the same `docker compose up` as below, running all three nodes, Postgres, Redis, Prometheus and Grafana. Things to try in the first two minutes:

1. **[Cluster](https://excitement-scanned-gym-survivors.trycloudflare.com/cluster)**: press *Crash for 20 seconds* on the node marked Leader. Watch the others miss its heartbeats, call an election and agree on a new leader, while bids keep landing.
2. Open any lot and bid. The price rolls like an auction-house board, and the count of people watching is live across all three servers.
3. On a sold lot, press **Replay every bid** to play the auction back in the exact order the cluster accepted the bids.
4. **[Grafana](https://excitement-scanned-gym-survivors.trycloudflare.com/grafana/d/doas-cluster)**: bid latency, lock waits, 2PC outcomes and elections, per node.

Play money only; nothing real is charged. The demo is a free tunnel, so it can be down while the host machine is off. [Deploying](#deploying) shows how to run your own copy for free, permanently.

---

## What's inside

<table>
<tr>
<td width="33%" valign="top">

**🔨 A real marketplace**

- Proxy bidding with secret maximums
- Anti-sniping: late bids extend the clock
- Reserve prices and buy it now
- Wallet with holds, escrow and payouts
- Orders: ship, confirm, dispute, rate
- Watchlists and live notifications
- Image uploads with content sniffing

</td>
<td width="33%" valign="top">

**🛰️ A real distributed system**

- 3 peer nodes behind nginx
- Bully and Ring leader election
- Epoch-numbered leader lease in Redis
- Heartbeat failure detection
- Lamport clocks on every bid and event
- Berkeley clock synchronisation
- Fenced Redis locks + row locks
- Two-phase commit for settlement
- Presumed-abort crash recovery
- Cross-node WebSocket fan-out

</td>
<td width="33%" valign="top">

**✨ AI that does work**

- Photo to finished listing (vision)
- Price estimates from real sales
- Natural-language search
- Autonomous bidding agents
- Listing moderation
- Fraud explanations
- Ops copilot with live tools
- MCP server for AI assistants
- Every AI feature has a rule-based fallback

</td>
</tr>
<tr>
<td valign="top">

**🧪 Proven, not promised**

- 45 tests, integration tests on real Postgres and Redis
- k6 load test with 60 bidders
- Chaos script that `kill -9`s nodes mid-run
- 16 SQL invariants checked afterwards
- Every acknowledged bid verified in the database

</td>
<td valign="top">

**📈 Observable**

- Prometheus metrics on every node
- Grafana dashboard provisioned on start
- Bid latency and lock-wait percentiles
- 2PC outcomes, elections, failures
- Public live cluster page

</td>
<td valign="top">

**🎬 Live and visual**

- Prices roll like an auction-house board
- "N here now", counted across nodes
- Bid replay in fencing-token order
- Brass ring when a late bid extends the clock
- Crash a server from the browser

</td>
</tr>
</table>

---

## Tour

### New: watch the cluster, replay the bidding

<table>
<tr>
<td width="50%"><img src="docs/screenshots/cluster-live.jpg" alt="Public live cluster page" /><br /><sub><b>The three servers behind every bid.</b> Public page: heartbeats between nodes, the leader, epochs, Lamport clocks, a plain-English event log, the 2PC vote ledger and a crash button on every node.</sub></td>
<td width="50%"><img src="docs/screenshots/cluster-crash.jpg" alt="A crashed leader and the election that followed" /><br /><sub><b>Crash the leader.</b> Node 3 stops answering heartbeats; nodes 1 and 2 notice, hold a Bully election and node 2 takes over at the next epoch.</sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/replay.jpg" alt="Bid replay" /><br /><sub><b>Replay every bid.</b> Play an auction back at 1×, 4× or 16×, or scrub through it. Each bid shows the node that took it and its Lamport time.</sub></td>
<td><img src="docs/screenshots/grafana.jpg" alt="Grafana dashboard during a chaos run" /><br /><sub><b>Grafana during a chaos run.</b> Bids per second per node, latency percentiles, lock waits, 2PC outcomes and the leader changing as nodes are killed.</sub></td>
</tr>
</table>

### The marketplace

<table>
<tr>
<td width="50%"><img src="docs/screenshots/auction.jpg" alt="Auction page" /><br /><sub><b>Lot page.</b> Live price, countdown, proxy bidding, reserve status and a Gemini price estimate.</sub></td>
<td width="50%"><img src="docs/screenshots/explore-ai.jpg" alt="AI search" /><br /><sub><b>Search in plain English.</b> "sneakers under 20k" becomes category and price filters.</sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/agent.jpg" alt="AI bidding agent" /><br /><sub><b>AI bidding agent.</b> Give it a budget and a strategy in your own words; it bids and explains each move.</sub></td>
<td><img src="docs/screenshots/sell-ai.jpg" alt="AI listing assistant" /><br /><sub><b>Let AI write it.</b> A photo and a few words become a title, description, tags and a starting price.</sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/auction-history.jpg" alt="Bid history with Lamport timestamps" /><br /><sub><b>Bid history.</b> Every bid shows its Lamport time and the node that accepted it.</sub></td>
<td><img src="docs/screenshots/auction-chart.jpg" alt="Price chart" /><br /><sub><b>Price chart.</b> How the bidding climbed.</sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/dashboard.jpg" alt="Dashboard" /><br /><sub><b>Your bids.</b> Winning or outbid, updated live.</sub></td>
<td><img src="docs/screenshots/wallet.jpg" alt="Wallet" /><br /><sub><b>Wallet.</b> Available, held by bids, and a full ledger.</sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/orders.jpg" alt="Orders" /><br /><sub><b>Orders and escrow.</b> Ship, confirm delivery, dispute, rate.</sub></td>
<td><img src="docs/screenshots/how-it-works.jpg" alt="How it works" /><br /><sub><b>How it works.</b> The rules and the cluster, explained for users.</sub></td>
</tr>
</table>

### The operations console

<table>
<tr>
<td width="50%"><img src="docs/screenshots/cluster.jpg" alt="Cluster console" /><br /><sub><b>Cluster.</b> Live topology, Lamport clocks, epochs, clock offsets. Trigger elections, clock syncs and crashes.</sub></td>
<td width="50%"><img src="docs/screenshots/failover.jpg" alt="Failover" /><br /><sub><b>Failover.</b> The coordinator was crashed; node 2 won the election at a new epoch within seconds.</sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/settlements.jpg" alt="2PC settlements" /><br /><sub><b>Settlements.</b> Every auction closes through two-phase commit; each node's vote is recorded.</sub></td>
<td><img src="docs/screenshots/admin-overview.jpg" alt="Overview" /><br /><sub><b>Overview.</b> Marketplace numbers, AI health and the cluster event stream.</sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/fraud.jpg" alt="Fraud detection" /><br /><sub><b>Trust & safety.</b> Shill-bidding detection with a Gemini explanation of each case.</sub></td>
<td><img src="docs/screenshots/copilot.jpg" alt="Ops copilot" /><br /><sub><b>Ops copilot.</b> Gemini calls live, read-only tools before answering.</sub></td>
</tr>
</table>

### On a phone

<p align="center">
<img src="docs/screenshots/mobile-home.jpg" alt="Mobile home" width="30%" />
&nbsp;&nbsp;
<img src="docs/screenshots/mobile-auction.jpg" alt="Mobile lot page with sticky bid bar" width="30%" />
</p>

---

## Run it in two minutes

You need Docker with Compose. Nothing else: Java, Maven and Node all run inside the build.

```bash
git clone https://github.com/Dazaiful71/DOAS-DC-Project.git
cd DOAS-DC-Project
cp .env.example .env        # optional: add GOOGLE_AI_API_KEY to turn on Gemini
docker compose up -d --build
```

Open **http://localhost**. The first start seeds a demo marketplace: 9 users, 48 auctions (most of them live, with bidding history), sold items with orders and ratings, and a planted shill-bidding ring for the fraud detector to find. One lot closes about nine minutes after start, so you can watch a two-phase commit happen.

Or use the helper script:

```bash
./manage.sh up       # build, start, wait until healthy
./manage.sh status   # containers + live cluster view
./manage.sh rolling  # zero-downtime redeploy, one node at a time
```

### Demo accounts

| Who | Login | Password | Try this |
|---|---|---|---|
| Bidder | `aarav` | `Demo@12345` | Bid with a secret maximum, start an AI agent |
| Seller | `priya` | `Demo@12345` | List with AI, ship an order |
| Admin | `admin` | `Admin@12345` | Crash the coordinator, run the copilot |
| Others | `rohan`, `meera`, `kabir`, `zoya` | `Demo@12345` | Outbid each other in two windows |

The login page has one-click buttons for the first three. Demo users start with ₹10,00,000 of play money; new sign-ups get ₹25,000. No real payments are involved.

> **No Gemini key?** Everything still works. Each AI feature falls back to a rule-based version (keyword search parsing, median-of-sales pricing, regex moderation, scripted agents, a templated copilot summary).

---

## Architecture

```mermaid
flowchart TB
    subgraph Clients
        B["Browser<br/>React 19 SPA"]
        M["AI assistant<br/>via MCP server"]
    end

    subgraph Edge
        C["Caddy<br/>automatic HTTPS<br/>(optional)"]
        N["nginx<br/>static SPA<br/>/api least_conn<br/>/ws sticky by IP"]
    end

    subgraph Cluster["Auction cluster (3 equal nodes)"]
        A1["Node 1<br/>Spring Boot"]
        A2["Node 2<br/>Spring Boot"]
        A3["Node 3<br/>Spring Boot<br/>⭐ coordinator"]
    end

    subgraph State
        P[("PostgreSQL 16<br/>auctions, bids, ledger<br/>2PC decision log")]
        R[("Redis 7<br/>fenced locks · leader lease<br/>event bus · rate limits")]
    end

    G["Google Gemini<br/>flash-lite + flash"]

    subgraph Obs["Observability"]
        PR["Prometheus<br/>scrapes every 5 s"]
        GF["Grafana<br/>/grafana/"]
    end

    B --> C --> N
    M --> N
    N --> A1 & A2 & A3
    A1 <-. "RMI: heartbeats<br/>elections · 2PC" .-> A2
    A2 <-.-> A3
    A1 <-.-> A3
    A1 & A2 & A3 --> P
    A1 & A2 & A3 --> R
    A1 & A2 & A3 --> G
    PR -. "/actuator/prometheus" .-> A1 & A2 & A3
    GF --> PR
    N -. "/grafana/" .-> GF
```

**Every node is the same build** and serves any request. One of them is elected coordinator and also runs the jobs that must happen exactly once: closing auctions through 2PC, Berkeley clock sync, the fraud sweep and AI agent ticks. If it dies, the others notice after three missed heartbeats (6 s), wait out its lease (up to 8 s) and elect a new one: 12.5 to 14.9 s in the [chaos runs](#proven-under-load-and-chaos). Bidding never waits for this; only the closing jobs do.

| Layer | Technology |
|---|---|
| Frontend | React 19, Vite 6, Tailwind CSS 4, TanStack Query, Framer Motion, Recharts, STOMP over WebSocket |
| API | Spring Boot 3.4 on Java 21, Spring Security with JWT, Bean Validation, Flyway |
| Node-to-node | Java RMI with Lamport timestamps on every call |
| Storage | PostgreSQL 16 (full-text search with `tsvector`), Redis 7 |
| AI | Google Gemini over REST: structured JSON output, vision, function calling |
| Edge | nginx 1.29, optional Caddy 2 for HTTPS |
| Observability | Micrometer, Prometheus 3, Grafana 11 (dashboard provisioned as code) |
| Testing | JUnit 5, Testcontainers (real Postgres 16 and Redis 7), k6, a chaos script, SQL invariants |
| Delivery | Multi-stage Docker builds, Docker Compose, GitHub Actions CI and SSH deploy |

---

## Life of a bid

Any node can take a bid. This is what happens between the button and the new price on everyone's screen:

```mermaid
sequenceDiagram
    autonumber
    actor U as Bidder
    participant NX as nginx
    participant N as Any node
    participant R as Redis
    participant DB as PostgreSQL
    participant O as Other nodes
    actor W as Everyone watching

    U->>NX: POST /api/auctions/{id}/bids {amount, maxAmount}
    NX->>N: least-connections pick
    N->>N: rate limit · auth · 2PC freeze check
    N->>R: SET lock:auction:{id} NX PX 5000 + INCR fence
    R-->>N: lock + fencing token 4812
    N->>DB: SELECT ... FOR UPDATE (row lock)
    N->>N: reject if token < auction.last_fence (stale holder)
    N->>N: BidEngine: increments, proxy duel, reserve, anti-snipe
    N->>N: wallet check: balance − held ≥ new exposure
    N->>DB: INSERT bids (lamport, node, fence) · UPDATE auction · COMMIT
    N->>R: release lock
    N->>R: PUBLISH events (auction, bids, feed, outbid notice)
    R-->>O: fan-out
    N-->>W: STOMP /topic/auctions/{id}
    O-->>W: STOMP to their own clients
    N-->>U: 200 {leading, message, auction}
```

The **fencing token** matters when a node stalls after taking the lock (a long GC pause, for example). The lock expires, another node takes it and writes, and then the stalled node wakes up. Its token is now lower than the one stored on the auction row, so its write is refused instead of overwriting a newer bid.

---

## The distributed core

### Leader election with epochs and a lease

```mermaid
sequenceDiagram
    participant N1 as Node 1
    participant N2 as Node 2
    participant N3 as Node 3 (coordinator)
    participant R as Redis

    loop every 2 s
        N1->>N3: heartbeat (Lamport ts)
        N2->>N3: heartbeat (Lamport ts)
    end
    Note over N3: crashes
    N2--xN3: 3 missed heartbeats
    N2->>N2: start Bully election
    N2->>N3: ELECTION (to higher ids)
    Note over N2: no answer within timeout
    N2->>R: INCR epoch → 7, SET lease "2:7" PX 8000
    N2->>N1: COORDINATOR(2, epoch 7)
    N1->>N1: accept: epoch 7 > 6
    Note over N3: recovers
    N3->>N3: higher id, starts election
    N3->>R: INCR epoch → 8, take lease
    N3->>N1: COORDINATOR(3, epoch 8)
    N3->>N2: COORDINATOR(3, epoch 8)
    N2->>N2: steps down
```

- **Bully** (default) and **Ring** are both implemented and can be triggered from the console.
- The **epoch** comes from a Redis counter, so it only goes up. A coordinator message with an older epoch is rejected: a node that was partitioned and still thinks it leads can't act on stale authority.
- The **lease** in Redis must be renewed while leading. Coordinator-only jobs check `isLeaderWithLease()` before running, so two nodes never both close the same auction.

### Ordering and time

| Mechanism | Where it's used |
|---|---|
| **Lamport clocks** | Every RMI message and every bid carries one. Bids store `(lamport, node_id)`, so the history has a total order that doesn't depend on wall clocks. Cluster events are stamped too. |
| **Berkeley synchronisation** | Every 30 s the coordinator polls each node's clock, corrects for half the round trip (Cristian), averages, and sends each node its own correction. Offsets are applied in software, never to the OS clock. |
| **Cluster time** | Auction deadlines and anti-snipe extensions use the synchronised clock, so nodes agree on when an auction ends. |

### Closing an auction with two-phase commit

```mermaid
sequenceDiagram
    participant C as Coordinator
    participant P1 as Node 1
    participant P2 as Node 2
    participant DB as PostgreSQL

    Note over C: auction deadline passed
    C->>DB: transaction_log: PREPARING (tx, auction, epoch)
    par Phase 1: prepare
        C->>P1: PREPARE(tx, auction, epoch)
        P1->>P1: freeze auction, drain in-flight bids
        P1-->>C: YES
    and
        C->>P2: PREPARE(tx, auction, epoch)
        P2->>P2: freeze auction, drain in-flight bids
        P2-->>C: YES
    end
    C->>C: freeze locally, vote YES
    C->>DB: settle: winner, escrow debit, order, fee<br/>transaction_log: COMMITTED (votes)
    par Phase 2: decision
        C->>P1: COMMIT(tx)
        C->>P2: COMMIT(tx)
    end
    P1->>P1: unfreeze
    P2->>P2: unfreeze
```

- While frozen, a node refuses new bids for that lot and waits up to 800 ms for bids already in flight, so no bid lands after the winner is fixed.
- A participant votes **NO** if the coordinator's epoch is stale. Any NO or timeout aborts, and the auction is retried on the next sweep.
- **Recovery:** a participant left frozen (because the coordinator crashed between phases) looks up the decision log. With no COMMITTED record it applies **presumed abort**, and the new coordinator aborts PREPARING entries older than 30 s.

### Failure handling at a glance

```mermaid
flowchart TD
    A[Node stops answering] --> B{Was it the coordinator?}
    B -- No --> C[Peers mark it down<br/>nginx routes around it]
    B -- Yes --> D[3 missed heartbeats]
    D --> E[Election at epoch + 1]
    E --> F[New coordinator takes the Redis lease]
    F --> G[Resumes settlement, clock sync,<br/>fraud sweep, agent ticks]
    A --> H{Was a 2PC in progress?}
    H -- Yes --> I[Participants read the decision log<br/>no COMMITTED record: presumed abort]
    I --> J[Auction retried by the new coordinator]
    C --> K[Node returns: rejoins,<br/>higher id reclaims leadership]
```

---

## AI, powered by Gemini

```mermaid
flowchart LR
    subgraph Fast["gemini-3.5-flash-lite · ~1 s"]
        L[Listing from photo]
        E[Price estimate]
        S[Plain-English search]
        MO[Moderation]
        F[Fraud explanation]
        CP[Ops copilot]
    end
    subgraph Strong["gemini-3.5-flash · thinking"]
        AG[Bidding agents]
    end
    Fast -- "fails or times out" --> Strong
    Strong -- "fails or times out" --> Fast
    Fast -. "both down" .-> RB[Rule-based fallback]
    Strong -.-> RB
```

| Feature | What Gemini gets | What comes back | Fallback |
|---|---|---|---|
| **Listing assistant** | The photo (vision) and your hint | Title, description, highlights, category, condition, tags, starting price, value guess (JSON schema) | Category and title guessed from the hint |
| **Price estimate** | The item and up to 6 comparable sold lots from the same category | Low/high range with a rationale citing the comparables | Median of comparables × condition factor |
| **Search** | Your sentence | Filters: keywords, category, price range, condition, ending window, sort | Regex parser for "under 20k", "ending today", categories |
| **Bidding agent** | Budget, your strategy, price, time left, recent bids | A `place_bid` or `wait` function call with reasoning | Rules: snipe in the last 3 minutes or stay ahead |
| **Moderation** | New listing text | Allow or hold for review, with a reason | Keyword screen (counterfeits, weapons, off-platform payment, wildlife…) |
| **Fraud explanation** | The flag's evidence | Risk summary and recommended action | Evidence list only |
| **Ops copilot** | Your question plus tools: cluster status, recent events, 2PC log, stats, fraud flags | A Markdown answer grounded in tool results | Templated health summary |

The agent can never spend more than its budget: Gemini proposes, and the server clamps the amount between the minimum next bid and the budget, then runs it through the same `BidService` as a human bid.

---

## Marketplace rules

### Proxy bidding

You enter the most you'd pay. The system bids for you one increment at a time, only as far as needed.

| Step | Event | Price | Leader | Hidden maximums |
|---|---|---|---|---|
| 1 | A opens at ₹1,000 with max ₹2,000 | ₹1,000 | A | A: 2,000 |
| 2 | B bids ₹1,200 | ₹1,225 | A (auto) | A: 2,000 |
| 3 | B bids ₹1,800 max ₹2,500 | ₹2,100 | B | B: 2,500 |
| 4 | A comes back with max ₹3,000 | ₹2,600 | A | A: 3,000 |

Equal maximums go to whoever bid first. You can't bid against yourself; raising your own maximum while leading doesn't move the price. This exact sequence is a unit test (`BidEngineTest.readmeProxyExample`).

**Increments:** ₹10 under ₹500 · ₹25 under ₹2,000 · ₹100 under ₹10,000 · ₹250 under ₹50,000 · ₹500 under ₹2,00,000 · ₹1,000 above (unless the seller sets one).

### Lifecycles

```mermaid
stateDiagram-v2
    [*] --> PENDING_REVIEW: flagged by moderation
    [*] --> ACTIVE: listed
    PENDING_REVIEW --> ACTIVE: admin approves
    PENDING_REVIEW --> REJECTED: admin rejects
    ACTIVE --> ACTIVE: bid in last 2 min extends +2 min
    ACTIVE --> SOLD: 2PC commit, reserve met
    ACTIVE --> UNSOLD: 2PC commit, no bids or reserve not met
    ACTIVE --> SOLD: buy it now
    ACTIVE --> CANCELLED: seller cancels (no bids)
    SOLD --> [*]
    UNSOLD --> [*]
```

```mermaid
stateDiagram-v2
    [*] --> PAID: winner charged into escrow
    [*] --> PAYMENT_FAILED: balance too low at close
    PAID --> SHIPPED: seller adds tracking
    PAID --> COMPLETED: buyer confirms
    SHIPPED --> COMPLETED: buyer confirms → seller paid minus 5% fee
    PAID --> DISPUTED: buyer reports a problem
    SHIPPED --> DISPUTED
    DISPUTED --> REFUNDED: admin refunds buyer
    DISPUTED --> COMPLETED: admin releases to seller
```

### Money

- **Held** = the sum of your maximums on lots you're currently winning. You can't commit more than `balance − held`, so a winner can always pay.
- At close, the price moves into escrow (a `PURCHASE` ledger entry). On delivery the seller gets `SALE` minus a 5% `FEE`.
- Every change is a ledger row with the balance after it. The wallet is simulated; balances are capped at ₹1 crore.

### Trust & safety

- **Shill detection:** a bidder who joined at least 3 of one seller's auctions, won at most a quarter of them, and concentrates at least half of all their bidding on that seller. Shared IPs add to the score. In the demo data it finds exactly the planted pair.
- **Burst detection:** 30+ bids in 5 minutes.
- **Same-IP bids** between buyer and seller (public IPs only).
- Confirming a flag suspends the account; banned users can't log in or bid.

### Security

JWT auth with BCrypt hashing; role-based admin endpoints; Redis-backed rate limits shared by every node (stricter on bids, auth and AI); uploads checked by magic bytes, renamed to random ids and served with `nosniff`; image URLs limited to uploads or HTTPS; WebSocket subscriptions authorised per user; bidder names masked in public views; strict CORS; security headers at the edge; actuator hidden from the internet; containers run as non-root.

---

## Break it on purpose

The public **[/cluster](#live-demo)** page lets anyone crash a node for 20 seconds (one crash per 45 s across the whole site). The admin console's **Cluster** page has the rest, and you can watch the event log while they run.

| Experiment | How | What you'll see |
|---|---|---|
| Kill the coordinator | /cluster → Crash for 20 seconds on the Leader, or `docker compose kill -s KILL auction-server-3` | Missed heartbeats → election → new coordinator at a higher epoch. Bidding keeps working. |
| Zero-downtime deploy | `./manage.sh rolling` | Each node replaced in turn, leadership moves, no failed requests. |
| Race for the same price | Two browsers, two users, same amount, same second | Exactly one bid accepted at that price; the other gets "Minimum bid is …". |
| Snipe | Bid inside the last 2 minutes | The countdown jumps back up and "extended" appears. |
| Close during a crash | Crash a follower while a lot is closing | The 2PC aborts (missing vote) and the lot settles on the next pass. |
| Clock drift | Console → Sync clocks | Per-node offsets and corrections in the event log. |
| All of the above, under load | `loadtest/run.sh` | 60 bidders, a node killed every 20 s, then 16 invariants and every acknowledged bid checked. See below. |

```bash
# Watch the cluster from a terminal
watch -n1 'curl -s localhost/api/cluster/summary'
docker compose logs -f | grep "\[cluster\]"
```

---

## Proven under load and chaos

Claims about distributed systems are cheap, so this one is tested the hard way. One command starts a separate copy of the cluster, hammers it with bidders, kills servers with `SIGKILL` while they work, and then audits the database.

```bash
loadtest/run.sh                       # 60 bidders, 3 minutes, chaos on
DURATION=10m VUS=120 loadtest/run.sh  # bigger
CHAOS=0 loadtest/run.sh               # baseline without kills
```

```mermaid
flowchart LR
    subgraph Run["loadtest/run.sh"]
        direction LR
        U["Fresh cluster<br/>(own Compose project,<br/>port 8088)"] --> K6
        K6["k6: 60 bidders<br/>30 lots, 5 of them hot<br/>proxy + plain bids"] --> AUD
        CH["chaos.sh<br/>kill -9 a node every 20 s<br/>(the leader every other time)"] -. "while k6 runs" .-> U
        AUD["Audit"] --> R["RESULTS.md"]
    end
    AUD --> Q1["16 SQL invariants<br/>loadtest/check.sql"]
    AUD --> Q2["Every bid id the server<br/>acknowledged must exist<br/>in the bids table"]
```

### Latest run

<table>
<tr>
<td width="55%" valign="top">

| Metric | Result |
|---|---|
| Bids accepted | **5,478** (30.4 per second) |
| Bids attempted | 15,175 |
| Refused by the rules (too low, already leading, closing) | 9,636 |
| Failed (5xx or no answer) | 61 (0.40%), almost all on the node being killed |
| Accepted bid latency p50 / p95 / p99 | 218 / 671 / 2,006 ms |
| Acknowledged bids missing from the database | **0 of 8,460** |
| Auctions closed by 2PC during the run | 25 |
| Nodes killed with `SIGKILL` | 4 (2 of them the leader) |
| Time to a new agreed leader | 12.5 s and 14.9 s |
| Correctness invariants | **16 / 16 held** |

<sub>3 nodes, Postgres, Redis, nginx, Prometheus and Grafana all on one Windows laptop in Docker Desktop, so read the throughput as a floor. Full report: [docs/LOADTEST.md](docs/LOADTEST.md).</sub>

</td>
<td width="45%" valign="top">

```mermaid
pie showData title What happened to 15,175 bid attempts
    "Accepted" : 5478
    "Refused by the rules" : 9636
    "Failed during a kill" : 61
```

</td>
</tr>
</table>

"Acknowledged" counts every bid id returned in a `200` response, including the extra bids a proxy maximum places automatically, which is why it is higher than the number of accepted requests.

```mermaid
xychart-beta
    title "Accepted bid latency under chaos (ms)"
    x-axis ["p50", "p95", "p99"]
    y-axis "milliseconds" 0 --> 2200
    bar [218, 671, 2006]
```

### What the chaos script did

```mermaid
gantt
    title Chaos timeline (bids flowing the whole time)
    dateFormat HH:mm:ss
    axisFormat %M:%S
    section Node 3
    killed (was leader)          :crit, n3a, 02:35:38, 25s
    killed (was leader again)    :crit, n3b, 02:36:58, 28s
    killed                       :crit, n3c, 02:37:47, 13s
    section Node 1
    killed                       :crit, n1a, 02:36:24, 14s
    section Leadership
    Node 3 leads                 :done, l1, 02:35:27, 11s
    election (12.5 s)            :active, e1, 02:35:38, 13s
    Node 2 leads                 :l2, 02:35:51, 67s
    election (14.9 s)            :active, e2, 02:36:58, 15s
    Node 2 leads                 :l3, 02:37:13, 68s
```

Why about 13 seconds? A follower declares the leader dead after three missed heartbeats (3 × 2 s), then must wait for the dead leader's Redis lease to run out (8 s) before anyone may take over. The lease is what stops two leaders from closing the same auction. Bids never wait for any of this: any node accepts them, guarded by the fenced lock, so bidding carries on through the election.

### The 16 invariants

Each is a SQL query in [`loadtest/check.sql`](loadtest/check.sql) that counts rows breaking the rule. Anything but zero fails the run.

| # | Invariant | | # | Invariant |
|---|---|---|---|---|
| 1 | Bid counter matches stored bids | | 9 | Every sold auction has exactly one order |
| 2 | Every new request outbid the previous one | | 10 | Unsold auctions have no order |
| 3 | Bids inside one request never go down | | 11 | Each auction won through 2PC charged the winner exactly once |
| 4 | No bid was written twice | | 12 | Wallet balance equals the sum of its ledger |
| 5 | Price equals the last bid | | 13 | No negative balances |
| 6 | Leader is whoever placed the last bid | | 14 | Held money never exceeds the balance |
| 7 | No bid landed after the auction closed | | 15 | No expired auction left open |
| 8 | Sold auctions went to the leader at the final price | | 16 | No two-phase commit left undecided |

### A real bug this found

The first load run returned `500` on about a third of page views of busy lots. Opening a lot incremented its view count with an `UPDATE`, then the same request kept using the already-loaded entity, so Hibernate tried to write the whole stale row back and lost the optimistic-lock race against the bid that had just landed. The fix detaches the entity after the counter bump; [`pageViewsDuringBiddingNeverFailOrOverwriteThePrice`](backend/src/test/java/com/auction/system/it/BiddingIntegrationTest.java) reproduces it (193 of 240 views failed before the fix, 0 after).

---

## Observability

Every node exposes Prometheus metrics at `/actuator/prometheus` (blocked at the public edge). Prometheus scrapes all three every 5 seconds and Grafana starts with the dashboard already loaded, at **`/grafana/`** on the same port as the app.

```mermaid
flowchart LR
    A1["Node 1"] & A2["Node 2"] & A3["Node 3"] -- "/actuator/prometheus<br/>every 5 s" --> P[("Prometheus")]
    P --> G["Grafana<br/>DOAS cluster dashboard<br/>21 panels"]
    G -- "nginx /grafana/<br/>anonymous read-only" --> U["You"]
```

| Metric | Type | What it tells you |
|---|---|---|
| `doas_bids_total` | counter | Bids accepted, per node |
| `doas_bid_latency_seconds{outcome}` | timer, histogram | Time to place a bid, by accepted / rejected / error |
| `doas_lock_wait_seconds{acquired}` | timer, histogram | How long bids queue for the fenced lock on a hot lot |
| `doas_two_pc_seconds{decision}` | timer | Settlement duration, by commit / abort |
| `doas_cluster_events_total{type}` | counter | Elections, failures, recoveries, clock syncs |
| `doas_is_leader`, `doas_leader_id`, `doas_epoch` | gauges | Who leads, and how many elections have happened |
| `doas_peers_alive`, `doas_node_failed` | gauges | Failure detector state on each node |
| `doas_lamport_clock` | gauge | Each node's logical clock |
| `doas_frozen_auctions` | gauge | Lots frozen inside a 2PC prepare |
| `doas_ws_sessions` | gauge | Live WebSocket connections per node |

Plus the standard JVM, HTTP, Hikari and Tomcat metrics from Spring Boot. The dashboard lives in [`monitoring/grafana/dashboards/doas.json`](monitoring/grafana/dashboards/doas.json), so changes are reviewed like code.

---

## Data model

```mermaid
erDiagram
    users ||--o{ auctions : sells
    users ||--o{ bids : places
    auctions ||--o{ bids : receives
    users ||--o{ watchlist : watches
    auctions ||--o{ watchlist : "watched in"
    users ||--o{ wallet_transactions : "ledger of"
    auctions ||--o| orders : "settles into"
    users ||--o{ orders : "buys / sells"
    orders ||--o{ ratings : "rated by"
    users ||--o{ notifications : receives
    users ||--o{ bid_agents : runs
    auctions ||--o{ bid_agents : "targeted by"
    bid_agents ||--o{ agent_log : writes
    users ||--o{ fraud_flags : "flagged in"
    auctions ||--o{ transaction_log : "closed by"

    auctions {
        uuid id PK
        text title
        enum status
        numeric current_price
        numeric reserve_price
        numeric buy_now_price
        uuid leader_id
        numeric leader_max
        timestamptz end_time
        bigint last_fence
        tsvector search_vector
    }
    bids {
        uuid id PK
        uuid auction_id FK
        uuid bidder_id FK
        numeric amount
        enum kind
        bigint lamport
        int node_id
        bigint fence
    }
    transaction_log {
        text tx_id PK
        uuid auction_id
        int coordinator_id
        bigint epoch
        enum state
        jsonb votes
    }
    cluster_events {
        bigint id PK
        text type
        int node_id
        bigint epoch
        bigint lamport
    }
```

The schema is managed by Flyway (`backend/src/main/resources/db/migration`), and Hibernate only validates it.

---

## MCP server: let an AI assistant bid

`mcp-server/` is a [Model Context Protocol](https://modelcontextprotocol.io) server, so Claude Desktop, Cursor or any MCP client can use DOAS as a tool.

| Tool | Does |
|---|---|
| `search_auctions` | Plain-English or filtered search |
| `get_auction`, `get_bid_history` | Lot details and bids |
| `estimate_price` | The AI price range |
| `place_bid` | Bid, optionally with a secret maximum |
| `watch_auction` | Add or remove from the watchlist |
| `my_activity`, `wallet` | What you're winning, balances |
| `cluster_status` | Leader, epoch, node health |

```json
{
  "mcpServers": {
    "doas": {
      "command": "node",
      "args": ["/path/to/DOAS-DC-Project/mcp-server/index.js"],
      "env": { "DOAS_URL": "http://localhost", "DOAS_USERNAME": "aarav", "DOAS_PASSWORD": "Demo@12345" }
    }
  }
}
```

See [mcp-server/README.md](mcp-server/README.md).

---

## API

All endpoints are under `/api`, return JSON, and take `Authorization: Bearer <token>` where needed. The full list is in [docs/API.md](docs/API.md).

| Area | Highlights |
|---|---|
| Auth | `POST /auth/register`, `POST /auth/login`, `GET /auth/me` |
| Auctions | `GET /auctions?q&category&status&minPrice&maxPrice&endingWithinHours&condition&sort&page`, `GET /auctions/{id}`, `POST /auctions`, `POST /auctions/{id}/bids`, `POST /auctions/{id}/buy-now` |
| Me | `/me/bids`, `/me/selling`, `/me/won`, `/me/watchlist`, `/me/wallet`, `/me/orders`, `/me/notifications` |
| Orders | `POST /orders/{id}/ship`, `/confirm`, `/dispute`, `/rate` |
| AI | `POST /ai/search`, `GET /ai/estimate/{id}`, `POST /ai/listing`, `GET /ai/recommendations`, `/agents/...` |
| Cluster | `GET /cluster/summary`, `GET /stats/public` |
| Admin | `/admin/cluster`, `/admin/cluster/election`, `/admin/cluster/nodes/{id}/fail`, `/admin/transactions`, `/admin/fraud`, `/admin/copilot`, … |

**Live updates** over STOMP at `/ws`:

| Destination | Carries |
|---|---|
| `/topic/auctions/{id}` | Price, leader, end time, status |
| `/topic/auctions/{id}/bids` | Each new bid |
| `/topic/feed` | Marketplace-wide ticker: bids, listings, sales |
| `/topic/cluster` | Elections, failures, clock syncs, 2PC decisions |
| `/user/queue/notifications` | Your outbid, won, sold and order notices |

---

## Configuration

Set these in `.env` (copy `.env.example`).

| Variable | Default | Purpose |
|---|---|---|
| `GOOGLE_AI_API_KEY` | empty | Gemini key from [AI Studio](https://aistudio.google.com/apikey). Empty means rule-based fallbacks. |
| `GEMINI_MODEL` | `gemini-3.5-flash` | Model for agents (with thinking) and as the fallback |
| `GEMINI_FAST_MODEL` | `gemini-3.5-flash-lite` | Model for interactive features |
| `JWT_SECRET` | dev value | **Change for production.** 64+ random characters. |
| `POSTGRES_PASSWORD` | `auctionpass` | Database password |
| `REDIS_PASSWORD` | empty | Set one when Redis is reachable from elsewhere |
| `CORS_ORIGINS` | `http://localhost` | Your public origin(s), comma separated |
| `WEB_PORT` | `80` | Port nginx publishes |
| `DOMAIN` | | Domain for automatic HTTPS (`tls` profile) |
| `SEED_DEMO_DATA` | `true` | Seed the demo marketplace on an empty database |

Tuning knobs (heartbeat interval, lease length, anti-snipe window, fee, rate limits) live in `backend/src/main/resources/application.yml`, and each one can be overridden with an environment variable.

---

## Deploying

On any Linux VPS with Docker (2 vCPU / 4 GB is comfortable):

```bash
git clone https://github.com/Dazaiful71/DOAS-DC-Project.git && cd DOAS-DC-Project
cp .env.example .env
# edit .env: JWT_SECRET, POSTGRES_PASSWORD, REDIS_PASSWORD, GOOGLE_AI_API_KEY,
#            DOMAIN=auction.yourdomain.com, CORS_ORIGINS=https://auction.yourdomain.com, WEB_PORT=8080
docker compose --profile tls up -d --build
```

Point the domain's A record at the server first; Caddy fetches and renews the certificate on its own. Step-by-step instructions, backups and scaling notes are in [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

### Free and permanent: Oracle Cloud Always Free

Oracle's Always Free tier includes an ARM VM with 4 cores and 24 GB of RAM, enough for the whole cluster with room to spare. After creating the VM, one command does the rest:

```bash
curl -fsSL https://raw.githubusercontent.com/Dazaiful71/DOAS-DC-Project/main/deploy/oracle-free.sh \
  | DOMAIN=yourname.duckdns.org DUCKDNS_TOKEN=... bash
```

It installs Docker, opens ports 80 and 443 in the VM's own firewall, keeps a free DuckDNS name pointed at the VM, generates random secrets and starts everything with automatic HTTPS. Then add three repository secrets and every green push to `main` redeploys itself:

```mermaid
flowchart LR
    Dev["git push main"] --> CI
    subgraph GH["GitHub Actions"]
        CI["CI<br/>45 tests on real Postgres + Redis<br/>frontend build · MCP check<br/>all Docker images"] -- "success" --> D["Deploy<br/>(skips itself until<br/>DEPLOY_HOST is set)"]
    end
    D -- "SSH: git pull,<br/>compose up --build" --> VM["Oracle Always Free VM<br/>3 nodes · Postgres · Redis<br/>nginx · Caddy · Prometheus · Grafana"]
    D -- "smoke test" --> VM
    U["Visitors"] -- "HTTPS<br/>yourname.duckdns.org" --> VM
```

| Secret | Value |
|---|---|
| `DEPLOY_HOST` | The VM's public IP |
| `DEPLOY_USER` | `ubuntu` |
| `DEPLOY_SSH_KEY` | A private key whose public half is in the VM's `~/.ssh/authorized_keys` |

The full walkthrough, including the Oracle console steps, is in [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md#free-permanent-hosting-oracle-cloud-always-free).

---

## Project layout

```
.
├── backend/                     Spring Boot service (one image, three nodes)
│   └── src/main/java/com/auction/system/
│       ├── cluster/             election, lease, heartbeats, Lamport, Berkeley, 2PC, fenced lock, RMI endpoint, event bus
│       ├── service/             BidEngine (pure rules), bids, auctions, settlement, wallet, orders, fraud, seed
│       ├── ai/                  Gemini client, schemas, listing/estimate/search, agents, copilot
│       ├── web/                 REST controllers and DTOs
│       ├── security/            JWT, rate limiting, ban cache
│       ├── ws/                  STOMP config and auth
│       └── domain/, repo/       entities and repositories
├── frontend/                    React 19 + Vite + Tailwind 4 SPA
│   └── src/{pages,components,lib}
│   └── src/test/java/…/it/      integration tests on real Postgres + Redis (Testcontainers)
├── mcp-server/                  MCP server for AI assistants
├── nginx/nginx.conf             edge: SPA, API load balancing, WebSocket, /grafana/, headers
├── monitoring/                  Prometheus scrape config, Grafana datasource + dashboard as code
├── loadtest/                    k6 bidders, chaos script, 16 SQL invariants, report generator
├── deploy/                      Caddyfile (HTTPS), oracle-free.sh (one-command free hosting)
├── .github/workflows/           CI, and deploy-on-green over SSH
├── docker-compose.yml           postgres, redis, 3 nodes, web, prometheus, grafana, caddy
├── manage.sh                    up / down / rolling / logs / reset / test
└── docs/                        API reference, deployment guide, load test report, screenshots
```

---

## Testing

Four layers, from fast and narrow to slow and brutal:

```mermaid
flowchart TB
    L4["<b>Chaos + correctness</b> · loadtest/run.sh<br/>k6 bidders, kill -9 nodes, 16 SQL invariants,<br/>every acknowledged bid checked · ~6 min"]
    L3["<b>Integration</b> · 21 tests · Testcontainers<br/>the real Spring app on real Postgres 16 and Redis 7 · ~1.5 min"]
    L2["<b>Unit</b> · 24 tests<br/>bid engine rules, Lamport clock, money, uploads, AI parsing, client IPs · ~2 s"]
    L1["<b>Build</b> · frontend, MCP server, every Docker image"]
    L4 --- L3 --- L2 --- L1
    style L4 fill:#3a1726,stroke:#ff5a7a,color:#fff
    style L3 fill:#2c2410,stroke:#e9b949,color:#fff
    style L2 fill:#13291f,stroke:#3ddc97,color:#fff
    style L1 fill:#1b1830,stroke:#8d84b5,color:#fff
```

```bash
./manage.sh test                 # all 45 backend tests in Docker, nothing to install
cd backend && mvn test           # same, with a local JDK 21 and Docker running
loadtest/run.sh                  # the chaos run
```

The integration tests start the actual application against throwaway Postgres and Redis containers and check the parts that only break for real:

| Test | What it proves |
|---|---|
| 16 threads bid on one lot at once | Ordering by fence token holds, no amount goes backwards, the counter matches the rows |
| Page views during heavy bidding | Views never fail and never overwrite the price (the bug the load test found) |
| Proxy bid defends the leader | The challenger is outbid automatically and told so |
| Late bid / early bid | A bid in the last 2 minutes adds exactly 120 s; an early one adds nothing |
| Wallet holds | A second maximum or a withdrawal can't spend money already held by a bid |
| Stale fence token | A bid carrying an old lock token is refused (`STALE_LOCK`) |
| Winner pays into escrow | Order opened, 5% fee, decision logged as `COMMITTED` with every vote |
| Close the same auction twice | The winner is charged once |
| Frozen lot | Bids are refused during a 2PC prepare and allowed again after an abort |
| Prepare from an old epoch | Rejected: a deposed leader can't settle anything |
| Coordinator dies after prepare | The participant recovers the decision from the log |
| Transaction stuck in prepare | Presumed aborted, the lot reopens |
| Metrics | Counters, timers and cluster gauges are recorded |

CI runs the 45 tests, the frontend build, the MCP server check and a full image build on every push and pull request. Things worth testing by hand are in [Break it on purpose](#break-it-on-purpose).

---

## Troubleshooting

| Symptom | Fix |
|---|---|
| `502` right after start | The nodes take about 30 s to boot. `./manage.sh status` shows when they're healthy. |
| AI cards say "From sales data" | No `GOOGLE_AI_API_KEY`, or Gemini is busy; the fallback is working. Console → Overview shows the last AI error. |
| Live updates stop | The footer shows the socket state. A reload reconnects; behind a proxy, make sure `/ws` allows WebSocket upgrades. |
| Old UI after upgrading | Hard-refresh once. The app removes the previous version's service worker by itself. |
| Want a clean slate | `./manage.sh reset` wipes the data and reseeds. |
| Port 80 is taken | Set `WEB_PORT=8080` in `.env`. |

---

## License

[MIT](LICENSE)
