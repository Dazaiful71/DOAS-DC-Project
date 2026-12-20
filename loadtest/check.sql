-- DOAS correctness checker. Run after a load test (and after chaos) against the cluster's database.
-- Every row is one invariant with the number of rows that break it; anything but 0 is a bug.
-- Bids on one auction are ordered by fence token (strictly increasing per lock holder, from Redis
-- INCR) and then by time, which inside one request is the order the bids were written.

WITH ordered AS (
    SELECT b.*, row_number() OVER (PARTITION BY auction_id ORDER BY fence_token, created_at, amount) AS seq,
           lag(amount) OVER (PARTITION BY auction_id ORDER BY fence_token, created_at, amount) AS prev_amount,
           lag(fence_token) OVER (PARTITION BY auction_id ORDER BY fence_token, created_at, amount) AS prev_fence
    FROM bids b
),
last_bid AS (
    SELECT DISTINCT ON (auction_id) auction_id, bidder_id, amount
    FROM bids ORDER BY auction_id, fence_token DESC, created_at DESC, amount DESC
),
ledger AS (
    SELECT user_id, sum(amount) AS total FROM wallet_transactions GROUP BY user_id
),
checks AS (
    SELECT 1 AS n, 'bid counter matches stored bids' AS invariant,
           (SELECT count(*) FROM auctions a
             WHERE a.bid_count <> (SELECT count(*) FROM bids b WHERE b.auction_id = a.id)) AS violations
    UNION ALL
    SELECT 2, 'every new request outbid the previous one',
           (SELECT count(*) FROM ordered WHERE prev_fence IS NOT NULL AND fence_token <> prev_fence AND amount <= prev_amount)
    UNION ALL
    SELECT 3, 'bids inside one request never go down',
           (SELECT count(*) FROM ordered WHERE prev_fence IS NOT NULL AND fence_token = prev_fence AND amount < prev_amount)
    UNION ALL
    SELECT 4, 'no bid was written twice',
           (SELECT count(*) FROM (SELECT 1 FROM bids GROUP BY auction_id, bidder_id, amount, fence_token, kind HAVING count(*) > 1) d)
    UNION ALL
    SELECT 5, 'price equals the last bid',
           (SELECT count(*) FROM auctions a JOIN last_bid l ON l.auction_id = a.id
             WHERE a.current_price <> l.amount)
    UNION ALL
    SELECT 6, 'leader is whoever placed the last bid',
           (SELECT count(*) FROM auctions a JOIN last_bid l ON l.auction_id = a.id
             WHERE a.leader_id IS DISTINCT FROM l.bidder_id)
    UNION ALL
    SELECT 7, 'no bid landed after the auction closed',
           (SELECT count(*) FROM bids b JOIN auctions a ON a.id = b.auction_id
             WHERE a.status IN ('SOLD', 'UNSOLD') AND b.created_at > a.end_time + interval '1 second')
    UNION ALL
    SELECT 8, 'sold auctions went to the leader at the final price',
           (SELECT count(*) FROM auctions a
             WHERE a.status = 'SOLD' AND (a.winner_id IS DISTINCT FROM a.leader_id OR a.final_price <> a.current_price))
    UNION ALL
    SELECT 9, 'every sold auction has exactly one order',
           (SELECT count(*) FROM auctions a
             WHERE a.status = 'SOLD' AND (SELECT count(*) FROM orders o WHERE o.auction_id = a.id) <> 1)
    UNION ALL
    SELECT 10, 'unsold auctions have no order',
           (SELECT count(*) FROM auctions a JOIN orders o ON o.auction_id = a.id WHERE a.status <> 'SOLD')
    UNION ALL
    SELECT 11, 'each auction won through 2PC charged the winner exactly once',
           (SELECT count(*) FROM orders o JOIN auctions a ON a.id = o.auction_id
             WHERE o.status <> 'PAYMENT_FAILED'
               AND EXISTS (SELECT 1 FROM transaction_log t WHERE t.auction_id = o.auction_id AND t.state = 'COMMITTED')
               AND (SELECT count(*) FROM wallet_transactions w
                     WHERE w.user_id = o.buyer_id AND w.type = 'PURCHASE' AND w.amount = -o.amount
                       AND w.reference = 'Won: ' || a.title || ' (held in escrow)') <> 1)
    UNION ALL
    SELECT 12, 'wallet balance equals the sum of its ledger',
           (SELECT count(*) FROM users u LEFT JOIN ledger l ON l.user_id = u.id
             WHERE u.balance <> coalesce(l.total, 0))
    UNION ALL
    SELECT 13, 'no negative balances',
           (SELECT count(*) FROM users WHERE balance < 0)
    UNION ALL
    SELECT 14, 'held money never exceeds the balance',
           (SELECT count(*) FROM users u
             WHERE (SELECT coalesce(sum(coalesce(a.leader_max, a.current_price)), 0) FROM auctions a
                     WHERE a.leader_id = u.id AND a.status = 'ACTIVE') > u.balance)
    UNION ALL
    SELECT 15, 'no expired auction left open',
           (SELECT count(*) FROM auctions WHERE status = 'ACTIVE' AND end_time < now() - interval '60 seconds')
    UNION ALL
    SELECT 16, 'no two-phase commit left undecided',
           (SELECT count(*) FROM transaction_log WHERE state = 'PREPARING' AND created_at < now() - interval '60 seconds')
)
SELECT n AS "#", invariant, violations,
       CASE WHEN violations = 0 THEN 'PASS' ELSE 'FAIL' END AS result
FROM checks ORDER BY n;
