import clsx from "clsx";
import { ArrowDownLeft, ArrowUpRight, Info, Wallet as WalletIcon } from "lucide-react";
import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post } from "../lib/api";
import { useAuth } from "../lib/auth";
import { dateTime, inr } from "../lib/format";
import { Container } from "../components/Layout";
import { Button, Empty, Modal, PageLoader } from "../components/ui";

const TYPE = { DEPOSIT: "Top-up", WITHDRAW: "Withdrawal", WELCOME: "Welcome credit", PURCHASE: "Auction won", SALE: "Item sold", FEE: "Platform fee", REFUND: "Refund" };

export default function WalletPage() {
  const qc = useQueryClient();
  const { refresh } = useAuth();
  const { data, isLoading } = useQuery({ queryKey: ["wallet"], queryFn: () => api("/api/me/wallet") });
  const [mode, setMode] = useState(null);
  const [amount, setAmount] = useState("");
  const m = useMutation({
    mutationFn: () => post(`/api/me/wallet/${mode}`, { amount: Number(amount) }),
    onSuccess: (w) => { qc.setQueryData(["wallet"], w); refresh(); toast.success(mode === "deposit" ? `Added ${inr(amount)}` : `Withdrew ${inr(amount)}`); setMode(null); setAmount(""); },
    onError: (e) => toast.error(e.message),
  });
  if (isLoading) return <PageLoader />;
  return (
    <Container className="pt-10 max-w-4xl">
      <h1 className="text-4xl sm:text-5xl font-bold">Wallet</h1>
      <p className="text-mist mt-2 flex items-center gap-2"><Info className="size-4" />Demo money: top-ups are simulated, no real payment is taken.</p>

      <div className="mt-8 grid sm:grid-cols-3 gap-4">
        <div className="panel p-6 sm:col-span-1 bg-gradient-to-br from-brass/15 to-velvet border-brass/30">
          <div className="text-[13px] text-mist">Available to bid</div>
          <div className="price text-4xl mt-1">{inr(data.available)}</div>
        </div>
        <div className="panel p-6"><div className="text-[13px] text-mist">Total balance</div><div className="font-display num text-3xl font-semibold mt-1">{inr(data.balance)}</div></div>
        <div className="panel p-6">
          <div className="text-[13px] text-mist">Held by winning bids</div>
          <div className="font-display num text-3xl font-semibold mt-1">{inr(data.held)}</div>
          <p className="text-xs text-haze mt-1">Released the moment you're outbid.</p>
        </div>
      </div>
      <div className="mt-4 flex gap-3">
        <Button onClick={() => setMode("deposit")}><ArrowDownLeft className="size-4" />Add money</Button>
        <Button variant="ghost" onClick={() => setMode("withdraw")}><ArrowUpRight className="size-4" />Withdraw</Button>
      </div>

      <h2 className="text-2xl font-semibold mt-12 mb-4">Activity</h2>
      {data.transactions.length === 0 ? <Empty icon={WalletIcon} title="No activity yet" /> : (
        <div className="panel divide-y divide-seam/60">
          {data.transactions.map((t) => (
            <div key={t.id} className="flex items-center justify-between gap-4 px-5 py-3.5">
              <div className="min-w-0">
                <div className="font-medium">{TYPE[t.type] ?? t.type}</div>
                <div className="text-[13px] text-haze truncate">{t.reference} — {dateTime(t.createdAt)}</div>
              </div>
              <div className="text-right shrink-0">
                <div className={clsx("num font-semibold", Number(t.amount) >= 0 ? "text-win" : "text-paper")}>{Number(t.amount) >= 0 ? "+" : "−"}{inr(Math.abs(t.amount))}</div>
                <div className="text-xs text-haze num">{inr(t.balanceAfter)}</div>
              </div>
            </div>
          ))}
        </div>
      )}

      <Modal open={!!mode} onClose={() => setMode(null)} title={mode === "deposit" ? "Add money" : "Withdraw"}>
        <form onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
          <div className="relative">
            <span className="absolute left-3.5 top-1/2 -translate-y-1/2 text-mist">₹</span>
            <input autoFocus className="field pl-8 h-12 text-lg num" inputMode="numeric" value={amount} onChange={(e) => setAmount(e.target.value.replace(/\D/g, ""))} aria-label="Amount" />
          </div>
          {mode === "deposit" && <div className="flex gap-2 mt-3">{[5000, 25000, 100000].map((v) => <button type="button" key={v} className="chip border border-seam text-mist hover:text-paper num" onClick={() => setAmount(String(v))}>{inr(v)}</button>)}</div>}
          {mode === "withdraw" && <p className="text-sm text-haze mt-2">You can withdraw up to {inr(data.available)}.</p>}
          <Button type="submit" className="w-full mt-5" loading={m.isPending} disabled={!amount}>{mode === "deposit" ? "Add" : "Withdraw"} {amount ? inr(amount) : ""}</Button>
        </form>
      </Modal>
    </Container>
  );
}
