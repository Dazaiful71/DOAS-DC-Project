#!/usr/bin/env bash
# DOAS: everyday commands for the Docker Compose stack.
# Usage: ./manage.sh <command> [args]
set -euo pipefail
cd "$(dirname "$0")"

GOLD='\033[0;33m'; GREEN='\033[0;32m'; RED='\033[0;31m'; DIM='\033[2m'; NC='\033[0m'
say()  { echo -e "${GOLD}==>${NC} $*"; }
ok()   { echo -e "${GREEN}ok${NC} $*"; }
fail() { echo -e "${RED}error${NC} $*" >&2; exit 1; }

need_docker() { docker info >/dev/null 2>&1 || fail "Docker is not running."; }
need_env() {
  if [ ! -f .env ]; then
    cp .env.example .env
    say "Created .env from .env.example. Add GOOGLE_AI_API_KEY to turn on Gemini features."
  fi
}

wait_healthy() {
  say "Waiting for the cluster to answer..."
  for _ in $(seq 1 60); do
    if curl -fs "http://localhost:${WEB_PORT:-80}/api/cluster/summary" >/dev/null 2>&1; then
      ok "DOAS is up at http://localhost:${WEB_PORT:-80}"
      return 0
    fi
    sleep 3
  done
  fail "The stack did not become healthy. Run: ./manage.sh logs"
}

case "${1:-help}" in
  up|start)
    need_docker; need_env
    say "Building and starting postgres, redis, three auction nodes and the web edge..."
    docker compose up -d --build
    wait_healthy
    ;;
  down|stop)
    need_docker
    docker compose down
    ok "Stopped. Data is kept in Docker volumes."
    ;;
  restart)
    need_docker
    docker compose restart
    wait_healthy
    ;;
  rolling)
    # Rebuild and restart one node at a time: the site stays up and leadership moves between nodes.
    need_docker
    docker compose build auction-server-1 auction-server-2 auction-server-3 web
    for n in 1 2 3; do
      say "Replacing node $n"
      docker compose up -d --no-deps "auction-server-$n"
      for _ in $(seq 1 60); do
        [ "$(docker inspect -f '{{.State.Health.Status}}' "$(docker compose ps -q "auction-server-$n")")" = healthy ] && break
        sleep 3
      done
    done
    docker compose up -d --no-deps web
    wait_healthy
    ;;
  status|ps)
    need_docker
    docker compose ps
    echo
    curl -fs "http://localhost:${WEB_PORT:-80}/api/cluster/summary" && echo || echo -e "${DIM}cluster not reachable${NC}"
    ;;
  logs)
    need_docker
    shift
    docker compose logs -f --tail=200 "$@"
    ;;
  reset)
    need_docker
    read -r -p "Delete all auctions, users and uploads and reseed the demo? [y/N] " answer
    [ "${answer:-n}" = "y" ] || { echo "Cancelled."; exit 0; }
    docker compose down -v
    docker compose up -d --build
    wait_healthy
    ;;
  test)
    need_docker
    say "Backend tests"
    # Integration tests start their own Postgres and Redis through the host's Docker socket.
    docker run --rm -v "$PWD/backend:/app" -v doas-m2:/root/.m2 -v /var/run/docker.sock:/var/run/docker.sock --add-host=host.docker.internal:host-gateway \
      -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e TESTCONTAINERS_RYUK_DISABLED=true \
      -w /app maven:3.9-eclipse-temurin-21 mvn -q test
    say "Frontend build"
    (cd frontend && npm ci --no-audit --no-fund && npm run build)
    ok "All checks passed"
    ;;
  tls)
    need_docker; need_env
    say "Starting with automatic HTTPS for \$DOMAIN (set DOMAIN and WEB_PORT=8080 in .env first)"
    docker compose --profile tls up -d --build
    ;;
  help|*)
    cat <<EOF
DOAS management

  ./manage.sh up        Build and start everything, then wait until it answers
  ./manage.sh down      Stop the stack (data is kept)
  ./manage.sh restart   Restart all containers
  ./manage.sh rolling   Rebuild and replace nodes one by one with no downtime
  ./manage.sh status    Containers plus the live cluster view
  ./manage.sh logs [s]  Follow logs, optionally for one service (e.g. auction-server-1)
  ./manage.sh reset     Wipe data and reseed the demo (asks first)
  ./manage.sh test      Run backend tests and a frontend production build
  ./manage.sh tls       Start with the Caddy HTTPS profile
EOF
    ;;
esac
