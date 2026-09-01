#!/usr/bin/env bash
# Ships the application to the app box. Safe to re-run; that is how you deploy an update.
set -euo pipefail

APP_IP="${1:?usage: deploy-app.sh <app-public-ip> [ssh-key]}"
SSH_KEY="${2:-$HOME/.ssh/id_ed25519}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SSH="ssh -i $SSH_KEY -o StrictHostKeyChecking=accept-new ubuntu@$APP_IP"

[ -f "$HERE/.env" ] || { echo "deploy/.env is missing. Copy .env.example and fill it in."; exit 1; }

echo "==> refusing to deploy placeholder secrets"
grep -qE '^(JWT_SECRET|INTERNAL_API_KEY|DB_PASSWORD)=\s*$' "$HERE/.env" \
  && { echo "One of JWT_SECRET / INTERNAL_API_KEY / DB_PASSWORD is empty."; exit 1; }
grep -q 'change-me' "$HERE/.env" \
  && { echo "A placeholder value is still in .env."; exit 1; }

echo "==> waiting for the box to finish bootstrapping"
for i in $(seq 1 60); do
  $SSH 'test -f /opt/versus/BOOTSTRAPPED && command -v docker' >/dev/null 2>&1 && break
  sleep 10
done

echo "==> copying compose file, env and problems"
$SSH 'mkdir -p /opt/versus/deploy'
scp -i "$SSH_KEY" "$HERE/docker-compose.prod.yml" "$HERE/Caddyfile" "$HERE/.env" ubuntu@"$APP_IP":/opt/versus/deploy/
$SSH 'chmod 600 /opt/versus/deploy/.env'
# Problems are files, not part of any image — so a problem set update needs no rebuild.
rsync -az --delete -e "ssh -i $SSH_KEY" "$HERE/../problems/" ubuntu@"$APP_IP":/opt/versus/problems/

echo "==> logging in to ECR and pulling images"
REGION="$(grep -E '^REGISTRY=' "$HERE/.env" | cut -d= -f2 | cut -d. -f4)"
$SSH "set -a; . /opt/versus/deploy/.env; set +a
  aws ecr get-login-password --region $REGION \
    | sudo docker login --username AWS --password-stdin \$REGISTRY
  cd /opt/versus/deploy && sudo -E HOME=/root docker compose -f docker-compose.prod.yml pull"

echo "==> starting"
$SSH 'cd /opt/versus/deploy && set -a && . ./.env && set +a &&
      sudo -E HOME=/root SPRING_PROFILES_ACTIVE=prod docker compose -f docker-compose.prod.yml up -d'

echo "==> health check"
for i in $(seq 1 30); do
  sleep 5
  if curl -sf --max-time 8 "http://$APP_IP/health" >/dev/null 2>&1; then
    echo "UP: http://$APP_IP"; curl -s "http://$APP_IP/health"; echo; exit 0
  fi
done
echo "Did not come up. Check: $SSH 'cd /opt/versus/deploy && sudo docker compose logs --tail=80'"
exit 1
