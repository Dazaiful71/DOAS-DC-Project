import clsx from "clsx";
import { Link } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { api } from "../../lib/api";
import { dateTime } from "../../lib/format";
import { Empty } from "../../components/ui";
import { Head } from "./Admin";

export default function Transactions() {
  const { data } = useQuery({ queryKey: ["admin-tx"], queryFn: () => api("/api/admin/transactions?limit=100"), refetchInterval: 4000 });
  return (
    <>
      <Head title="Settlements" sub="Every auction is closed with two-phase commit. Phase 1 freezes the lot on every node and collects votes; phase 2 commits or aborts, and the decision is written here before anyone is told." />
      {!data?.length ? <Empty title="No settlements yet">They appear when an auction's deadline passes.</Empty> : (
        <div className="panel overflow-x-auto">
          <table className="w-full text-sm">
            <thead><tr className="text-left text-[12px] text-haze">
              {["Transaction", "Auction", "Coordinator", "Votes", "Decision", "Outcome", "Decided"].map((h) => <th key={h} className="font-medium px-4 py-3">{h}</th>)}
            </tr></thead>
            <tbody>
              {data.map((t) => (
                <tr key={t.id} className="border-t border-seam/60 align-top">
                  <td className="px-4 py-3 num text-mist whitespace-nowrap">{t.txId}</td>
                  <td className="px-4 py-3"><Link className="link num" to={`/auctions/${t.auctionId}`}>{t.auctionId.slice(0, 8)}</Link></td>
                  <td className="px-4 py-3 whitespace-nowrap">N{t.coordinatorId} <span className="text-haze">e{t.epoch}</span></td>
                  <td className="px-4 py-3">
                    <div className="flex flex-wrap gap-1">
                      {Object.entries(t.votes ?? {}).map(([n, v]) => (
                        <span key={n} className={clsx("chip", v === "YES" ? "bg-win/15 text-win" : "bg-live/15 text-live")} title={v}>N{n} {v === "YES" ? "yes" : "no"}</span>
                      ))}
                    </div>
                  </td>
                  <td className="px-4 py-3"><span className={clsx("chip", t.state === "COMMITTED" ? "bg-win/15 text-win" : t.state === "ABORTED" ? "bg-live/15 text-live" : "bg-sky/15 text-sky")}>{t.state.toLowerCase()}</span></td>
                  <td className="px-4 py-3 text-mist max-w-xs">{t.detail}</td>
                  <td className="px-4 py-3 text-haze whitespace-nowrap">{t.decidedAt ? dateTime(t.decidedAt) : "pending"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}
