import clsx from "clsx";
import { ImagePlus, Loader2, Sparkles, Trash2, Wand2 } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post, put } from "../lib/api";
import { conditionLabel, inr } from "../lib/format";
import { Container } from "../components/Layout";
import { Button, PageLoader } from "../components/ui";

const EMPTY = { title: "", description: "", category: "OTHER", condition: "GOOD", startingPrice: "", reservePrice: "", buyNowPrice: "", durationHours: 72, imageUrls: [], tags: [] };
const DURATIONS = [[1, "1 hour"], [24, "1 day"], [72, "3 days"], [168, "7 days"], [240, "10 days"]];

export default function Sell() {
  const { id } = useParams();
  const nav = useNavigate();
  const editing = !!id;
  const [f, setF] = useState(EMPTY);
  const [hint, setHint] = useState("");
  const [tagText, setTagText] = useState("");
  const [assist, setAssist] = useState(null);
  const [estimate, setEstimate] = useState(null);
  const [uploading, setUploading] = useState(false);
  const fileRef = useRef(null);
  const categories = useQuery({ queryKey: ["categories"], queryFn: () => api("/api/categories") });
  const existing = useQuery({ queryKey: ["auction", id], queryFn: () => api(`/api/auctions/${id}`), enabled: editing });

  useEffect(() => {
    const a = existing.data;
    if (!a) return;
    setF({ title: a.title, description: a.description, category: a.category, condition: a.condition, startingPrice: String(a.startingPrice),
      reservePrice: "", buyNowPrice: a.buyNowPrice ? String(a.buyNowPrice) : "", durationHours: 72, imageUrls: a.imageUrls, tags: a.tags });
  }, [existing.data]);

  const set = (k, v) => setF((p) => ({ ...p, [k]: v }));

  const upload = async (files) => {
    setUploading(true);
    try {
      for (const file of [...files].slice(0, 8 - f.imageUrls.length)) {
        const fd = new FormData();
        fd.append("file", file);
        const r = await api("/api/files", { method: "POST", form: fd });
        setF((p) => ({ ...p, imageUrls: [...p.imageUrls, r.url] }));
      }
    } catch (e) { toast.error(e.message); } finally { setUploading(false); }
  };

  const ai = useMutation({
    mutationFn: async () => {
      const fd = new FormData();
      if (fileRef.current?.files?.[0]) fd.append("image", fileRef.current.files[0]);
      if (hint.trim()) fd.append("hint", hint.trim());
      return api("/api/ai/listing", { method: "POST", form: fd });
    },
    onSuccess: (r) => {
      setAssist(r);
      setF((p) => ({
        ...p,
        title: r.title || p.title,
        description: [r.description, ...(r.highlights?.length ? ["", ...r.highlights.map((h) => `• ${h}`)] : [])].filter((x) => x !== undefined).join("\n") || p.description,
        category: r.category || p.category,
        condition: r.condition || p.condition,
        tags: r.tags?.length ? r.tags : p.tags,
        startingPrice: r.suggestedStartingPrice ? String(r.suggestedStartingPrice) : p.startingPrice,
        imageUrls: r.imageUrl && !p.imageUrls.includes(r.imageUrl) ? [r.imageUrl, ...p.imageUrls] : p.imageUrls,
      }));
      toast.success(r.source === "gemini" ? "Draft written by Gemini. Check it over before publishing." : "Draft filled from your description.");
    },
    onError: (e) => toast.error(e.message),
  });

  const est = useMutation({
    mutationFn: () => post("/api/ai/estimate", { title: f.title, category: f.category, condition: f.condition, description: f.description }),
    onSuccess: setEstimate,
    onError: (e) => toast.error(e.message),
  });

  const save = useMutation({
    mutationFn: () => {
      const body = {
        ...f,
        startingPrice: Number(f.startingPrice),
        reservePrice: f.reservePrice ? Number(f.reservePrice) : null,
        buyNowPrice: f.buyNowPrice ? Number(f.buyNowPrice) : null,
      };
      return editing ? put(`/api/auctions/${id}`, body) : post("/api/auctions", body);
    },
    onSuccess: (a) => {
      toast.success(a.status === "PENDING_REVIEW" ? "Submitted. It goes live once a moderator approves it." : editing ? "Listing updated" : "Your lot is live");
      nav(`/auctions/${a.id}`);
    },
    onError: (e) => toast.error(e.message),
  });

  if (editing && existing.isLoading) return <PageLoader />;

  return (
    <Container className="pt-10 max-w-[1100px]">
      <h1 className="text-4xl sm:text-5xl font-bold">{editing ? "Edit your listing" : "Sell an item"}</h1>
      <p className="text-mist mt-2">{editing ? "You can edit until the first bid lands." : "Listing is free. We take 5% when it sells, and hold the buyer's payment in escrow until they receive it."}</p>

      {!editing && (
        <section className="mt-8 rounded-3xl border border-brass/30 bg-gradient-to-br from-brass/10 via-velvet to-velvet p-6 sm:p-8">
          <div className="flex items-start gap-4">
            <span className="grid place-items-center size-11 rounded-2xl bg-brass text-ink shrink-0"><Wand2 className="size-5" /></span>
            <div className="flex-1 min-w-0">
              <h2 className="text-2xl font-semibold">Let AI write it</h2>
              <p className="text-mist text-sm mt-1">Add a photo and a few words. Gemini identifies the item, drafts the title and description, and suggests a starting price.</p>
              <div className="mt-4 grid sm:grid-cols-[auto_1fr_auto] gap-3 items-center">
                <label className="cursor-pointer">
                  <input ref={fileRef} type="file" accept="image/*" className="sr-only" onChange={() => setHint((h) => h)} />
                  <span className="flex items-center gap-2 h-10 px-4 rounded-xl border border-dashed border-seam hover:border-brass text-sm text-mist">
                    <ImagePlus className="size-4" />{fileRef.current?.files?.[0]?.name?.slice(0, 22) ?? "Choose photo"}
                  </span>
                </label>
                <input className="field" placeholder="e.g. Sony A7 III, 2 years old, light scuffs" value={hint} onChange={(e) => setHint(e.target.value)} />
                <Button onClick={() => ai.mutate()} loading={ai.isPending}><Sparkles className="size-4" />Draft listing</Button>
              </div>
              {assist?.estimatedValue && (
                <p className="text-sm text-mist mt-3">Likely to sell around <span className="price">{inr(assist.estimatedValue)}</span>
                  {assist.confidence != null && <span className="text-haze"> ({Math.round(assist.confidence * 100)}% confident in the identification)</span>}</p>
              )}
            </div>
          </div>
        </section>
      )}

      <form className="mt-10 grid lg:grid-cols-[1fr_20rem] gap-10" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
        <div className="space-y-8">
          <section>
            <h2 className="text-xl font-semibold mb-3">Photos</h2>
            <div className="grid grid-cols-3 sm:grid-cols-4 gap-3">
              {f.imageUrls.map((u, i) => (
                <div key={u} className="relative aspect-square rounded-xl overflow-hidden bg-plush group">
                  <img src={u} alt="" className="size-full object-cover" />
                  {i === 0 && <span className="absolute left-2 top-2 chip bg-ink/80 text-paper">Cover</span>}
                  <button type="button" onClick={() => set("imageUrls", f.imageUrls.filter((x) => x !== u))}
                    className="absolute right-2 top-2 size-7 grid place-items-center rounded-full bg-ink/80 opacity-0 group-hover:opacity-100 focus:opacity-100" aria-label="Remove photo">
                    <Trash2 className="size-3.5" />
                  </button>
                </div>
              ))}
              {f.imageUrls.length < 8 && (
                <label className="aspect-square rounded-xl border-2 border-dashed border-seam hover:border-brass grid place-items-center cursor-pointer text-mist text-sm text-center">
                  <input type="file" accept="image/*" multiple className="sr-only" onChange={(e) => upload(e.target.files)} />
                  {uploading ? <Loader2 className="size-6 animate-spin text-brass" /> : <span className="flex flex-col items-center gap-1"><ImagePlus className="size-6" />Add photos</span>}
                </label>
              )}
            </div>
            <input className="field mt-3" placeholder="…or paste an https image link and press Enter" onKeyDown={(e) => {
              if (e.key === "Enter") { e.preventDefault(); const v = e.currentTarget.value.trim(); if (v.startsWith("https://")) { set("imageUrls", [...f.imageUrls, v]); e.currentTarget.value = ""; } }
            }} />
          </section>

          <section className="space-y-4">
            <h2 className="text-xl font-semibold">Details</h2>
            <div>
              <label className="label" htmlFor="title">Title</label>
              <input id="title" className="field" required minLength={4} maxLength={140} value={f.title} onChange={(e) => set("title", e.target.value)} placeholder="Brand, model and the one detail buyers care about" />
            </div>
            <div>
              <label className="label" htmlFor="desc">Description</label>
              <textarea id="desc" className="field min-h-40" required minLength={10} maxLength={5000} value={f.description} onChange={(e) => set("description", e.target.value)}
                placeholder="Condition, what's included, any flaws. Honest listings sell for more." />
            </div>
            <div className="grid sm:grid-cols-2 gap-4">
              <div>
                <label className="label" htmlFor="cat">Category</label>
                <select id="cat" className="field" value={f.category} onChange={(e) => set("category", e.target.value)}>
                  {(categories.data ?? []).map((c) => <option key={c.key} value={c.key}>{c.label}</option>)}
                </select>
              </div>
              <div>
                <label className="label" htmlFor="cond">Condition</label>
                <select id="cond" className="field" value={f.condition} onChange={(e) => set("condition", e.target.value)}>
                  {Object.entries(conditionLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
                </select>
              </div>
            </div>
            <div>
              <label className="label" htmlFor="tags">Tags</label>
              <div className="field flex flex-wrap gap-1.5 items-center min-h-11 py-1.5">
                {f.tags.map((t) => (
                  <button type="button" key={t} onClick={() => set("tags", f.tags.filter((x) => x !== t))} className="chip bg-plush text-paper hover:bg-live/20">#{t} ×</button>
                ))}
                <input id="tags" className="bg-transparent flex-1 min-w-24 outline-none text-sm" placeholder={f.tags.length ? "" : "Type and press Enter"} value={tagText}
                  onChange={(e) => setTagText(e.target.value)} onKeyDown={(e) => {
                    if ((e.key === "Enter" || e.key === ",") && tagText.trim()) { e.preventDefault(); if (f.tags.length < 12) set("tags", [...new Set([...f.tags, tagText.trim().toLowerCase()])]); setTagText(""); }
                  }} />
              </div>
            </div>
          </section>

          <section className="space-y-4">
            <h2 className="text-xl font-semibold">Pricing</h2>
            <div className="grid sm:grid-cols-3 gap-4">
              <Money id="start" label="Starting bid" required value={f.startingPrice} onChange={(v) => set("startingPrice", v)} />
              <Money id="reserve" label="Reserve (optional)" value={f.reservePrice} onChange={(v) => set("reservePrice", v)} hint="Won't sell below this. Hidden from bidders." />
              <Money id="bin" label="Buy now (optional)" value={f.buyNowPrice} onChange={(v) => set("buyNowPrice", v)} hint="Disappears once bids pass it." />
            </div>
            {!editing && (
              <div>
                <div className="label">Duration</div>
                <div className="flex flex-wrap gap-2">
                  {DURATIONS.map(([h, l]) => (
                    <button type="button" key={h} onClick={() => set("durationHours", h)}
                      className={clsx("chip border px-3.5 py-2 text-sm", f.durationHours === h ? "border-brass text-brass bg-brass/10" : "border-seam text-mist hover:text-paper")}>{l}</button>
                  ))}
                </div>
              </div>
            )}
          </section>
        </div>

        <aside className="lg:sticky lg:top-24 h-fit space-y-4">
          <div className="panel p-5">
            <h3 className="font-semibold flex items-center gap-2"><Sparkles className="size-4 text-brass" />What will it sell for?</h3>
            <p className="text-sm text-mist mt-1">Based on what similar items fetched on DOAS.</p>
            <Button type="button" variant="soft" className="w-full mt-4" loading={est.isPending} disabled={f.title.length < 4} onClick={() => est.mutate()}>Estimate price</Button>
            {estimate && (estimate.low ? (
              <div className="mt-4">
                <div className="font-display num text-2xl font-semibold">{inr(estimate.low)} to {inr(estimate.high)}</div>
                <p className="text-sm text-mist mt-2">{estimate.rationale}</p>
                <button type="button" className="text-sm link mt-2" onClick={() => set("startingPrice", String(Math.round(estimate.low * 0.6 / 100) * 100))}>Use {inr(Math.round(estimate.low * 0.6 / 100) * 100)} as the starting bid</button>
              </div>
            ) : <p className="text-sm text-mist mt-3">{estimate.rationale}</p>)}
          </div>
          <Button type="submit" size="lg" className="w-full" loading={save.isPending}>{editing ? "Save changes" : "Publish listing"}</Button>
          <p className="text-[13px] text-haze">New listings are screened automatically. Anything that looks like a counterfeit or an off-platform payment request goes to a moderator first.</p>
        </aside>
      </form>
    </Container>
  );
}

function Money({ id, label, value, onChange, hint, required }) {
  return (
    <div>
      <label className="label" htmlFor={id}>{label}</label>
      <div className="relative">
        <span className="absolute left-3.5 top-1/2 -translate-y-1/2 text-mist">₹</span>
        <input id={id} className="field pl-8 num" inputMode="numeric" required={required} value={value} onChange={(e) => onChange(e.target.value.replace(/\D/g, ""))} />
      </div>
      {hint && <p className="text-xs text-haze mt-1">{hint}</p>}
    </div>
  );
}
