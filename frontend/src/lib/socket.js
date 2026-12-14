import { Client } from "@stomp/stompjs";
import { useEffect, useRef, useState } from "react";
import { tokenStore } from "./api";

// One shared STOMP connection. Events published on any node reach every node through the Redis bus,
// so it doesn't matter which node the load balancer picked for this socket.
let client = null;
let connectedToken = undefined;
const subs = new Map(); // id -> { dest, cb, handle }
const statusListeners = new Set();
let seq = 0;
let status = "connecting";

function setStatus(s) { status = s; statusListeners.forEach((l) => l(s)); }

function url() {
  const proto = location.protocol === "https:" ? "wss" : "ws";
  return `${proto}://${location.host}/ws`;
}

function ensure() {
  const token = tokenStore.get();
  if (client && connectedToken === token) return;
  if (client) client.deactivate();
  connectedToken = token;
  client = new Client({
    brokerURL: url(),
    connectHeaders: token ? { Authorization: `Bearer ${token}` } : {},
    reconnectDelay: 2000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    onConnect: () => {
      setStatus("live");
      subs.forEach((s) => { s.handle = client.subscribe(s.dest, (m) => s.cb(JSON.parse(m.body))); });
    },
    onWebSocketClose: () => setStatus("reconnecting"),
    onStompError: () => setStatus("reconnecting"),
  });
  client.activate();
}

export function reconnectSocket() { connectedToken = undefined; ensure(); }

export function subscribe(dest, cb) {
  ensure();
  const id = ++seq;
  const entry = { dest, cb, handle: null };
  subs.set(id, entry);
  if (client.connected) entry.handle = client.subscribe(dest, (m) => cb(JSON.parse(m.body)));
  return () => { entry.handle?.unsubscribe(); subs.delete(id); };
}

/** Subscribe to a destination; the handler receives the event's payload plus the envelope. */
export function useTopic(dest, handler) {
  const ref = useRef(handler);
  ref.current = handler;
  useEffect(() => {
    if (!dest) return undefined;
    return subscribe(dest, (evt) => ref.current(evt.payload, evt));
  }, [dest]);
}

export function useSocketStatus() {
  const [s, setS] = useState(status);
  useEffect(() => { ensure(); statusListeners.add(setS); return () => statusListeners.delete(setS); }, []);
  return s;
}
