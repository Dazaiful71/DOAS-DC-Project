#!/usr/bin/env bash
# One-shot setup of the whole DOAS cluster on a free Oracle Cloud VM (or any Ubuntu 22.04/24.04 box).
# Safe to run again: it updates the code and restarts what changed.
#
#   curl -fsSL https://raw.githubusercontent.com/Dazaiful71/DOAS-DC-Project/main/deploy/oracle-free.sh | \
#     DOMAIN=doas-demo.duckdns.org DUCKDNS_TOKEN=xxxxxxxx bash
#
# Optional: GOOGLE_AI_API_KEY=... to switch the AI features from rule-based fallbacks to Gemini.
set -euo pipefail

DOMAIN=${DOMAIN:?set DOMAIN, e.g. DOMAIN=doas-demo.duckdns.org}
REPO=${REPO:-https://github.com/Dazaiful71/DOAS-DC-Project.git}
DIR=${DIR:-/opt/doas}

say() { printf '\n\033[1;33m==> %s\033[0m\n' "$*"; }

say "Docker"
if ! command -v docker >/dev/null; then
  curl -fsSL https://get.docker.com | sudo sh
  sudo usermod -aG docker "$USER" || true
fi

say "Firewall: allow HTTP and HTTPS"
# Oracle's Ubuntu images ship iptables rules that drop everything except SSH, even after the
# cloud security list allows 80/443. Insert accept rules ahead of the final REJECT and persist them.
for port in 80 443; do
  sudo iptables -C INPUT -p tcp --dport "$port" -j ACCEPT 2>/dev/null || sudo iptables -I INPUT 5 -p tcp --dport "$port" -j ACCEPT
done
if command -v netfilter-persistent >/dev/null; then sudo netfilter-persistent save; fi

if [ -n "${DUCKDNS_TOKEN:-}" ]; then
  say "DuckDNS: point $DOMAIN at this server every 5 minutes"
  sub=${DOMAIN%%.duckdns.org}
  line="*/5 * * * * curl -fsS 'https://www.duckdns.org/update?domains=$sub&token=$DUCKDNS_TOKEN&ip=' >/dev/null 2>&1"
  ( crontab -l 2>/dev/null | grep -v duckdns.org ; echo "$line" ) | crontab -
  curl -fsS "https://www.duckdns.org/update?domains=$sub&token=$DUCKDNS_TOKEN&ip=" && echo
fi

say "Code in $DIR"
if [ -d "$DIR/.git" ]; then
  sudo git -C "$DIR" pull --ff-only
else
  sudo git clone "$REPO" "$DIR"
fi
sudo chown -R "$USER" "$DIR"
cd "$DIR"

if [ ! -f .env ]; then
  say "Secrets: writing .env with fresh random values"
  cat > .env <<EOF
JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')
POSTGRES_PASSWORD=$(openssl rand -hex 16)
REDIS_PASSWORD=$(openssl rand -hex 16)
GRAFANA_ADMIN_PASSWORD=$(openssl rand -hex 12)
GOOGLE_AI_API_KEY=${GOOGLE_AI_API_KEY:-}
DOMAIN=$DOMAIN
CORS_ORIGINS=https://$DOMAIN
WEB_PORT=8080
SEED_DEMO_DATA=true
NODE_MEM_LIMIT=${NODE_MEM_LIMIT:-1g}
EOF
  chmod 600 .env
fi

say "Starting the cluster with automatic HTTPS (first build takes a few minutes)"
sudo docker compose --profile tls up -d --build

say "Waiting for the three nodes"
for i in $(seq 1 90); do
  n=$(sudo docker compose ps --format '{{.Service}} {{.Health}}' | grep -c 'auction-server-[123] healthy' || true)
  [ "$n" = "3" ] && break
  sleep 3
done
sudo docker compose ps
echo
echo "Live at https://$DOMAIN  (cluster view: https://$DOMAIN/cluster, metrics: https://$DOMAIN/grafana/)"
echo "Grafana admin password is in $DIR/.env"
