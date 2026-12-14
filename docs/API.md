# API reference

Base URL: `http://localhost/api` (through nginx). All bodies are JSON unless noted. Send `Authorization: Bearer <token>` on anything that isn't public.

## Errors

Every error has the same shape:

```json
{ "status": 400, "code": "BID_TOO_LOW", "message": "Minimum bid is ₹4,63,000", "path": "/api/auctions/…/bids", "timestamp": "…" }
```

`code` is stable and safe to branch on. `message` is written for people. Validation errors return `VALIDATION` with the first failing field in the message. Rate-limited requests return `429` with code `RATE_LIMITED` and a `Retry-After` header.

| Limit (per client, per minute, shared by all nodes) | Default |
|---|---|
| General API | 240 |
| Bids | 40 |
| Login and register | 20 |
| AI endpoints | 30 |

## Auth

| Method | Path | Body | Notes |
|---|---|---|---|
| POST | `/auth/register` | `{username, email, password, displayName?}` | Returns `{token, user}`. New accounts get the welcome credit. |
| POST | `/auth/login` | `{login, password}` | `login` is a username or an email. |
| GET | `/auth/me` | | The signed-in user, with balance and held amount. |
| PUT | `/me/profile` | `{displayName?, bio?, location?, avatarUrl?}` | |
| GET | `/users/{id}/profile` | | Public profile, rating and recent sales. |

## Auctions

| Method | Path | Notes |
|---|---|---|
| GET | `/auctions` | Query: `q`, `category`, `status` (`ACTIVE` default, `ENDED`, `SOLD`, `ALL`), `minPrice`, `maxPrice`, `endingWithinHours`, `condition`, `sellerId`, `sort` (`ending`, `newest`, `price_asc`, `price_desc`, `popular`), `page`, `size`. Returns `{items, page, size, total, totalPages}`. |
| GET | `/categories` | Categories with live counts. |
| GET | `/auctions/{id}` | One lot. Bidder names are masked unless it's you. |
| GET | `/auctions/{id}/bids` | Bid history with `lamport` and `nodeId`. |
| POST | `/auctions` | `{title, description, category, condition?, startingPrice, reservePrice?, buyNowPrice?, minIncrement?, durationHours (1-720), imageUrls?, tags?}`. May come back `PENDING_REVIEW` if moderation holds it. |
| PUT | `/auctions/{id}` | Seller edits. Prices are locked once there are bids. |
| DELETE | `/auctions/{id}` | Seller cancels. Only before the first bid. |
| POST | `/auctions/{id}/bids` | `{amount, maxAmount?}`. `maxAmount` turns on proxy bidding. Returns `{leading, message, auction}`. |
| POST | `/auctions/{id}/buy-now` | Ends the auction at the buy-now price through 2PC. |
| POST / DELETE | `/auctions/{id}/watch` | Watchlist. |

Common bid errors: `BID_TOO_LOW`, `ALREADY_LEADING`, `INSUFFICIENT_FUNDS`, `ENDED`, `NOT_ACTIVE`, `AUCTION_CLOSING` (the lot is frozen by a 2PC), `BUSY` (lock contention; retry), `FORBIDDEN` (your own lot, or a suspended account).

## Me

| Method | Path | Notes |
|---|---|---|
| GET | `/me/bids` | Lots you've bid on, with `leading` and your maximum. |
| GET | `/me/selling` | Your listings in every state. |
| GET | `/me/won` | Lots you won. |
| GET | `/me/watchlist` | |
| GET | `/me/wallet` | `{balance, held, available, transactions[]}` |
| POST | `/me/wallet/deposit` | `{amount}` (up to ₹5,00,000 at a time, balance capped at ₹1 crore). Play money. |
| POST | `/me/wallet/withdraw` | `{amount}`. Only from `available`. |
| GET | `/me/notifications` | |
| POST | `/me/notifications/read-all`, `/me/notifications/{id}/read` | |

## Orders

| Method | Path | Body | Who |
|---|---|---|---|
| GET | `/me/orders` | | Buyer and seller |
| GET | `/orders/{id}` | | Buyer, seller or admin |
| POST | `/orders/{id}/ship` | `{tracking?}` | Seller |
| POST | `/orders/{id}/confirm` | | Buyer. Releases escrow to the seller minus the fee. |
| POST | `/orders/{id}/dispute` | `{reason}` | Buyer |
| POST | `/orders/{id}/rate` | `{stars 1-5, comment?}` | Buyer, after completion |

## Files

