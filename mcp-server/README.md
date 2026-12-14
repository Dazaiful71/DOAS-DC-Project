# DOAS MCP server

Lets any [Model Context Protocol](https://modelcontextprotocol.io) client (Claude Desktop, Claude Code, Cursor and others) search, inspect and bid on a DOAS deployment.

| Tool | What it does |
|------|--------------|
| `search_auctions` | Natural-language search ("vintage watches under 10k ending today") |
| `get_auction` | Price, minimum next bid, reserve, buy-now, time left, seller rating |
| `get_bid_history` | Bids with Lamport timestamps and the node that accepted them |
| `estimate_price` | AI estimate of the final price from comparable sales |
| `place_bid` | Bid, optionally with a proxy maximum |
| `watch_auction` | Add or remove from the watchlist |
| `my_activity` | Winning/outbid status, watchlist, notifications |
| `wallet` | Balance, held and available funds |
| `cluster_status` | Live nodes and the elected coordinator |

## Setup

```bash
cd mcp-server && npm install
```

Add it to your client's MCP config:

```json
{
  "mcpServers": {
    "doas": {
      "command": "node",
      "args": ["/absolute/path/to/mcp-server/index.js"],
      "env": {
        "DOAS_URL": "http://localhost",
        "DOAS_USERNAME": "aarav",
        "DOAS_PASSWORD": "Demo@12345"
      }
    }
  }
}
```

Read-only tools work without an account. `DOAS_TOKEN` (a JWT from `/api/auth/login`) can be used instead of a username and password.
