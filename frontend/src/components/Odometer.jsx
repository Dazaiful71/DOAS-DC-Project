import clsx from "clsx";

const DIGITS = "0123456789";

/**
 * Mechanical price board: each digit is a strip of 0-9 that rolls to its new value, like the
 * counter on an auction-house board. Digits are keyed from the right, so when ₹9,990 becomes
 * ₹10,010 the units, tens and hundreds roll while a new thousands wheel appears on the left.
 */
export function Odometer({ value, className, label }) {
  const text = String(value ?? "");
  const chars = [...text];
  return (
    <span className={clsx("odometer", className)} role="img" aria-label={label ?? text}>
      {chars.map((c, i) => {
        const key = chars.length - i; // position from the right
        const d = DIGITS.indexOf(c);
        if (d < 0) return <span key={`s${key}`} className="odo-sep" aria-hidden>{c}</span>;
        return (
          <span key={`d${key}`} className="odo-wheel" aria-hidden>
            <span className="odo-strip" style={{ transform: `translateY(-${d * 10}%)` }}>
              {DIGITS.split("").map((n) => <span key={n}>{n}</span>)}
            </span>
            <span className="odo-sizer">0</span>
          </span>
        );
      })}
    </span>
  );
}
