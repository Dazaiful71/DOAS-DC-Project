import clsx from "clsx";
import { Search, SlidersHorizontal, Sparkles, X } from "lucide-react";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { api, post } from "../lib/api";
import { conditionLabel, inr } from "../lib/format";
import { Container } from "../components/Layout";
import { CardGrid, CardSkeleton } from "../components/AuctionCard";
import { Button, Empty, Spinner } from "../components/ui";

const SORTS = [["ending", "Ending soonest"], ["newest", "Newly listed"], ["popular", "Most bids"], ["price_asc", "Price, low to high"], ["price_desc", "Price, high to low"]];
const KEYS = ["q", "category", "condition", "minPrice", "maxPrice", "endingWithinHours", "sort", "status"];

export default function Explore() {
  const [params, setParams] = useSearchParams();
  const [aiText, setAiText] = useState(params.get("ai") ?? "");
  const [filtersOpen, setFiltersOpen] = useState(false);
  const [page, setPage] = useState(0);
  const ai = params.get("ai");

  const categories = useQuery({ queryKey: ["categories"], queryFn: () => api("/api/categories") });
  const aiQuery = useQuery({
    queryKey: ["ai-search", ai],
    queryFn: () => post("/api/ai/search", { query: ai }),
    enabled: !!ai,
    staleTime: 60_000,
  });

  // When the AI has understood a query, adopt its filters so they stay editable.
  useEffect(() => {
    if (!aiQuery.data) return;
    const f = aiQuery.data.filters;
    const next = new URLSearchParams();
    const relaxed = aiQuery.data.explanation?.includes("close matches");
    KEYS.forEach((k) => f[k] != null && !(relaxed && k === "q") && next.set(k, String(f[k])));
    next.set("explained", aiQuery.data.explanation);
    setParams(next, { replace: true });
    setPage(0);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [aiQuery.data]);

  const qs = new URLSearchParams();
  KEYS.forEach((k) => params.get(k) && qs.set(k, params.get(k)));
  qs.set("page", page);
  qs.set("size", 24);
  const list = useQuery({
    queryKey: ["explore", qs.toString()],
    queryFn: () => api(`/api/auctions?${qs}`),
    enabled: !ai,
    placeholderData: keepPreviousData,
  });

  const set = (k, v) => {
    const next = new URLSearchParams(params);
    next.delete("ai"); next.delete("explained");
    if (v === "" || v == null) next.delete(k); else next.set(k, v);
    setParams(next);
    setPage(0);
  };
  const active = KEYS.filter((k) => k !== "sort" && params.get(k));
  const data = list.data;

  return (
    <Container className="pt-10">
      <div className="max-w-3xl">
        <h1 className="text-4xl sm:text-5xl font-bold">Find your next win</h1>
        <form className="mt-6 relative" onSubmit={(e) => { e.preventDefault(); if (aiText.trim()) setParams({ ai: aiText.trim() }); }}>
          <Sparkles className="absolute left-4 top-1/2 -translate-y-1/2 size-5 text-brass" />
          <input value={aiText} onChange={(e) => setAiText(e.target.value)} className="field h-14 pl-12 pr-32 text-base rounded-2xl"
            placeholder="Describe it: “a mechanical watch under 15k in good condition”" aria-label="Describe what you want" />
          <Button type="submit" className="absolute right-2 top-2" loading={aiQuery.isFetching}>Search</Button>
        </form>
        {(aiQuery.isFetching || params.get("explained")) && (
          <p className="mt-3 text-sm text-mist flex items-center gap-2">
            {aiQuery.isFetching ? <><Spinner className="size-4" />Reading your request…</> : <><Sparkles className="size-4 text-brass" />{params.get("explained")}</>}
          </p>
        )}
      </div>

      <div className="mt-8 flex flex-wrap items-center gap-2">
        <Button variant="ghost" size="sm" onClick={() => setFiltersOpen((o) => !o)} className="lg:hidden"><SlidersHorizontal className="size-4" />Filters</Button>
        {active.map((k) => (
          <button key={k} onClick={() => set(k, "")} className="chip bg-plush text-paper hover:bg-seam">
            {label(k, params.get(k), categories.data)}<X className="size-3" />
          </button>
        ))}
        {active.length > 0 && <button className="text-[13px] link ml-1" onClick={() => { setParams({}); setAiText(""); }}>Clear all</button>}
        <div className="ml-auto flex items-center gap-2">
          <span className="text-sm text-haze hidden sm:inline">{data ? `${data.total} lots` : ""}</span>
          <select value={params.get("sort") ?? "ending"} onChange={(e) => set("sort", e.target.value)} className="field h-9 py-0 w-auto text-sm" aria-label="Sort">
            {SORTS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </div>
      </div>

      <div className="mt-6 grid lg:grid-cols-[15rem_1fr] gap-8">
        <aside className={clsx("space-y-7 lg:block", filtersOpen ? "block" : "hidden")}>
          <div>
            <div className="label">Category</div>
            <div className="flex flex-col">
              {[{ key: "", label: "Everything" }, ...(categories.data ?? [])].map((c) => (
                <button key={c.key} onClick={() => set("category", c.key)}
                  className={clsx("flex justify-between text-left text-sm px-2.5 py-1.5 rounded-lg",
                    (params.get("category") ?? "") === c.key ? "bg-plush text-paper" : "text-mist hover:text-paper")}>
                  <span>{c.label}</span>{c.activeCount != null && <span className="text-haze num">{c.activeCount}</span>}
                </button>
              ))}
            </div>
          </div>
          <PriceFilter min={params.get("minPrice")} max={params.get("maxPrice")} onApply={(mn, mx) => {
            const next = new URLSearchParams(params);
            next.delete("ai"); next.delete("explained");
            mn ? next.set("minPrice", mn) : next.delete("minPrice");
            mx ? next.set("maxPrice", mx) : next.delete("maxPrice");
            setParams(next); setPage(0);
          }} />
          <div>
            <div className="label">Condition</div>
            <div className="flex flex-wrap gap-1.5">
              {Object.entries(conditionLabel).map(([k, v]) => (
                <button key={k} onClick={() => set("condition", params.get("condition") === k ? "" : k)}
                  className={clsx("chip border", params.get("condition") === k ? "border-brass text-brass bg-brass/10" : "border-seam text-mist hover:text-paper")}>{v}</button>
              ))}
            </div>
          </div>
          <div>
            <div className="label">Ending within</div>
            <div className="flex flex-wrap gap-1.5">
              {[["1", "1 hour"], ["6", "6 hours"], ["24", "Today"], ["72", "3 days"]].map(([v, l]) => (
                <button key={v} onClick={() => set("endingWithinHours", params.get("endingWithinHours") === v ? "" : v)}
                  className={clsx("chip border", params.get("endingWithinHours") === v ? "border-brass text-brass bg-brass/10" : "border-seam text-mist hover:text-paper")}>{l}</button>
              ))}
            </div>
          </div>
          <div>
            <div className="label">Show</div>
            <select value={params.get("status") ?? "ACTIVE"} onChange={(e) => set("status", e.target.value === "ACTIVE" ? "" : e.target.value)} className="field">
              <option value="ACTIVE">Live auctions</option>
              <option value="SOLD">Sold items</option>
              <option value="ALL">Everything</option>
            </select>
          </div>
        </aside>

        <div>
          {(list.isLoading || aiQuery.isFetching) && <CardSkeleton n={8} />}
          {data && !aiQuery.isFetching && (data.items.length === 0 ? (
            <Empty icon={Search} title="Nothing matches yet" action={<Button variant="ghost" onClick={() => setParams({})}>Clear filters</Button>}>
              Try a wider price range or a different category. New lots are listed all the time.
            </Empty>
          ) : (
            <>
              <CardGrid items={data.items} cols="sm:grid-cols-2 xl:grid-cols-3" />
              {data.totalPages > 1 && (
                <div className="flex items-center justify-center gap-3 mt-12">
                  <Button variant="ghost" size="sm" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>Previous</Button>
                  <span className="text-sm text-mist num">Page {page + 1} of {data.totalPages}</span>
                  <Button variant="ghost" size="sm" disabled={page + 1 >= data.totalPages} onClick={() => setPage((p) => p + 1)}>Next</Button>
                </div>
              )}
            </>
          ))}
        </div>
      </div>
    </Container>
  );
}

function PriceFilter({ min, max, onApply }) {
  const [mn, setMn] = useState(min ?? "");
  const [mx, setMx] = useState(max ?? "");
  useEffect(() => { setMn(min ?? ""); setMx(max ?? ""); }, [min, max]);
  return (
    <form onSubmit={(e) => { e.preventDefault(); onApply(mn, mx); }}>
      <div className="label">Price (₹)</div>
      <div className="flex gap-2">
        <input className="field h-9" inputMode="numeric" placeholder="Min" value={mn} onChange={(e) => setMn(e.target.value.replace(/\D/g, ""))} aria-label="Minimum price" />
        <input className="field h-9" inputMode="numeric" placeholder="Max" value={mx} onChange={(e) => setMx(e.target.value.replace(/\D/g, ""))} aria-label="Maximum price" />
      </div>
      <Button size="sm" variant="soft" className="mt-2 w-full" type="submit">Apply</Button>
    </form>
  );
}

function label(k, v, cats) {
  switch (k) {
    case "category": return cats?.find((c) => c.key === v)?.label ?? v;
    case "condition": return conditionLabel[v] ?? v;
    case "minPrice": return `From ${inr(v)}`;
    case "maxPrice": return `Up to ${inr(v)}`;
    case "endingWithinHours": return `Ends within ${v}h`;
    case "status": return v === "SOLD" ? "Sold" : v === "ALL" ? "All lots" : v;
    case "q": return `“${v}”`;
    default: return v;
  }
}
