#!/bin/bash
# Bootstraps the Judge0 box. Runs once, on first boot.
set -euxo pipefail
exec > >(tee /var/log/versus-bootstrap.log) 2>&1

# Judge0's sandbox (isolate) manipulates cgroup v1 directly. Ubuntu boots cgroup v2, and
# there is no way to switch at runtime — it is a kernel boot argument, which is exactly
# why Judge0 cannot run under Docker Desktop on macOS. Set it before Docker is installed.
sed -i 's/^GRUB_CMDLINE_LINUX="\(.*\)"$/GRUB_CMDLINE_LINUX="\1 systemd.unified_cgroup_hierarchy=0 systemd.legacy_systemd_cgroup_controller"/' /etc/default/grub
update-grub

export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq ca-certificates curl unzip
install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
chmod a+r /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo $VERSION_CODENAME) stable" > /etc/apt/sources.list.d/docker.list
apt-get update -qq
apt-get install -y -qq docker-ce docker-ce-cli containerd.io docker-compose-plugin
usermod -aG docker ubuntu

mkdir -p /opt/judge0 && chown ubuntu:ubuntu /opt/judge0

# Reboot so the cgroup v1 flag takes effect. Judge0 itself is deployed afterwards by
# deploy/deploy-judge.sh, which is where the generated passwords belong — a secret baked
# into user-data would sit readable in the instance metadata forever.
touch /opt/judge0/BOOTSTRAPPED
reboot
