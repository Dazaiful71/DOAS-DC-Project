import { Scale } from "lucide-react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post } from "../../lib/api";
import { dateTime, inr } from "../../lib/format";
import { Button, Empty } from "../../components/ui";
import { Head } from "./Admin";

export default function Disputes() {
  const qc = useQueryClient();
  const { data } = useQuery({ queryKey: ["admin-disputes"], queryFn: () => api("/api/admin/disputes") });
  const m = useMutation({
    mutationFn: ({ id, outcome }) => post(`/api/admin/orders/${id}/resolve`, { outcome, note: outcome === "REFUND" ? "Refunded after review" : "Released to seller after review" }),
    onSuccess: (_, v) => { qc.invalidateQueries({ queryKey: ["admin-disputes"] }); toast.success(v.outcome === "REFUND" ? "Buyer refunded" : "Funds released to seller"); },
    onError: (e) => toast.error(e.message),
  });
  return (
    <>
      <Head title="Disputes" sub="Funds stay in escrow until you decide." />
      {!data?.length ? <Empty icon={Scale} title="No open disputes" /> : (
        <div className="space-y-3">
          {data.map((o) => (
            <div key={o.id} className="panel p-5 flex flex-wrap gap-4 justify-between">
              <div className="min-w-0">
                <div className="font-semibold">{o.auctionTitle}</div>
                <div className="text-sm text-mist">{o.buyer?.displayName} bought from {o.seller?.displayName} for <span className="price">{inr(o.amount)}</span>, {dateTime(o.createdAt)}</div>
                <p className="text-sm text-live mt-2">“{o.note}”</p>
              </div>
              <div className="flex gap-2 items-start">
                <Button size="sm" variant="soft" onClick={() => m.mutate({ id: o.id, outcome: "REFUND" })}>Refund buyer</Button>
                <Button size="sm" variant="ghost" onClick={() => m.mutate({ id: o.id, outcome: "RELEASE" })}>Pay seller</Button>
              </div>
            </div>
          ))}
        </div>
      )}
    </>
  );
}
