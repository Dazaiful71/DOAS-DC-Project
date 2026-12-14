import clsx from "clsx";
import { AnimatePresence, motion } from "framer-motion";
import { Loader2, X } from "lucide-react";
import { useEffect } from "react";

export function Button({ variant = "primary", size = "md", loading, className, children, ...props }) {
  const styles = {
    primary: "bg-brass text-ink hover:bg-[#f3c862] shadow-[0_8px_30px_-10px_rgb(233_185_73/.6)]",
    ghost: "bg-transparent text-paper hover:bg-plush border border-seam",
    soft: "bg-plush text-paper hover:bg-seam",
    danger: "bg-live text-white hover:bg-[#ff6a90]",
    win: "bg-win text-ink hover:bg-[#6ff0c4]",
    link: "text-brass hover:text-paper px-0",
  };
  const sizes = { sm: "h-8 px-3 text-[13px] rounded-lg", md: "h-10 px-4 text-sm rounded-xl", lg: "h-12 px-6 text-[15px] rounded-xl" };
  return (
    <button
      className={clsx("inline-flex items-center justify-center gap-2 font-semibold transition active:scale-[.98] disabled:opacity-50 disabled:pointer-events-none",
        styles[variant], variant !== "link" && sizes[size], className)}
      disabled={loading || props.disabled}
      {...props}
    >
      {loading && <Loader2 className="size-4 animate-spin" />}
      {children}
    </button>
  );
}

export function Spinner({ className }) {
  return <Loader2 className={clsx("animate-spin text-brass", className ?? "size-6")} />;
}

export function PageLoader() {
  return <div className="grid place-items-center py-32"><Spinner className="size-8" /></div>;
}

export function Empty({ icon: Icon, title, children, action }) {
  return (
    <div className="flex flex-col items-center text-center py-16 px-6 rounded-2xl border border-dashed border-seam">
      {Icon && <Icon className="size-9 text-haze mb-4" strokeWidth={1.5} />}
      <h3 className="text-lg font-semibold">{title}</h3>
      {children && <p className="text-mist mt-1.5 max-w-sm">{children}</p>}
      {action && <div className="mt-5">{action}</div>}
    </div>
  );
}

export function Modal({ open, onClose, title, children, wide }) {
  useEffect(() => {
    if (!open) return undefined;
    const onKey = (e) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open, onClose]);
  return (
    <AnimatePresence>
      {open && (
        <motion.div className="fixed inset-0 z-50 grid place-items-center p-4 bg-ink/70 backdrop-blur-sm"
          initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} onMouseDown={onClose}>
          <motion.div role="dialog" aria-modal="true" aria-label={title}
            className={clsx("panel w-full p-6 shadow-2xl bg-velvet", wide ? "max-w-2xl" : "max-w-md")}
            initial={{ y: 16, scale: .98 }} animate={{ y: 0, scale: 1 }} exit={{ y: 8, opacity: 0 }}
            onMouseDown={(e) => e.stopPropagation()}>
            <div className="flex items-start justify-between gap-4 mb-4">
              <h2 className="text-xl font-semibold">{title}</h2>
              <button onClick={onClose} className="text-haze hover:text-paper" aria-label="Close"><X className="size-5" /></button>
            </div>
            {children}
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

export function Tabs({ tabs, value, onChange, className }) {
  return (
    <div className={clsx("flex gap-1 overflow-x-auto scrollbar-none border-b border-seam", className)} role="tablist">
      {tabs.map((t) => (
        <button key={t.value} role="tab" aria-selected={value === t.value} onClick={() => onChange(t.value)}
          className={clsx("relative px-3.5 py-2.5 text-sm font-medium whitespace-nowrap transition-colors",
            value === t.value ? "text-paper" : "text-haze hover:text-mist")}>
          <span className="flex items-center gap-2">{t.icon && <t.icon className="size-4" />}{t.label}
            {t.count != null && <span className="chip bg-plush text-mist py-0 px-1.5">{t.count}</span>}</span>
          {value === t.value && <motion.span layoutId={`tab-${tabs.map((x) => x.value).join()}`} className="absolute inset-x-2 -bottom-px h-0.5 bg-brass rounded-full" />}
        </button>
      ))}
    </div>
  );
}

const STATUS = {
  LEADING: ["Winning", "bg-win/15 text-win"],
  OUTBID: ["Outbid", "bg-live/15 text-live"],
  WON: ["Won", "bg-brass/15 text-brass"],
  LOST: ["Lost", "bg-plush text-haze"],
  ACTIVE: ["Live", "bg-win/15 text-win"],
  SOLD: ["Sold", "bg-brass/15 text-brass"],
  UNSOLD: ["Unsold", "bg-plush text-mist"],
  CANCELLED: ["Cancelled", "bg-plush text-haze"],
  PENDING_REVIEW: ["In review", "bg-sky/15 text-sky"],
  REJECTED: ["Rejected", "bg-live/15 text-live"],
  PAID: ["Paid, in escrow", "bg-sky/15 text-sky"],
  SHIPPED: ["Shipped", "bg-brass/15 text-brass"],
  COMPLETED: ["Completed", "bg-win/15 text-win"],
  DISPUTED: ["Disputed", "bg-live/15 text-live"],
  REFUNDED: ["Refunded", "bg-plush text-mist"],
  PAYMENT_FAILED: ["Payment failed", "bg-live/15 text-live"],
};

export function StatusChip({ status, className }) {
  const [label, cls] = STATUS[status] ?? [status, "bg-plush text-mist"];
  return <span className={clsx("chip", cls, className)}>{label}</span>;
}

export function Stars({ value = 0, count, size = "size-3.5" }) {
  return (
    <span className="inline-flex items-center gap-1 text-[13px] text-mist">
      <span className="flex">{[1, 2, 3, 4, 5].map((i) => (
        <svg key={i} viewBox="0 0 20 20" className={clsx(size, i <= Math.round(value) ? "fill-brass" : "fill-seam")}><path d="M10 1.5l2.6 5.6 6.1.7-4.5 4.2 1.2 6L10 15l-5.4 3 1.2-6L1.3 7.8l6.1-.7z" /></svg>
      ))}</span>
      {count != null && <span>{Number(value).toFixed(1)} ({count})</span>}
    </span>
  );
}

export function Avatar({ user, size = "size-8" }) {
  const name = user?.displayName || user?.username || "?";
  if (user?.avatarUrl) return <img src={user.avatarUrl} alt="" className={clsx(size, "rounded-full object-cover")} />;
  const hue = [...(user?.username || "x")].reduce((a, c) => a + c.charCodeAt(0), 0) % 360;
  return (
    <span className={clsx(size, "rounded-full grid place-items-center font-display font-bold text-[13px] text-ink shrink-0")}
      style={{ background: `oklch(0.82 0.12 ${hue})` }}>{name.slice(0, 1).toUpperCase()}</span>
  );
}
