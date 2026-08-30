# Deployment

Two EC2 boxes, Docker on both, Terraform for the infrastructure.

## Why two boxes and not one

The judge box runs **untrusted code**. Everything else holds your database, password
hashes and signing keys. Judge0 has had sandbox-escape CVEs, so the working assumption is
that the judge box will eventually be compromised — and the job of this layout is to make
that not matter:

- Judge0's port 2358 is reachable **only** from the app box's security group. Never the
  internet.
- The judge box has **no IAM role**, so there are no AWS credentials on it to steal.
- The database lives on the app box and publishes no ports at all.

The capacity argument points the same way: the judge box has ~880 MB free after Judge0,
and four JVMs plus Postgres do not fit.

Cost: 2 x t3.small ≈ $30/month, plus a few dollars of storage. Roughly six months on
$200 of account credits.

## First deployment

    cd deploy/terraform
    terraform init
    terraform apply -var="operator_cidr=$(curl -s https://checkip.amazonaws.com)/32"

`operator_cidr` restricts SSH to your address. Terraform refuses `0.0.0.0/0` outright.

Then, using the values from `terraform output`:

    cd ..
    cp .env.example .env
    # fill in DB_PASSWORD, JWT_SECRET, INTERNAL_API_KEY with: openssl rand -hex 32
    # JUDGE0_URL uses the PRIVATE ip; REGISTRY comes from terraform output

    ./deploy-judge.sh  $(terraform -chdir=terraform output -raw judge_public_ip)
    ./deploy-app.sh    $(terraform -chdir=terraform output -raw app_public_ip)

`deploy-judge.sh` takes a while — Judge0's image is ~14 GB.

## Deploying an update

    ./deploy-app.sh <app-ip>

Re-running is the update path: it pushes the current compose file, syncs `problems/`,
pulls new images and restarts. Or use the **Deploy** workflow in GitHub Actions, which
does the same thing from CI.

Problem files are synced separately from the images, so changing the problem set needs no
rebuild.

## Secrets

Three matter: `DB_PASSWORD`, `JWT_SECRET`, `INTERNAL_API_KEY`.

`JWT_SECRET` is the important one. Anyone holding it can mint a valid login token for any
player, including one that does not exist. It is never in git; `.env` is gitignored and
`.env.example` ships empty.

Two things enforce that rather than trusting memory:

- **SecretGuard** — under the `prod` profile, user-service and duel-service refuse to
  start if a secret is missing, too short, or still a known placeholder. The failure is
  loud and immediate instead of a silently unauthenticated deployment.
- **deploy-app.sh** refuses to run if `.env` has blanks or `change-me` in it.

## What is deliberately not here

- **HTTPS.** Needs a domain name. Add Caddy or an ALB in front of the gateway once you
  have one; until then tokens and passwords cross the wire in plain text and this should
  not carry real accounts.
- **Backups.** Postgres lives in a Docker volume on one instance. No snapshots, no
  point-in-time recovery. Fine for now; not fine once anyone's rating matters to them.
- **A second app instance.** Duel state and the matchmaking queue are in memory, so two
  instances would not see each other's queues. Redis is already running for rate limits
  and is where that state should move.
- **Alerting.** Nothing tells you when the site is down.
