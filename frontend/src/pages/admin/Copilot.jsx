import clsx from "clsx";
import { Bot, Send, Wrench } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import Markdown from "react-markdown";
import { useMutation } from "@tanstack/react-query";
import { post } from "../../lib/api";
import { Spinner } from "../../components/ui";
import { Head } from "./Admin";

const SUGGESTIONS = [
  "Is the cluster healthy right now?",
  "Why did the last election happen and who won?",
  "Summarise today's auction settlements. Any aborts?",
  "Which accounts look risky and why?",
];

export default function Copilot() {
  const [msgs, setMsgs] = useState([]);
  const [text, setText] = useState("");
  const end = useRef(null);
  const ask = useMutation({
    mutationFn: (q) => post("/api/admin/copilot", { question: q }),
    onSuccess: (r) => setMsgs((m) => [...m, { role: "ai", ...r }]),
    onError: (e) => setMsgs((m) => [...m, { role: "ai", answer: `Couldn't answer: ${e.message}`, toolCalls: [] }]),
  });
  useEffect(() => { end.current?.scrollIntoView({ behavior: "smooth", block: "end" }); }, [msgs, ask.isPending]);
  const send = (q) => { if (!q.trim() || ask.isPending) return; setMsgs((m) => [...m, { role: "me", answer: q }]); setText(""); ask.mutate(q); };

  return (
    <>
      <Head title="Ops copilot" sub="Ask about the cluster or the marketplace. Gemini calls live, read-only tools before it answers." />
      <div className="panel flex flex-col h-[36rem]">
        <div className="flex-1 overflow-y-auto p-5 space-y-5">
          {msgs.length === 0 && (
            <div className="h-full flex flex-col items-center justify-center text-center">
              <Bot className="size-10 text-sky" strokeWidth={1.5} />
              <p className="text-mist mt-3">Try one of these</p>
              <div className="mt-4 flex flex-wrap justify-center gap-2 max-w-xl">
                {SUGGESTIONS.map((s) => <button key={s} onClick={() => send(s)} className="chip border border-seam text-mist hover:text-paper hover:border-sky/60 px-3 py-1.5 text-sm">{s}</button>)}
              </div>
            </div>
          )}
          {msgs.map((m, i) => (
            <div key={i} className={clsx("flex", m.role === "me" ? "justify-end" : "justify-start")}>
              <div className={clsx("max-w-[85%] rounded-2xl px-4 py-3", m.role === "me" ? "bg-brass text-ink" : "bg-plush")}>
                {m.role === "ai" && m.toolCalls?.length > 0 && (
                  <div className="flex flex-wrap gap-1.5 mb-2">
                    {m.toolCalls.map((t, k) => <span key={k} className="chip bg-ink/60 text-sky text-[11px]"><Wrench className="size-3" />{t.name}</span>)}
                  </div>
                )}
                {m.role === "ai" ? (
                  <div className="prose-sm text-sm leading-relaxed [&_ul]:list-disc [&_ul]:pl-5 [&_ol]:list-decimal [&_ol]:pl-5 [&_strong]:text-paper [&_code]:text-brass [&_p+p]:mt-2 [&_h3]:font-semibold [&_h3]:mt-2">
                    <Markdown>{m.answer}</Markdown>
                  </div>
                ) : <p className="text-sm font-medium">{m.answer}</p>}
                {m.source === "rules" && <p className="text-[11px] text-haze mt-2">AI unavailable, rule-based summary</p>}
              </div>
            </div>
          ))}
          {ask.isPending && <div className="flex items-center gap-2 text-sm text-mist"><Spinner className="size-4" />Checking live cluster state…</div>}
          <div ref={end} />
        </div>
        <form className="border-t border-seam p-3 flex gap-2" onSubmit={(e) => { e.preventDefault(); send(text); }}>
          <input className="field" placeholder="Ask anything about the system" value={text} onChange={(e) => setText(e.target.value)} />
          <button className="grid place-items-center size-11 rounded-xl bg-brass text-ink shrink-0 disabled:opacity-50" disabled={!text.trim() || ask.isPending} aria-label="Send"><Send className="size-4" /></button>
        </form>
      </div>
    </>
  );
}
