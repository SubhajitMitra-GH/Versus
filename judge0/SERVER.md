# Judge0 server

Working as of 2026-08-28. Verified: Python, Java, C++ all return correct verdicts.

## Connection

| | |
|---|---|
| Public IP | `16.171.175.7` |
| Region | Europe (Stockholm) `eu-north-1` |
| API | `http://16.171.175.7:2358` |
| SSH key | `~/Downloads/judge0-key.pem` (chmod 400 — move somewhere safer than Downloads) |
| Instance | t3.small, Ubuntu 24.04, x86_64, 30 GB |
| Security group | `launch-wizard-1` (sg-00ae0738a683754b1) — ports 22 + 2358, source "My IP" only |

## Log in

    ssh -i ~/Downloads/judge0-key.pem ubuntu@16.171.175.7

## Health check

    curl http://16.171.175.7:2358/about

## Manage Judge0 (on the server)

    cd ~/judge0
    sudo docker compose ps        # status
    sudo docker compose restart   # restart
    sudo docker compose logs -f workers

## Language IDs (the number you send with the code)

| Language | id |
|---|---|
| Python 3.8.1 | 71 |
| Java (OpenJDK 13) | 62 |
| C++ (GCC 9.2) | 54 |
| C (GCC 9.2) | 50 |
| JavaScript (Node 12) | 63 |
| Go 1.13.5 | 60 |

Full list: `curl http://16.171.175.7:2358/languages`

## Things that will bite you

- **Your home IP changes.** If you suddenly cannot connect, your ISP gave you a new
  IP — update the security group's inbound rules to the new "My IP".
- **The public IP changes if you stop/start the instance.** Reboot is fine; stop/start
  is not. If it changes, allocate an Elastic IP (free while attached) or just update
  the address wherever it is configured.
- **Judge0 restarts on boot** — Docker is systemd-enabled and all four containers are
  `restart: always`. Verified.
- **Memory is tight**: 1.9 GB total, ~1.1 GB used at idle by Judge0. Fine for now.
  If our Spring services move onto this box too, watch it.
- **Cost**: ~2c/hour, ~$15/mo, drawn from the $200 account credits. Roughly 6 months
  covered. It bills while running even if idle — stop the instance if taking a long
  break.

## Why this server exists

Judge0's sandbox (`isolate`) needs cgroup v1. Docker Desktop on macOS is cgroup v2
with no way to change it, and Judge0 publishes no arm64 image. Both problems vanish
on an x86 Linux box where we control the kernel boot flags. The flag applied here:

    GRUB_CMDLINE_LINUX="... systemd.unified_cgroup_hierarchy=0 systemd.legacy_systemd_cgroup_controller"

NOTE: Ubuntu 26.04 removed cgroup v1 entirely. Do not upgrade this box past 24.04
without checking whether Judge0 has moved to cgroup v2.
