#!/usr/bin/env node
// MCP server for DOAS: exposes the marketplace to any MCP client (Claude Desktop, IDEs, agents).
// Configure with DOAS_URL (default http://localhost) and either DOAS_TOKEN or DOAS_USERNAME + DOAS_PASSWORD.
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";

const BASE = (process.env.DOAS_URL || "http://localhost").replace(/\/$/, "");
let token = process.env.DOAS_TOKEN || null;

async function login() {
  const login = process.env.DOAS_USERNAME, password = process.env.DOAS_PASSWORD;
  if (!login || !password) throw new Error("Set DOAS_TOKEN or DOAS_USERNAME and DOAS_PASSWORD to use account tools.");
  const r = await fetch(`${BASE}/api/auth/login`, {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ login, password }),
  });
  if (!r.ok) throw new Error(`Login failed (${r.status})`);
  token = (await r.json()).token;
}

async function api(path, { method = "GET", body, auth = false } = {}) {
  if (auth && !token) await login();
  const send = () => fetch(`${BASE}${path}`, {
    method,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  let r = await send();
  if (r.status === 401 && auth && process.env.DOAS_USERNAME) { await login(); r = await send(); }
  const text = await r.text();
  const data = text ? JSON.parse(text) : null;
  if (!r.ok) throw new Error(data?.message || `${r.status} ${r.statusText}`);
  return data;
}

const inr = (v) => v == null ? "-" : "₹" + Number(v).toLocaleString("en-IN");
const left = (iso) => {
  const s = Math.max(0, Math.round((new Date(iso) - Date.now()) / 1000));
  if (s === 0) return "ended";
  const d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60);
  return d ? `${d}d ${h}h` : h ? `${h}h ${m}m` : `${m}m ${s % 60}s`;
};
const line = (a) => `- ${a.title} | ${inr(a.currentPrice)} | ${a.bidCount} bids | ${left(a.endTime)} left | id ${a.id}`;
const ok = (text) => ({ content: [{ type: "text", text }] });
const fail = (e) => ({ content: [{ type: "text", text: `Error: ${e.message}` }], isError: true });
const safe = (fn) => async (args) => { try { return await fn(args); } catch (e) { return fail(e); } };

const server = new McpServer({ name: "doas-auctions", version: "1.0.0" });

server.registerTool("search_auctions", {
  title: "Search auctions",
  description: "Search live auctions. Use plain language (e.g. 'sneakers under 20k ending soon'); the marketplace AI turns it into filters.",
  inputSchema: { query: z.string().min(2).describe("What the user is looking for") },
}, safe(async ({ query }) => {
  const r = await api("/api/ai/search", { method: "POST", body: { query } });
  const items = r.results.items;
  return ok(`${r.explanation}\n${items.length ? items.map(line).join("\n") : "No live auctions match."}`);
}));

server.registerTool("get_auction", {
  title: "Get auction",
  description: "Full details of one auction, including price, minimum next bid, reserve, buy-now and time left.",
  inputSchema: { auctionId: z.string().uuid() },
}, safe(async ({ auctionId }) => {
  const a = await api(`/api/auctions/${auctionId}`, { auth: !!(token || process.env.DOAS_USERNAME) });
  return ok([
    `${a.title} (${a.categoryLabel}, ${a.condition})`,
    `Status: ${a.status}, ends in ${left(a.endTime)}${a.extensionCount ? ` (extended ${a.extensionCount}x by late bids)` : ""}`,
    `Current price: ${inr(a.currentPrice)} from ${a.bidCount} bids${a.leaderName ? `, leading: ${a.leaderName}` : ""}`,
    a.minNextBid ? `Minimum next bid: ${inr(a.minNextBid)}` : null,
    a.hasReserve ? `Reserve: ${a.reserveMet ? "met" : "not met yet"}` : null,
    a.buyNowPrice ? `Buy now: ${inr(a.buyNowPrice)}` : null,
    a.myStatus ? `You are: ${a.myStatus}${a.myMaxBid ? ` (your max ${inr(a.myMaxBid)})` : ""}` : null,
    `Seller: ${a.seller?.displayName} (${a.seller?.ratingAvg}★ from ${a.seller?.ratingCount})`,
    "", a.description,
  ].filter((x) => x !== null).join("\n"));
}));

server.registerTool("get_bid_history", {
  title: "Bid history",
  description: "Recent bids on an auction, newest first, with the Lamport timestamp and the cluster node that accepted each bid.",
  inputSchema: { auctionId: z.string().uuid(), limit: z.number().int().min(1).max(100).default(20) },
}, safe(async ({ auctionId, limit }) => {
  const bids = await api(`/api/auctions/${auctionId}/bids?limit=${limit}`);
  return ok(bids.length ? bids.map((b) => `- ${inr(b.amount)} by ${b.bidderName} (${b.kind}) at ${b.createdAt}, L=${b.lamport}, node ${b.nodeId}`).join("\n") : "No bids yet.");
}));

server.registerTool("estimate_price", {
  title: "Estimate price",
  description: "AI estimate of the likely final price of an auction, based on comparable sales on the marketplace.",
  inputSchema: { auctionId: z.string().uuid() },
}, safe(async ({ auctionId }) => {
  const e = await api(`/api/ai/estimate/${auctionId}`);
  return ok(e.low ? `Likely ${inr(e.low)} to ${inr(e.high)} (best guess ${inr(e.suggested)}). ${e.rationale}` : e.rationale);
}));

server.registerTool("place_bid", {
  title: "Place bid",
  description: "Place a bid for the signed-in user. Optionally give maxAmount for proxy bidding: the system bids for you up to that amount. Always confirm the amount with the user first.",
  inputSchema: {
    auctionId: z.string().uuid(),
    amount: z.number().positive().describe("Bid amount in INR, at least the minimum next bid"),
    maxAmount: z.number().positive().optional().describe("Secret maximum for automatic proxy bidding"),
  },
  annotations: { destructiveHint: false, idempotentHint: false },
}, safe(async ({ auctionId, amount, maxAmount }) => {
  const r = await api(`/api/auctions/${auctionId}/bids`, { method: "POST", auth: true, body: { amount, maxAmount } });
  return ok(`${r.message}\nPrice is now ${inr(r.auction.currentPrice)}; ${r.leading ? "you are winning" : "you are not winning"}.`);
}));

server.registerTool("watch_auction", {
  title: "Watch auction",
  description: "Add an auction to (or remove it from) the user's watchlist.",
  inputSchema: { auctionId: z.string().uuid(), watch: z.boolean().default(true) },
}, safe(async ({ auctionId, watch }) => {
  const a = await api(`/api/auctions/${auctionId}/watch`, { method: watch ? "POST" : "DELETE", auth: true });
  return ok(`${watch ? "Watching" : "Stopped watching"} ${a.title}.`);
}));

server.registerTool("my_activity", {
  title: "My activity",
  description: "Auctions the user is bidding on (with winning/outbid status), their watchlist and unread notifications.",
  inputSchema: {},
}, safe(async () => {
  const [bids, watch, notes] = await Promise.all([api("/api/me/bids", { auth: true }), api("/api/me/watchlist", { auth: true }), api("/api/me/notifications", { auth: true })]);
  return ok([
    "Bidding:", ...(bids.length ? bids.map((a) => `${line(a)} | ${a.myStatus}`) : ["- nothing yet"]),
    "", "Watchlist:", ...(watch.length ? watch.map(line) : ["- empty"]),
    "", `Notifications (${notes.unread} unread):`, ...notes.items.slice(0, 8).map((n) => `- ${n.read ? "" : "[new] "}${n.title}: ${n.body}`),
  ].join("\n"));
}));

server.registerTool("wallet", {
  title: "Wallet",
  description: "Wallet balance, funds held by leading bids, and what is available to bid with (simulated currency).",
  inputSchema: {},
}, safe(async () => {
  const w = await api("/api/me/wallet", { auth: true });
  return ok(`Balance ${inr(w.balance)}, held by leading bids ${inr(w.held)}, available ${inr(w.available)}.`);
}));

server.registerTool("cluster_status", {
  title: "Cluster status",
  description: "Which auction nodes are alive and which one is the elected coordinator.",
  inputSchema: {},
}, safe(async () => {
  const c = await api("/api/cluster/summary");
  return ok(`Coordinator: node ${c.leaderId} (epoch ${c.epoch})${c.electing ? ", election in progress" : ""}\n` +
    c.nodes.map((n) => `- node ${n.id}: ${n.alive ? "up" : "down"}${n.leader ? " (leader)" : ""}`).join("\n"));
}));

await server.connect(new StdioServerTransport());
