import { Check, Gavel, X } from "lucide-react";
import { Link } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post } from "../../lib/api";
import { ago, inr } from "../../lib/format";
import { Button, Empty } from "../../components/ui";
import { Head } from "./Admin";

export default function Moderation() {
  const qc = useQueryClient();
  const { data } = useQuery({ queryKey: ["admin-mod"], queryFn: () => api("/api/admin/moderation") });
  const m = useMutation({
    mutationFn: ({ id, decision }) => post(`/api/admin/auctions/${id}/moderate`, { decision }),
    onSuccess: (_, v) => { qc.invalidateQueries({ queryKey: ["admin-mod"] }); toast.success(v.decision === "APPROVE" ? "Approved and live" : "Rejected"); },
    onError: (e) => toast.error(e.message),
  });
  return (
    <>
      <Head title="Moderation" sub="Listings held by the keyword screen or Gemini's policy check." />
      {!data?.items?.length ? <Empty icon={Gavel} title="Queue is clear">Try listing something mentioning a “replica” or asking buyers to pay over WhatsApp to see it land here.</Empty> : (
        <div className="space-y-3">
          {data.items.map((a) => (
            <div key={a.id} className="panel p-4 flex gap-4">
              <img src={a.imageUrls?.[0]} alt="" className="size-20 rounded-xl object-cover bg-plush" />
              <div className="flex-1 min-w-0">
                <Link to={`/auctions/${a.id}`} className="font-semibold hover:text-brass">{a.title}</Link>
                <div className="text-sm text-mist">{a.seller?.displayName}, {inr(a.startingPrice)} start, {ago(a.createdAt)}</div>
                <p className="text-sm text-sky mt-1">{a.moderationNote}</p>
                <p className="text-sm text-haze mt-1 line-clamp-2">{a.description}</p>
              </div>
              <div className="flex flex-col gap-2">
                <Button size="sm" variant="win" onClick={() => m.mutate({ id: a.id, decision: "APPROVE" })}><Check className="size-3.5" />Approve</Button>
                <Button size="sm" variant="ghost" onClick={() => m.mutate({ id: a.id, decision: "REJECT" })}><X className="size-3.5" />Reject</Button>
              </div>
            </div>
          ))}
        </div>
      )}
    </>
  );
}
