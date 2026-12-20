# Deploying DOAS

The whole stack is one `docker compose` file: PostgreSQL, Redis, three auction nodes, the nginx front end and an optional Caddy for HTTPS. Any Linux host with Docker runs it.

## Free, permanent hosting (Oracle Cloud Always Free)

Oracle's Always Free tier includes an ARM machine with up to 4 cores and 24 GB of RAM that never expires, which is enough for the full three-node cluster plus Prometheus and Grafana. Together with a free DuckDNS name and Caddy's automatic HTTPS, the demo costs nothing.

1. **Sign up** at [cloud.oracle.com](https://cloud.oracle.com/). Oracle asks for a card to verify you are a person; Always Free resources are never charged.
2. **Create the VM:** Compute > Instances > Create instance. Image: Ubuntu 24.04. Shape: `VM.Standard.A1.Flex` with 2 OCPUs and 12 GB (or the full 4 and 24). Paste your SSH public key and create it. If Oracle reports "out of capacity", try another availability domain or try again later.
3. **Open the ports:** on the instance's subnet, open its security list and add ingress rules for TCP 80 and 443 from `0.0.0.0/0`.
4. **Get a name:** sign in at [duckdns.org](https://www.duckdns.org/), add a subdomain (for example `doas-demo`) and copy the token shown at the top.
5. **Install:** SSH in (`ssh ubuntu@<public-ip>`) and run

   ```bash
   curl -fsSL https://raw.githubusercontent.com/Dazaiful71/DOAS-DC-Project/main/deploy/oracle-free.sh | \
     DOMAIN=doas-demo.duckdns.org DUCKDNS_TOKEN=<your-token> bash
   ```

   The script installs Docker, opens the VM's own firewall, keeps DuckDNS pointed at the server, writes a `.env` with fresh random secrets and starts everything with HTTPS. After a few minutes the site is live at `https://doas-demo.duckdns.org`.
6. **Auto-deploy (optional):** in the GitHub repository add the secrets `DEPLOY_HOST` (the public IP), `DEPLOY_USER` (`ubuntu`) and `DEPLOY_SSH_KEY` (a private key allowed on the VM). From then on every push to `main` that passes CI redeploys the server (`.github/workflows/deploy.yml`).

The rest of this guide covers any other Linux server.

## 1. A server

| Size | Good for |
|---|---|
| 2 vCPU, 4 GB RAM | A demo or a small community. All three nodes fit comfortably. |
| 4 vCPU, 8 GB RAM | Hundreds of concurrent bidders. |

Each node's JVM uses up to 70% of the memory its container is given (`backend/Dockerfile`); add `mem_limit` per node in the compose file if you want hard caps. Ubuntu 24.04 with Docker Engine works well:

```bash
curl -fsSL https://get.docker.com | sh
sudo usermod -aG docker $USER   # log out and back in
```

Open ports 80 and 443 in the firewall. Nothing else needs to be reachable from outside: Postgres, Redis, RMI and the node ports stay on the internal Docker network.

## 2. Configure

```bash
git clone https://github.com/Dazaiful71/DOAS-DC-Project.git
cd DOAS-DC-Project
cp .env.example .env
```

Edit `.env`:

```bash
JWT_SECRET=$(openssl rand -base64 48)        # paste the output, never reuse the example
POSTGRES_PASSWORD=$(openssl rand -hex 16)
REDIS_PASSWORD=$(openssl rand -hex 16)
GOOGLE_AI_API_KEY=...                         # optional, from aistudio.google.com/apikey
DOMAIN=auction.yourdomain.com
CORS_ORIGINS=https://auction.yourdomain.com
WEB_PORT=8080                                 # Caddy takes 80 and 443
SEED_DEMO_DATA=true                           # false for an empty marketplace
```

`.env` is git-ignored. Keep it that way.

## 3. DNS

Create an `A` record for `DOMAIN` pointing at the server's IP (and `AAAA` for IPv6, if you have it). Wait until `dig +short auction.yourdomain.com` returns the IP: Caddy needs it to get a certificate.

## 4. Start

```bash
docker compose --profile tls up -d --build
./manage.sh status
```

The first build takes a few minutes (Maven and npm run inside Docker). After that, Caddy fetches a Let's Encrypt certificate on its own and renews it. Open `https://auction.yourdomain.com`.

Without a domain, skip the `tls` profile and leave `WEB_PORT=80`. The site is then plain HTTP on the server's IP.

## 5. After the first start

- **Don't run a public site with the demo accounts.** Their passwords are published in the README. For a real launch set `SEED_DEMO_DATA=false` before the first start (or run `./manage.sh reset` after changing it), register your own account, and promote it as below.
- To make someone an admin: `PUT /api/admin/users/{id}/role` with `{"role":"ADMIN"}` from an existing admin, or directly in the database:

  ```bash
  docker compose exec postgres psql -U auctionuser -d auctiondb -c "update users set role='ADMIN' where username='you';"
  ```

## Updating

```bash
git pull
./manage.sh rolling
```

`rolling` rebuilds the images, then replaces one node at a time and waits for each to be healthy before moving on. Leadership moves to a surviving node during the restart, so live auctions keep running. Database migrations are run by Flyway when the first new node starts; keep them backward compatible (add columns, don't rename them) so old and new nodes can run side by side for the minute a rollout takes.

If only the front end changed:

```bash
docker compose up -d --build --no-deps web
```

## Backups

Everything that matters is in two volumes: `pgdata` (the database) and `uploads` (images people uploaded).

```bash
# database
docker compose exec -T postgres pg_dump -U auctionuser -Fc auctiondb > doas-$(date +%F).dump
# restore
docker compose exec -T postgres pg_restore -U auctionuser -d auctiondb --clean < doas-2026-12-14.dump

# uploads
docker run --rm -v doas-dc-project_uploads:/u -v "$PWD":/b alpine tar czf /b/uploads-$(date +%F).tgz -C /u .
```

The volume name prefix is the folder name; `docker volume ls` shows it. A daily `pg_dump` from cron is enough for most uses. Redis holds only locks, the lease, rate-limit counters and pub/sub, so it doesn't need backing up.

## Logs and health

```bash
./manage.sh logs                 # everything
./manage.sh logs auction-server-2
docker compose logs -f | grep "\[cluster\]"   # elections, 2PC, clock sync
curl -s localhost:8080/api/cluster/summary    # who leads, which epoch
```

Each node has a Docker health check on its actuator endpoint; `docker compose ps` shows the result. The actuator isn't exposed through nginx.

## Things to know

- **Sticky WebSockets.** nginx routes `/ws` by client IP so a socket stays on one node. Every node relays every event through Redis, so it doesn't matter which one.
- **Client addresses and proxies.** Rate limits and fraud checks key on the client's IP. nginx works it out itself and believes `X-Forwarded-For` only from proxies on a private network (the bundled Caddy, a Cloudflare Tunnel container), so a visitor can't fake an address to dodge the limits. If you put another proxy or CDN in front with a public address, such as Cloudflare's orange-cloud DNS proxy, add its IP ranges as `set_real_ip_from` lines in `nginx/nginx.conf`; otherwise every visitor appears to come from the proxy. Allow WebSocket upgrades on `/ws`.
- **More nodes.** Copy an `auction-server-N` block in `docker-compose.yml`, give it a new `SERVER_ID` and `RMI_PORT`, add it to every node's `PEER_SERVERS` and to the `upstream` in `nginx/nginx.conf`.
- **Gemini costs.** The interactive features use the cheaper flash-lite model. Agents wake every 10 s (`AI_AGENT_INTERVAL_MS`) but only ask Gemini when the price changed, in an auction's last 5 minutes, or every 5 minutes otherwise, and never while they're winning. Leave the key empty to run entirely on the rule-based fallbacks.
- **Money is simulated.** There are no payment rails. Wiring in a real gateway means replacing `WalletService.deposit/withdraw` and the escrow release in `OrderService`.
