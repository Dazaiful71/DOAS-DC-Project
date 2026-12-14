import { useState } from "react";
import { Link, Navigate, useNavigate, useSearchParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { toast } from "sonner";
import { api } from "../lib/api";
import { useAuth } from "../lib/auth";
import { inr } from "../lib/format";
import { Logo } from "../components/Layout";
import { Button } from "../components/ui";

const DEMO = [
  { login: "aarav", password: "Demo@12345", label: "Bidder" },
  { login: "priya", password: "Demo@12345", label: "Seller" },
  { login: "admin", password: "Admin@12345", label: "Admin" },
];

export default function AuthPage({ mode }) {
  const { user, login, register } = useAuth();
  const nav = useNavigate();
  const [params] = useSearchParams();
  const next = params.get("next") || "/";
  const [f, setF] = useState({ login: "", password: "", username: "", email: "", displayName: "" });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const lots = useQuery({ queryKey: ["auth-lots"], queryFn: () => api("/api/auctions?sort=popular&size=6") });
  if (user) return <Navigate to={next} replace />;

  const submit = async (e, creds) => {
    e?.preventDefault();
    setBusy(true); setError(null);
    try {
      if (mode === "login" || creds) await login(creds?.login ?? f.login, creds?.password ?? f.password);
      else { await register({ username: f.username, email: f.email, password: f.password, displayName: f.displayName }); toast.success("Welcome! ₹25,000 of demo credit is in your wallet."); }
      nav(next, { replace: true });
    } catch (err) { setError(err.message); } finally { setBusy(false); }
  };
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });

  return (
    <div className="min-h-screen grid lg:grid-cols-[1fr_1.1fr]">
      <div className="flex flex-col px-6 sm:px-12 py-8">
        <Logo />
        <div className="flex-1 flex items-center">
          <div className="w-full max-w-sm mx-auto py-12">
            <h1 className="text-4xl font-bold">{mode === "login" ? "Welcome back" : "Start bidding"}</h1>
            <p className="text-mist mt-2">{mode === "login" ? "Log in to bid, sell and track your lots." : "Free to join. We add ₹25,000 of demo credit so you can bid right away."}</p>
            <form className="mt-8 space-y-4" onSubmit={submit}>
              {mode === "register" ? (
                <>
                  <div><label className="label" htmlFor="u">Username</label><input id="u" className="field" required pattern="[a-zA-Z0-9_.]{3,24}" title="3-24 letters, numbers, _ or ." value={f.username} onChange={set("username")} autoComplete="username" /></div>
                  <div><label className="label" htmlFor="n">Your name</label><input id="n" className="field" value={f.displayName} onChange={set("displayName")} autoComplete="name" /></div>
                  <div><label className="label" htmlFor="e">Email</label><input id="e" type="email" className="field" required value={f.email} onChange={set("email")} autoComplete="email" /></div>
                </>
              ) : (
                <div><label className="label" htmlFor="l">Username or email</label><input id="l" className="field" required value={f.login} onChange={set("login")} autoComplete="username" /></div>
              )}
              <div><label className="label" htmlFor="p">Password</label><input id="p" type="password" className="field" required minLength={mode === "register" ? 8 : 1} value={f.password} onChange={set("password")} autoComplete={mode === "login" ? "current-password" : "new-password"} />
                {mode === "register" && <p className="text-xs text-haze mt-1">At least 8 characters.</p>}</div>
              {error && <p className="text-sm text-live" role="alert">{error}</p>}
              <Button type="submit" size="lg" className="w-full" loading={busy}>{mode === "login" ? "Log in" : "Create account"}</Button>
            </form>
            <p className="text-sm text-mist mt-6">
              {mode === "login" ? <>New here? <Link to={`/register?next=${encodeURIComponent(next)}`} className="link">Create an account</Link></> : <>Already have an account? <Link to={`/login?next=${encodeURIComponent(next)}`} className="link">Log in</Link></>}
            </p>
            {mode === "login" && (
              <div className="mt-10 pt-6 border-t border-seam">
                <p className="text-[13px] text-haze mb-3">Exploring the demo? Jump in as:</p>
                <div className="flex gap-2">
                  {DEMO.map((d) => <Button key={d.login} size="sm" variant="ghost" disabled={busy} onClick={() => submit(null, d)}>{d.label}</Button>)}
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
      <div className="hidden lg:block relative overflow-hidden bg-velvet border-l border-seam">
        <div className="absolute inset-0 grid grid-cols-2 gap-4 p-6 rotate-[-6deg] scale-110 opacity-90">
          {(lots.data?.items ?? []).map((a, i) => (
            <div key={a.id} className={`relative rounded-3xl overflow-hidden ${i % 2 ? "translate-y-16" : ""}`}>
              <img src={a.imageUrls?.[0]?.replace("w=1200", "w=700")} alt="" className="w-full aspect-[4/5] object-cover" />
              <div className="absolute inset-x-0 bottom-0 p-4 bg-gradient-to-t from-ink/90 to-transparent">
                <div className="text-sm text-mist truncate">{a.title}</div>
                <div className="price text-2xl">{inr(a.currentPrice)}</div>
              </div>
            </div>
          ))}
        </div>
        <div className="absolute inset-0 bg-gradient-to-r from-ink/60 via-transparent to-transparent" />
      </div>
    </div>
  );
}