| Method | Path | Notes |
|---|---|---|
| POST | `/files` | `multipart/form-data`, field `file`. JPEG, PNG, WebP or GIF, checked by content, max 8 MB. Returns `{url}`. |
| GET | `/files/{name}` | Served with `nosniff` and a long cache. |

## AI

| Method | Path | Body | Returns |
|---|---|---|---|
| GET | `/ai/status` | | Provider, models, call and failure counts, last error |
| POST | `/ai/search` | `{query}` | `{filters, explanation, results, source}` |
| GET | `/ai/estimate/{auctionId}` | | `{low, high, suggested, confidence, rationale, tips, comparables[], source}` |
| POST | `/ai/estimate` | `{title, category?, condition?, description?}` | Same, for a draft listing |
| POST | `/ai/listing` | `multipart/form-data`: `image?`, `hint?` | A full listing draft |
| GET | `/ai/recommendations` | | Lots picked for you from your bids and watchlist |
| GET | `/agents` | | Your bidding agents |
| GET | `/agents/auction/{auctionId}` | | Your agent on that lot, with its log |
| POST | `/agents/auction/{auctionId}` | `{maxBudget, strategy}` | Starts an agent |
| POST | `/agents/{id}/{action}` | | `action` is `pause`, `resume` or `stop` |

## Cluster (public)

| Method | Path | Returns |
|---|---|---|
| GET | `/cluster/summary` | `{servedBy, leaderId, epoch, lamport, electing, nodes[]}` |
| GET | `/stats/public` | `{liveAuctions, totalBids, bidsLastHour, itemsSold, gmv, members}` |

## Admin (role `ADMIN`)

| Method | Path | Notes |
|---|---|---|
| GET | `/admin/cluster` | Every node's state, clocks, offsets, counters |
| POST | `/admin/cluster/election` | `{algorithm: "BULLY" \| "RING"}` |
| POST | `/admin/cluster/clock-sync` | Runs a Berkeley round now |
| POST | `/admin/cluster/nodes/{id}/fail` | `{seconds}`. The node stops answering heartbeats and RMI for that long. |
| GET | `/admin/events?limit=` | Cluster event log |
| GET | `/admin/transactions?limit=` | 2PC decision log with votes |
| GET | `/admin/stats` | Marketplace numbers |
| GET | `/admin/users?q=&page=` | |
| POST | `/admin/users/{id}/ban`, `/unban` | |
| PUT | `/admin/users/{id}/role` | `{role: "USER" \| "ADMIN"}` |
| GET | `/admin/moderation` | Listings held for review |
| POST | `/admin/auctions/{id}/moderate` | `{decision: "APPROVE" \| "REJECT", note?}` |
| POST | `/admin/auctions/{id}/end` | Moves the deadline to now; the next settlement pass closes it through 2PC |
| GET | `/admin/fraud` | Open and past flags with evidence |
| POST | `/admin/fraud/scan` | Runs the detector now |
| POST | `/admin/fraud/{id}/explain` | Gemini write-up of the case |
| POST | `/admin/fraud/{id}/status/{status}` | `CONFIRMED` (also suspends the user) or `DISMISSED` |
| GET | `/admin/disputes` | |
| POST | `/admin/orders/{id}/resolve` | `{outcome: "REFUND" \| "RELEASE", note?}` |
| POST | `/admin/copilot` | `{question}`. Returns `{answer, toolCalls[], source}` (`gemini` or `rules`) |

## WebSocket

Connect with STOMP to `/ws` (a SockJS fallback is also registered there). Pass the JWT as the `Authorization` header on `CONNECT` to receive personal notifications; public topics work without it.

| Subscribe to | Message |
|---|---|
| `/topic/auctions/{id}` | The auction view after every change |
| `/topic/auctions/{id}/bids` | Each new bid |
| `/topic/feed` | Marketplace ticker: bids, new listings and sales, each with a `type` and `auctionId` |
| `/topic/cluster` | Cluster events as they happen |
| `/user/queue/notifications` | Your notifications |

Each node publishes to Redis and every node relays to its own sockets, so it doesn't matter which node a client is connected to.

## Example

```bash
TOKEN=$(curl -s -X POST localhost/api/auth/login -H 'Content-Type: application/json' \
  -d '{"login":"aarav","password":"Demo@12345"}' | jq -r .token)

ID=$(curl -s 'localhost/api/auctions?sort=ending&size=1' | jq -r '.items[0].id')

curl -s -X POST localhost/api/auctions/$ID/bids \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"amount": 20000, "maxAmount": 26000}' | jq '{leading, message}'
```
