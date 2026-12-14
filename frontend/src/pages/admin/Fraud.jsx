import clsx from "clsx";
import { Radar, ShieldAlert, Sparkles } from "lucide-react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post } from "../../lib/api";
import { ago } from "../../lib/format";
import { Avatar, Button, Empty } from "../../components/ui";
import { Head } from "./Admin";

const KIND = { SHILL: "Possible shill bidding", SAME_IP: "Bidder and seller share an IP", BURST: "Bot-like bidding speed" };

export default function Fraud() {
  const qc = useQueryClient();
  const { data } = useQuery({ queryKey: ["admin-fraud"], queryFn: () => api("/api/admin/fraud") });
  const scan = useMutation({ mutationFn: () => post("/api/admin/fraud/scan"), onSuccess: (r) => { qc.setQueryData(["admin-fraud"], r); toast.success("Scan complete"); } });
  const explain = useMutation({ mutationFn: (id) => post(`/api/admin/fraud/${id}/explain`), onSuccess: () => qc.invalidateQueries({ queryKey: ["admin-fraud"] }), onError: (e) => toast.error(e.message) });
  const status = useMutation({
    mutationFn: ({ id, s }) => post(`/api/admin/fraud/${id}/status/${s}`),
    onSuccess: (_, v) => { qc.invalidateQueries({ queryKey: ["admin-fraud"] }); toast.success(v.s === "CONFIRMED" ? "Confirmed. The account is suspended." : "Dismissed"); },
  });
  return (
    <>
      <Head title="Trust & safety" sub="Rule-based scoring over bidding patterns, with Gemini explaining each case in plain words.">
        <Button size="sm" variant="soft" loading={scan.isPending} onClick={() => scan.mutate()}><Radar className="size-4" />Scan now</Button>
      </Head>
      {!data?.length ? <Empty icon={ShieldAlert} title="No flags">Run a scan to check bidding patterns across the marketplace.</Empty> : (
        <div className="space-y-4">
          {data.map((f) => (
            <div key={f.id} className={clsx("panel p-5", f.status !== "OPEN" && "opacity-60")}>
              <div className="flex flex-wrap items-start justify-between gap-4">
                <div>
                  <div className="font-semibold">{KIND[f.kind] ?? f.kind}</div>
                  <div className="text-sm text-mist mt-1 flex flex-wrap items-center gap-x-4 gap-y-1">
                    {f.user && <span className="flex items-center gap-1.5"><Avatar user={f.user} size="size-5" />@{f.user.username}</span>}
                    {f.seller && <span className="flex items-center gap-1.5">with seller <Avatar user={f.seller} size="size-5" />@{f.seller.username}</span>}
                    <span className="text-haze">{ago(f.updatedAt)}</span>
                  </div>
                </div>
                <div className="text-right">
                  <div className={clsx("font-display num text-3xl font-bold", f.score >= 70 ? "text-live" : f.score >= 45 ? "text-brass" : "text-mist")}>{f.score}</div>
                  <div className="text-[12px] text-haze">risk score</div>
                </div>
              </div>
              <div className="mt-3 h-1.5 rounded-full bg-plush overflow-hidden"><div className={clsx("h-full rounded-full", f.score >= 70 ? "bg-live" : "bg-brass")} style={{ width: `${f.score}%` }} /></div>
              <ul className="mt-3 text-sm text-mist list-disc pl-5 space-y-0.5">{f.reasons.map((r) => <li key={r}>{r}</li>)}</ul>
              {f.aiExplanation && <div className="mt-3 rounded-xl bg-sky/10 border border-sky/20 p-3 text-sm flex gap-2"><Sparkles className="size-4 text-sky shrink-0 mt-0.5" /><span>{f.aiExplanation}</span></div>}
              {f.status === "OPEN" ? (
                <div className="flex flex-wrap gap-2 mt-4">
                  <Button size="sm" variant="soft" loading={explain.isPending && explain.variables === f.id} onClick={() => explain.mutate(f.id)}><Sparkles className="size-3.5" />{f.aiExplanation ? "Re-explain" : "Explain with AI"}</Button>
                  <Button size="sm" variant="danger" onClick={() => status.mutate({ id: f.id, s: "CONFIRMED" })}>Confirm and suspend</Button>
                  <Button size="sm" variant="ghost" onClick={() => status.mutate({ id: f.id, s: "DISMISSED" })}>Dismiss</Button>
                </div>
              ) : <p className="text-sm text-haze mt-3">{f.status.toLowerCase()}</p>}
            </div>
          ))}
        </div>
      )}
    </>
  );
}
