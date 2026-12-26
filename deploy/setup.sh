#!/usr/bin/env bash
# Installs and starts Tomato Live on a fresh Ubuntu 24.04 server. Run it again to
# deploy the newest version; secrets and data are kept.
#
#   curl -fsSL https://raw.githubusercontent.com/venkyjada836/tomato-live/main/deploy/setup.sh | sudo bash
#
# Optional: "sudo DOMAIN=api.example.com bash" to use your own domain.
set -euo pipefail

main() {
    local repo=https://github.com/venkyjada836/tomato-live.git
    local dir=/opt/tomato-live
    local env_file=$dir/deploy/.env

    [ "$(id -u)" -eq 0 ] || { echo "Run this with sudo."; exit 1; }

    echo "== Installing Docker"
    export DEBIAN_FRONTEND=noninteractive
    apt-get update -q
    apt-get install -yq docker.io docker-compose-v2 docker-buildx git curl openssl
    systemctl enable --now docker

    if [ ! -f /swapfile ]; then
        echo "== Adding 2 GB of swap"
        fallocate -l 2G /swapfile
        chmod 600 /swapfile
        mkswap /swapfile
        swapon /swapfile
        echo '/swapfile none swap sw 0 0' >> /etc/fstab
    fi

    echo "== Getting the code"
    if [ -d "$dir/.git" ]; then
        git -C "$dir" pull --ff-only
    else
        git clone "$repo" "$dir"
    fi

    if [ ! -f "$env_file" ]; then
        echo "== Creating secrets"
        umask 077
        cat > "$env_file" <<EOF
DB_PASSWORD=$(openssl rand -hex 24)
RABBITMQ_PASSWORD=$(openssl rand -hex 24)
JWT_SECRET=$(openssl rand -hex 48)
ADMIN_EMAIL=admin@tomato.demo
ADMIN_PASSWORD=$(openssl rand -hex 16)
DEMO_PASSWORD=tomato-demo-2026
EVALUATION_ENABLED=true
PAYMENT_WEBHOOK_SECRET=whsec_aiopen_r2_test
EOF
    fi

    # Without a domain, sslip.io gives the server's IP address a name.
    local domain=${DOMAIN:-$(curl -4fsS https://checkip.amazonaws.com | tr -d '\n' | tr . -).sslip.io}
    sed -i '/^DOMAIN=/d' "$env_file"
    echo "DOMAIN=$domain" >> "$env_file"

    echo "== Building and starting (the first time takes several minutes)"
    cd "$dir/deploy"
    docker compose -f compose.prod.yaml up -d --build --remove-orphans
    docker image prune -f > /dev/null

    echo "== Waiting for https://$domain"
    for _ in $(seq 60); do
        if curl -fsS "https://$domain/actuator/health" 2> /dev/null | grep -q UP; then
            echo
            echo "LIVE:  https://$domain"
            echo "Docs:  https://$domain/docs"
            echo "Admin login (keep it private): sudo grep ADMIN $env_file"
            return
        fi
        sleep 5
    done
    echo "Not reachable yet. Recent logs:"
    docker compose -f compose.prod.yaml ps
    docker compose -f compose.prod.yaml logs --tail 60 app caddy
    exit 1
}

# Called last, so an interrupted download never runs half a script.
main "$@"
