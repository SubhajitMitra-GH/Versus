#!/usr/bin/env bash
# Installs Judge0 on the judge box. Run once, after `terraform apply`.
#
# Judge0's passwords are generated here rather than in Terraform or user-data, because
# anything in user-data stays readable in the instance metadata forever.
set -euo pipefail

JUDGE_IP="${1:?usage: deploy-judge.sh <judge-public-ip> [ssh-key]}"
SSH_KEY="${2:-$HOME/.ssh/id_ed25519}"
SSH="ssh -i $SSH_KEY -o StrictHostKeyChecking=accept-new ubuntu@$JUDGE_IP"

echo "==> waiting for first-boot bootstrap (it reboots for the cgroup v1 flag)"
for i in $(seq 1 60); do
  if $SSH 'test -f /opt/judge0/BOOTSTRAPPED && command -v docker' >/dev/null 2>&1; then break; fi
  sleep 10
done

echo "==> confirming cgroup v1 is active (Judge0 cannot run without it)"
$SSH 'test ! -f /sys/fs/cgroup/cgroup.controllers' \
  || { echo "FAILED: still cgroup v2. Check /etc/default/grub and reboot."; exit 1; }

echo "==> fetching Judge0 v1.13.1"
$SSH 'set -e
  cd /opt/judge0
  if [ ! -f docker-compose.yml ]; then
    curl -sL -o j.zip https://github.com/judge0/judge0/releases/download/v1.13.1/judge0-v1.13.1.zip
    unzip -oq j.zip && mv judge0-v1.13.1/* . && rmdir judge0-v1.13.1 && rm j.zip
  fi'

echo "==> generating passwords and tuning workers"
$SSH 'set -e
  cd /opt/judge0
  grep -q "^REDIS_PASSWORD=$" judge0.conf && \
    sed -i "s/^REDIS_PASSWORD=$/REDIS_PASSWORD=$(openssl rand -hex 24)/" judge0.conf
  grep -q "^POSTGRES_PASSWORD=$" judge0.conf && \
    sed -i "s/^POSTGRES_PASSWORD=$/POSTGRES_PASSWORD=$(openssl rand -hex 24)/" judge0.conf
  # One worker per vCPU. Judging is CPU-bound; more workers than cores only adds
  # contention.
  sed -i "s/^COUNT=.*/COUNT=$(nproc)/" judge0.conf
  # The default 15s cap rejects our wrapper, which legitimately runs every test in one job.
  sed -i "s/^MAX_CPU_TIME_LIMIT=.*/MAX_CPU_TIME_LIMIT=60/" judge0.conf
  sed -i "s/^MAX_WALL_TIME_LIMIT=.*/MAX_WALL_TIME_LIMIT=90/" judge0.conf
  sed -i "s/^MAX_MEMORY_LIMIT=.*/MAX_MEMORY_LIMIT=512000/" judge0.conf
  chmod 600 judge0.conf'

echo "==> starting Judge0 (first pull is ~14 GB, be patient)"
$SSH 'cd /opt/judge0 && sudo docker compose up -d db redis && sleep 12 && sudo docker compose up -d'

echo "==> health check"
sleep 25
$SSH 'curl -sf --max-time 20 http://localhost:2358/about' && echo
echo "==> done. JUDGE0_URL for deploy/.env uses the PRIVATE ip from terraform output."
