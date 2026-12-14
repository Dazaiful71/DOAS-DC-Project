-- DOAS schema. All timestamps are UTC (timestamptz).

CREATE TABLE users (
    id              UUID PRIMARY KEY,
    username        VARCHAR(40)  NOT NULL UNIQUE,
    email           VARCHAR(120) NOT NULL UNIQUE,
    password_hash   VARCHAR(100) NOT NULL,
    role            VARCHAR(16)  NOT NULL DEFAULT 'USER',
    display_name    VARCHAR(80),
    avatar_url      VARCHAR(500),
    bio             VARCHAR(500),
    location        VARCHAR(80),
    balance         NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (balance >= 0),
    rating_avg      NUMERIC(3,2)  NOT NULL DEFAULT 0,
    rating_count    INTEGER       NOT NULL DEFAULT 0,
    banned          BOOLEAN       NOT NULL DEFAULT FALSE,
    register_ip     VARCHAR(64),
    last_login_ip   VARCHAR(64),
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE auctions (
    id                UUID PRIMARY KEY,
    seller_id         UUID NOT NULL REFERENCES users(id),
    title             VARCHAR(140) NOT NULL,
    description       TEXT NOT NULL,
    category          VARCHAR(40)  NOT NULL,
    item_condition    VARCHAR(20)  NOT NULL DEFAULT 'GOOD',
    image_urls        JSONB        NOT NULL DEFAULT '[]'::jsonb,
    tags              JSONB        NOT NULL DEFAULT '[]'::jsonb,
    starting_price    NUMERIC(14,2) NOT NULL CHECK (starting_price > 0),
    current_price     NUMERIC(14,2) NOT NULL,
    reserve_price     NUMERIC(14,2),
    buy_now_price     NUMERIC(14,2),
    min_increment     NUMERIC(14,2),
    bid_count         INTEGER NOT NULL DEFAULT 0,
    leader_id         UUID REFERENCES users(id),
    leader_max        NUMERIC(14,2),
    watch_count       INTEGER NOT NULL DEFAULT 0,
    view_count        INTEGER NOT NULL DEFAULT 0,
    start_time        TIMESTAMPTZ NOT NULL,
    end_time          TIMESTAMPTZ NOT NULL,
    original_end_time TIMESTAMPTZ NOT NULL,
    extension_count   INTEGER NOT NULL DEFAULT 0,
    status            VARCHAR(20) NOT NULL,
    moderation_note   VARCHAR(500),
    winner_id         UUID REFERENCES users(id),
    final_price       NUMERIC(14,2),
    fence_token       BIGINT NOT NULL DEFAULT 0,
    version           BIGINT NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    search_vector     TSVECTOR GENERATED ALWAYS AS (
        setweight(to_tsvector('english', coalesce(title, '')), 'A') ||
        setweight(to_tsvector('english', coalesce(category, '')), 'B') ||
        setweight(to_tsvector('english', coalesce(description, '')), 'C')
    ) STORED
);
CREATE INDEX idx_auctions_status_end ON auctions(status, end_time);
CREATE INDEX idx_auctions_category ON auctions(category);
CREATE INDEX idx_auctions_seller ON auctions(seller_id);
CREATE INDEX idx_auctions_search ON auctions USING GIN(search_vector);

CREATE TABLE bids (
    id          UUID PRIMARY KEY,
    auction_id  UUID NOT NULL REFERENCES auctions(id) ON DELETE CASCADE,
    bidder_id   UUID NOT NULL REFERENCES users(id),
    amount      NUMERIC(14,2) NOT NULL,
    kind        VARCHAR(16) NOT NULL,
    lamport     BIGINT NOT NULL,
    node_id     INTEGER NOT NULL,
    fence_token BIGINT NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_bids_auction ON bids(auction_id, created_at DESC);
CREATE INDEX idx_bids_bidder ON bids(bidder_id, created_at DESC);

CREATE TABLE watchlist (
    user_id    UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    auction_id UUID NOT NULL REFERENCES auctions(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, auction_id)
);

CREATE TABLE notifications (
    id         UUID PRIMARY KEY,
    user_id    UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type       VARCHAR(30) NOT NULL,
    title      VARCHAR(160) NOT NULL,
    body       VARCHAR(500),
    link       VARCHAR(300),
    is_read    BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_notifications_user ON notifications(user_id, created_at DESC);

CREATE TABLE wallet_transactions (
    id            UUID PRIMARY KEY,
    user_id       UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type          VARCHAR(20) NOT NULL,
    amount        NUMERIC(14,2) NOT NULL,
    balance_after NUMERIC(14,2) NOT NULL,
    reference     VARCHAR(200),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_wallet_user ON wallet_transactions(user_id, created_at DESC);

CREATE TABLE orders (
    id           UUID PRIMARY KEY,
    auction_id   UUID NOT NULL UNIQUE REFERENCES auctions(id),
    buyer_id     UUID NOT NULL REFERENCES users(id),
    seller_id    UUID NOT NULL REFERENCES users(id),
    amount       NUMERIC(14,2) NOT NULL,
    fee          NUMERIC(14,2) NOT NULL DEFAULT 0,
    status       VARCHAR(20) NOT NULL,
    tracking     VARCHAR(120),
    note         VARCHAR(500),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    shipped_at   TIMESTAMPTZ,
    completed_at TIMESTAMPTZ
);
CREATE INDEX idx_orders_buyer ON orders(buyer_id);
CREATE INDEX idx_orders_seller ON orders(seller_id);

CREATE TABLE ratings (
    id         UUID PRIMARY KEY,
    order_id   UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    rater_id   UUID NOT NULL REFERENCES users(id),
    ratee_id   UUID NOT NULL REFERENCES users(id),
    stars      INTEGER NOT NULL CHECK (stars BETWEEN 1 AND 5),
    comment    VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (order_id, rater_id)
);
CREATE INDEX idx_ratings_ratee ON ratings(ratee_id);

-- Distributed coordination audit trail (elections, clock sync, node up/down)
CREATE TABLE cluster_events (
    id         BIGSERIAL PRIMARY KEY,
    type       VARCHAR(40) NOT NULL,
    node_id    INTEGER NOT NULL,
    epoch      BIGINT NOT NULL DEFAULT 0,
    lamport    BIGINT NOT NULL DEFAULT 0,
    detail     TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_cluster_events_created ON cluster_events(created_at DESC);

-- Two-phase commit decision log (durable coordinator decisions)
CREATE TABLE transaction_log (
    id             BIGSERIAL PRIMARY KEY,
    tx_id          VARCHAR(64) NOT NULL UNIQUE,
    auction_id     UUID NOT NULL,
    coordinator_id INTEGER NOT NULL,
    epoch          BIGINT NOT NULL,
    state          VARCHAR(16) NOT NULL,
    participants   JSONB NOT NULL DEFAULT '[]'::jsonb,
    votes          JSONB NOT NULL DEFAULT '{}'::jsonb,
    detail         VARCHAR(500),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at     TIMESTAMPTZ
);
CREATE INDEX idx_txlog_auction ON transaction_log(auction_id);
CREATE INDEX idx_txlog_created ON transaction_log(created_at DESC);

CREATE TABLE bid_agents (
    id             UUID PRIMARY KEY,
    user_id        UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    auction_id     UUID NOT NULL REFERENCES auctions(id) ON DELETE CASCADE,
    max_budget     NUMERIC(14,2) NOT NULL,
    strategy       VARCHAR(600) NOT NULL,
    status         VARCHAR(20) NOT NULL,
    last_action_at TIMESTAMPTZ,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, auction_id)
);

CREATE TABLE agent_log (
    id         BIGSERIAL PRIMARY KEY,
    agent_id   UUID NOT NULL REFERENCES bid_agents(id) ON DELETE CASCADE,
    action     VARCHAR(16) NOT NULL,
    amount     NUMERIC(14,2),
    reasoning  TEXT,
    provider   VARCHAR(30),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_agent_log_agent ON agent_log(agent_id, created_at DESC);

CREATE TABLE fraud_flags (
    id             UUID PRIMARY KEY,
    auction_id     UUID REFERENCES auctions(id) ON DELETE CASCADE,
    user_id        UUID REFERENCES users(id) ON DELETE CASCADE,
    seller_id      UUID REFERENCES users(id) ON DELETE CASCADE,
    kind           VARCHAR(30) NOT NULL,
    score          INTEGER NOT NULL,
    reasons        JSONB NOT NULL DEFAULT '[]'::jsonb,
    status         VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    ai_explanation TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (kind, user_id, seller_id)
);
