import { Package, Star, Truck } from "lucide-react";
import { useState } from "react";
import { Link } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post } from "../lib/api";
import { useAuth } from "../lib/auth";
import { dateTime, inr } from "../lib/format";
import { Container } from "../components/Layout";
import { Avatar, Button, Empty, Modal, PageLoader, StatusChip, Tabs } from "../components/ui";

export default function Orders() {
  const { data, isLoading } = useQuery({ queryKey: ["orders"], queryFn: () => api("/api/me/orders") });
  const [tab, setTab] = useState("buying");
  if (isLoading) return <PageLoader />;
  const list = (data ?? []).filter((o) => (tab === "buying" ? o.iAmBuyer : !o.iAmBuyer));
  return (
    <Container className="pt-10 max-w-4xl">
      <h1 className="text-4xl sm:text-5xl font-bold">Orders</h1>
      <p className="text-mist mt-2">The buyer's payment waits in escrow. The seller is paid when the buyer confirms delivery.</p>
      <Tabs className="mt-8" value={tab} onChange={setTab} tabs={[
        { value: "buying", label: "Purchases", count: (data ?? []).filter((o) => o.iAmBuyer).length },
        { value: "selling", label: "Sales", count: (data ?? []).filter((o) => !o.iAmBuyer).length },
      ]} />
      <div className="pt-6 space-y-4">
        {list.length === 0 && <Empty icon={Package} title={tab === "buying" ? "No purchases yet" : "No sales yet"}>Orders are created automatically when an auction you're in ends with a winner.</Empty>}
        {list.map((o) => <OrderRow key={o.id} o={o} />)}
      </div>
    </Container>
  );
}

function OrderRow({ o }) {
  const qc = useQueryClient();
  const { refresh } = useAuth();
  const [modal, setModal] = useState(null);
  const [text, setText] = useState("");
  const [stars, setStars] = useState(5);
  const act = useMutation({
    mutationFn: ({ path, body }) => post(`/api/orders/${o.id}/${path}`, body),
    onSuccess: (_, v) => { qc.invalidateQueries({ queryKey: ["orders"] }); refresh(); setModal(null); setText(""); toast.success(v.done); },
    onError: (e) => toast.error(e.message),
  });
  const other = o.iAmBuyer ? o.seller : o.buyer;
  return (
    <div className="panel p-4 sm:p-5 flex flex-col sm:flex-row gap-4">
      <Link to={`/auctions/${o.auctionId}`} className="shrink-0"><img src={o.imageUrl} alt="" className="size-24 rounded-xl object-cover bg-plush" /></Link>
      <div className="flex-1 min-w-0">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <Link to={`/auctions/${o.auctionId}`} className="font-semibold hover:text-brass leading-snug">{o.auctionTitle}</Link>
          <StatusChip status={o.status} />
        </div>
        <div className="mt-1 text-sm text-mist flex flex-wrap items-center gap-x-4 gap-y-1">
          <span className="price text-lg">{inr(o.amount)}</span>
          <span className="flex items-center gap-1.5"><Avatar user={other} size="size-5" />{o.iAmBuyer ? "from" : "to"} {other?.displayName}</span>
          <span className="text-haze">{dateTime(o.createdAt)}</span>
        </div>
        {o.tracking && <p className="text-sm text-mist mt-1 flex items-center gap-1.5"><Truck className="size-4" />Tracking {o.tracking}</p>}
        {!o.iAmBuyer && o.status === "COMPLETED" && <p className="text-sm text-win mt-1">Paid out {inr(o.amount - o.fee)} after the {inr(o.fee)} fee.</p>}
        {o.note && o.status === "DISPUTED" && <p className="text-sm text-live mt-1">Dispute: {o.note}</p>}
        {o.myRating && <p className="text-sm text-mist mt-1">You rated this {o.myRating}★</p>}
        <div className="flex flex-wrap gap-2 mt-3">
          {!o.iAmBuyer && o.status === "PAID" && <Button size="sm" onClick={() => setModal("ship")}><Truck className="size-3.5" />Mark as shipped</Button>}
          {o.iAmBuyer && (o.status === "SHIPPED" || o.status === "PAID") && <Button size="sm" variant="win" onClick={() => act.mutate({ path: "confirm", done: "Delivery confirmed. The seller has been paid." })} loading={act.isPending}>I received it</Button>}
          {o.iAmBuyer && (o.status === "SHIPPED" || o.status === "PAID") && <Button size="sm" variant="ghost" onClick={() => setModal("dispute")}>Report a problem</Button>}
          {o.canRate && <Button size="sm" variant="soft" onClick={() => setModal("rate")}><Star className="size-3.5" />Rate {o.iAmBuyer ? "seller" : "buyer"}</Button>}
        </div>
      </div>
      <Modal open={modal === "ship"} onClose={() => setModal(null)} title="Mark as shipped">
        <input className="field" placeholder="Courier and tracking number (optional)" value={text} onChange={(e) => setText(e.target.value)} />
        <Button className="w-full mt-4" loading={act.isPending} onClick={() => act.mutate({ path: "ship", body: { tracking: text }, done: "Marked as shipped" })}>Confirm shipment</Button>
      </Modal>
      <Modal open={modal === "dispute"} onClose={() => setModal(null)} title="Report a problem">
        <p className="text-sm text-mist mb-3">The payment stays in escrow while our team looks into it.</p>
        <textarea className="field min-h-28" placeholder="What went wrong?" value={text} onChange={(e) => setText(e.target.value)} />
        <Button variant="danger" className="w-full mt-4" disabled={!text.trim()} loading={act.isPending} onClick={() => act.mutate({ path: "dispute", body: { reason: text }, done: "Dispute opened" })}>Open dispute</Button>
      </Modal>
      <Modal open={modal === "rate"} onClose={() => setModal(null)} title={`Rate the ${o.iAmBuyer ? "seller" : "buyer"}`}>
        <div className="flex gap-1">{[1, 2, 3, 4, 5].map((i) => (
          <button key={i} onClick={() => setStars(i)} aria-label={`${i} stars`}><Star className={`size-8 ${i <= stars ? "fill-brass text-brass" : "text-seam"}`} /></button>
        ))}</div>
        <textarea className="field min-h-24 mt-4" placeholder="A few words for other buyers (optional)" value={text} onChange={(e) => setText(e.target.value)} />
        <Button className="w-full mt-4" loading={act.isPending} onClick={() => act.mutate({ path: "rate", body: { stars, comment: text }, done: "Thanks for the rating" })}>Submit rating</Button>
      </Modal>
    </div>
  );
}
