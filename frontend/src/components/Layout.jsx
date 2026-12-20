import clsx from "clsx";
import { AnimatePresence, motion } from "framer-motion";
import { Bell, ChevronDown, Gavel, LayoutDashboard, LogOut, Menu, Package, Search, Shield, Sparkles, User, Wallet, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { Link, NavLink, Outlet, useLocation, useNavigate } from "react-router-dom";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post } from "../lib/api";
import { useAuth } from "../lib/auth";
import { ago, inr } from "../lib/format";
import { useSocketStatus, useTopic } from "../lib/socket";
import { Avatar, Button } from "./ui";

export function Logo({ className }) {
  return (
    <Link to="/" className={clsx("flex items-center gap-2 group", className)} aria-label="DOAS home">
      <span className="grid place-items-center size-8 rounded-[10px] bg-brass text-ink rotate-[-8deg] group-hover:rotate-0 transition-transform">
        <Gavel className="size-[18px]" strokeWidth={2.4} />
      </span>
      <span className="font-display text-[22px] font-bold tracking-tight leading-none">doas</span>
    </Link>
  );
}

function HeaderSearch() {
  const [q, setQ] = useState("");
  const nav = useNavigate();
  return (
    <form className="relative hidden md:block flex-1 max-w-md" onSubmit={(e) => { e.preventDefault(); if (q.trim()) nav(`/explore?ai=${encodeURIComponent(q.trim())}`); }}>
      <Sparkles className="absolute left-3.5 top-1/2 -translate-y-1/2 size-4 text-brass" />
      <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Try “film cameras under 10k ending today”"
        className="field pl-10 h-10 rounded-full bg-velvet/80" aria-label="Search auctions in plain words" />
    </form>
  );
}

