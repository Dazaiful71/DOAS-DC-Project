import { useEffect, useState } from "react";
import { api } from "./api";
import { useTopic } from "./socket";

/** How many people have this auction open right now, across every node. */
export function usePresence(auctionId) {
  const [count, setCount] = useState(0);
  useEffect(() => {
    let live = true;
    api(`/api/auctions/${auctionId}/presence`).then((r) => live && setCount(r.count)).catch(() => {});
    return () => { live = false; };
  }, [auctionId]);
  useTopic(`/topic/auctions/${auctionId}/presence`, (p) => setCount(p.count));
  return count;
}