function NotificationBell() {
  const qc = useQueryClient();
  const nav = useNavigate();
  const [open, setOpen] = useState(false);
  const ref = useRef(null);
  const { data } = useQuery({ queryKey: ["notifications"], queryFn: () => api("/api/me/notifications"), refetchInterval: 60_000 });
  useTopic("/user/queue/notifications", (n) => {
    qc.invalidateQueries({ queryKey: ["notifications"] });
    qc.invalidateQueries({ queryKey: ["me"] });
    for (const key of ["my-bids", "my-won", "my-selling", "my-watch", "my-agents", "orders", "wallet"]) qc.invalidateQueries({ queryKey: [key] });
    const style = n.type === "OUTBID" ? toast.error : n.type === "WON" || n.type === "SOLD" ? toast.success : toast;
    style(n.title, { description: n.body, action: n.link ? { label: "View", onClick: () => nav(n.link) } : undefined });
  });
  useEffect(() => {
    const close = (e) => ref.current && !ref.current.contains(e.target) && setOpen(false);
    document.addEventListener("mousedown", close);
    return () => document.removeEventListener("mousedown", close);
  }, []);
  const unread = data?.unread ?? 0;
  return (
    <div className="relative" ref={ref}>
      <button onClick={() => setOpen((o) => !o)} className="relative grid place-items-center size-10 rounded-full hover:bg-plush" aria-label={`Notifications, ${unread} unread`}>
        <Bell className="size-5" />
        {unread > 0 && <span className="absolute top-1.5 right-1.5 min-w-4 h-4 px-1 rounded-full bg-live text-[10px] font-bold grid place-items-center num">{unread > 9 ? "9+" : unread}</span>}
      </button>
      <AnimatePresence>
        {open && (
          <motion.div initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -6 }}
            className="absolute right-0 mt-2 w-[22rem] max-w-[calc(100vw-2rem)] panel bg-velvet shadow-2xl overflow-hidden z-50">
            <div className="flex items-center justify-between px-4 py-3 border-b border-seam">
              <span className="font-semibold">Notifications</span>
              {unread > 0 && <button className="text-[13px] link" onClick={async () => { await post("/api/me/notifications/read-all"); qc.invalidateQueries({ queryKey: ["notifications"] }); }}>Mark all read</button>}
            </div>
            <div className="max-h-[26rem] overflow-y-auto">
              {(data?.items ?? []).length === 0 && <p className="p-6 text-center text-mist text-sm">Outbid alerts, wins and sales show up here.</p>}
              {(data?.items ?? []).map((n) => (
                <button key={n.id} onClick={() => { setOpen(false); post(`/api/me/notifications/${n.id}/read`).then(() => qc.invalidateQueries({ queryKey: ["notifications"] })); if (n.link) nav(n.link); }}
                  className={clsx("w-full text-left px-4 py-3 border-b border-seam/60 hover:bg-plush/60 flex gap-3", !n.read && "bg-plush/30")}>
                  <span className={clsx("mt-1.5 size-2 rounded-full shrink-0", n.read ? "bg-transparent" : n.type === "OUTBID" ? "bg-live" : "bg-brass")} />
                  <span className="min-w-0">
                    <span className="block text-sm font-medium">{n.title}</span>
                    <span className="block text-[13px] text-mist line-clamp-2">{n.body}</span>
                    <span className="block text-xs text-haze mt-0.5">{ago(n.createdAt)}</span>
                  </span>
                </button>
              ))}
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}

function UserMenu({ user, logout }) {
  const [open, setOpen] = useState(false);
  const ref = useRef(null);
  const loc = useLocation();
  useEffect(() => setOpen(false), [loc.pathname]);
  useEffect(() => {
    const close = (e) => ref.current && !ref.current.contains(e.target) && setOpen(false);
    document.addEventListener("mousedown", close);
    return () => document.removeEventListener("mousedown", close);
  }, []);
  const items = [
    { to: "/dashboard", icon: LayoutDashboard, label: "My auctions" },
    { to: "/orders", icon: Package, label: "Orders" },
    { to: "/wallet", icon: Wallet, label: "Wallet" },
    { to: `/users/${user.id}`, icon: User, label: "Public profile" },
    ...(user.role === "ADMIN" ? [{ to: "/admin", icon: Shield, label: "Admin console" }] : []),
  ];
  return (
    <div className="relative" ref={ref}>
      <button onClick={() => setOpen((o) => !o)} className="flex items-center gap-2 rounded-full pl-1 pr-2 py-1 hover:bg-plush" aria-label="Account menu">
        <Avatar user={user} /><ChevronDown className="size-4 text-haze hidden sm:block" />
      </button>
      <AnimatePresence>
        {open && (
          <motion.div initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -6 }}
            className="absolute right-0 mt-2 w-60 panel bg-velvet shadow-2xl p-1.5 z-50">
            <div className="px-3 py-2.5">
              <div className="font-semibold truncate">{user.displayName}</div>
              <div className="text-[13px] text-haze truncate">@{user.username}</div>
            </div>
            {items.map((i) => (
              <Link key={i.to} to={i.to} className="flex items-center gap-2.5 px-3 py-2 rounded-lg text-sm hover:bg-plush"><i.icon className="size-4 text-mist" />{i.label}</Link>
            ))}
            <button onClick={logout} className="w-full flex items-center gap-2.5 px-3 py-2 rounded-lg text-sm hover:bg-plush text-live"><LogOut className="size-4" />Log out</button>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}

function Header() {
  const { user, logout } = useAuth();
  const [mobile, setMobile] = useState(false);
  const loc = useLocation();
  useEffect(() => setMobile(false), [loc.pathname]);
  const nav = [{ to: "/explore", label: "Explore" }, { to: "/sell", label: "Sell" }, { to: "/cluster", label: "Cluster" }, ...(user?.role === "ADMIN" ? [{ to: "/admin", label: "Console" }] : [])];
  return (
    <header className="sticky top-0 z-40 border-b border-seam/60 bg-ink/80 backdrop-blur-xl">
      <div className="mx-auto max-w-[1360px] px-4 sm:px-6 h-16 flex items-center gap-4 sm:gap-6">
        <Logo />
        <nav className="hidden md:flex items-center gap-1">
          {nav.map((n) => (
            <NavLink key={n.to} to={n.to} className={({ isActive }) => clsx("px-3 py-2 rounded-lg text-sm font-medium transition-colors", isActive ? "text-paper bg-plush" : "text-mist hover:text-paper")}>{n.label}</NavLink>
          ))}
        </nav>
        <HeaderSearch />
        <div className="ml-auto flex items-center gap-1.5 sm:gap-2">
          {user ? (
            <>
              <Link to="/wallet" className="hidden sm:flex items-center gap-2 h-9 px-3 rounded-full border border-seam hover:border-brass/60 text-sm" title="Available to bid">
                <Wallet className="size-4 text-brass" /><span className="num font-semibold">{inr(user.available)}</span>
              </Link>
              <NotificationBell />
              <UserMenu user={user} logout={logout} />
            </>
          ) : (
            <>
              <Link to="/login" className="text-sm font-medium text-mist hover:text-paper px-3 py-2">Log in</Link>
              <Link to="/register"><Button size="sm">Join and get ₹25,000</Button></Link>
            </>
          )}
          <button className="md:hidden grid place-items-center size-10" onClick={() => setMobile((m) => !m)} aria-label="Menu">{mobile ? <X /> : <Menu />}</button>
        </div>
      </div>
      {mobile && (
        <div className="md:hidden border-t border-seam px-4 py-3 space-y-1">
          <HeaderSearchMobile />
          {nav.map((n) => <Link key={n.to} to={n.to} className="block px-3 py-2 rounded-lg hover:bg-plush">{n.label}</Link>)}
        </div>
      )}
    </header>
  );
}

function HeaderSearchMobile() {
  const [q, setQ] = useState("");
  const nav = useNavigate();
  return (
    <form className="relative mb-2" onSubmit={(e) => { e.preventDefault(); if (q.trim()) nav(`/explore?ai=${encodeURIComponent(q.trim())}`); }}>
      <Search className="absolute left-3.5 top-1/2 -translate-y-1/2 size-4 text-haze" />
      <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search in plain words" className="field pl-10" />
    </form>
  );
}

function ClusterStrip() {
  const status = useSocketStatus();
  const { data } = useQuery({ queryKey: ["cluster-summary"], queryFn: () => api("/api/cluster/summary"), refetchInterval: 5000 });
  return (
    <div className="flex flex-wrap items-center gap-x-5 gap-y-2 text-[13px] text-haze">
      <span className="flex items-center gap-2">
        <span className={clsx("size-2 rounded-full", status === "live" ? "bg-win animate-pulse-dot" : "bg-live")} />
        {status === "live" ? "Live updates on" : "Reconnecting live updates"}
      </span>
      {data && (
        <span className="flex items-center gap-1.5">
          Cluster
          {data.nodes.map((n) => (
            <span key={n.id} title={`Node ${n.id}${n.leader ? ", coordinator" : ""}${n.alive ? "" : ", down"}`}
              className={clsx("chip py-0.5 px-2 num", !n.alive ? "bg-live/15 text-live" : n.leader ? "bg-brass/15 text-brass" : "bg-plush text-mist", n.id === data.servedBy && "ring-1 ring-paper/40")}>
              N{n.id}{n.leader && " ★"}
            </span>
          ))}
          <span className="ml-1">epoch {data.epoch}, you were served by node {data.servedBy}</span>
        </span>
      )}
    </div>
  );
}

function Footer() {
  return (
    <footer className="border-t border-seam/60 mt-24">
      <div className="mx-auto max-w-[1360px] px-4 sm:px-6 py-10 grid gap-8 md:grid-cols-[1.2fr_1fr_1fr_1fr]">
        <div>
          <Logo />
          <p className="text-mist text-sm mt-3 max-w-xs">Live auctions run by a fault-tolerant cluster. Bids are ordered, fenced and settled with two-phase commit, so every hammer price is final.</p>
        </div>
        <div className="text-sm space-y-2">
          <div className="text-paper font-medium">Buy</div>
          <Link className="block text-mist hover:text-paper" to="/explore">Browse live lots</Link>
          <Link className="block text-mist hover:text-paper" to="/explore?endingWithinHours=6">Ending soon</Link>
          <Link className="block text-mist hover:text-paper" to="/dashboard">Your bids</Link>
        </div>
        <div className="text-sm space-y-2">
          <div className="text-paper font-medium">Sell</div>
          <Link className="block text-mist hover:text-paper" to="/sell">List an item</Link>
          <Link className="block text-mist hover:text-paper" to="/orders">Orders and escrow</Link>
          <Link className="block text-mist hover:text-paper" to="/wallet">Wallet</Link>
        </div>
        <div className="text-sm space-y-2">
          <div className="text-paper font-medium">How it works</div>
          <Link className="block text-mist hover:text-paper" to="/how-it-works">Proxy bidding and anti-sniping</Link>
          <Link className="block text-mist hover:text-paper" to="/cluster">Watch the cluster live</Link>
        </div>
      </div>
      <div className="mx-auto max-w-[1360px] px-4 sm:px-6 py-5 border-t border-seam/60">
        <ClusterStrip />
      </div>
    </footer>
  );
}

export function Layout() {
  const loc = useLocation();
  useEffect(() => { window.scrollTo(0, 0); }, [loc.pathname]);
  return (
    <div className="min-h-screen flex flex-col">
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 z-50 bg-brass text-ink px-3 py-2 rounded-lg">Skip to content</a>
      <Header />
      <main id="main" className="flex-1"><Outlet /></main>
      <Footer />
    </div>
  );
}

export function Container({ className, children }) {
  return <div className={clsx("mx-auto max-w-[1360px] px-4 sm:px-6", className)}>{children}</div>;
}
