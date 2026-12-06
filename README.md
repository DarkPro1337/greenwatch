# Greenwatch

Telegram bot that watches [Greenhouse](https://www.greenhouse.io/) job boards and notifies you about new openings that match your filters (offices, Job Category, and other board metadata).

## Features

- Multi-user: each Telegram user has their own watches
- Interactive setup with inline buttons (offices + metadata fields discovered from the public Job Board API)
- SQLite storage (WAL mode)
- Periodic polling for new jobs (default: every 10 minutes)

## Requirements

- JDK 26 (project toolchain) or adjust `jvmToolchain` in `build.gradle.kts`
- A Telegram bot token from [@BotFather](https://t.me/BotFather)

## Run

```bash
export BOT_TOKEN="123456:ABC..."
./gradlew run
```

If you run `MainKt` from IntelliJ, add these **VM options** (JDK 26 otherwise prints reflective-access warnings from SQLite/Gson):

```
--enable-native-access=ALL-UNNAMED --enable-final-field-mutation=ALL-UNNAMED
```

Optional env vars:

| Variable                | Default         | Description                                               |
|-------------------------|-----------------|-----------------------------------------------------------|
| `BOT_TOKEN`             | required        | Telegram bot token                                        |
| `DATABASE_PATH`         | `greenwatch.db` | SQLite file path                                          |
| `POLL_INTERVAL_MINUTES` | `10`            | How often to poll Greenhouse                              |
| `STATS_ENABLED`         | `true`          | `false` turns the HTTP stats endpoint off                 |
| `STATS_BIND`            | `127.0.0.1`     | Stats listen address                                      |
| `STATS_PORT`            | `8765`          | Stats listen port                                         |
| `STATS_TOKEN`           | empty           | Bearer token. The endpoint does not start without it      |
| `ADMIN_TELEGRAM_IDS`    | empty           | Comma-separated Telegram user ids allowed to use `/stats` |
| `STATS_TIMEZONE`        | `GMT+4`         | Fallback clock for the `/stats` last-poll time            |

## Bot commands

| Command   | Action                                                                        |
|-----------|-------------------------------------------------------------------------------|
| `/start`  | Help                                                                          |
| `/add`    | Create a watch: enter board token (e.g. `jetbrains`), pick offices/categories |
| `/list`   | List your watches                                                             |
| `/remove` | Remove a watch                                                                |
| `/check`  | Fetch matching jobs now and notify about unseen ones                          |
| `/cancel` | Abort the add wizard                                                          |
| `/stats`  | Usage and process snapshot. Only ids listed in `ADMIN_TELEGRAM_IDS`           |

## Stats

`GET /status` returns an anonymized JSON snapshot (`version`, uptime, heap, database size, inventory counts, last poll, command totals for today and since process start, Telegram polling errors). It does not include Telegram ids, chat ids, message text, board tokens, or selected offices.

The process listens on `127.0.0.1:8765` unless `STATS_BIND` / `STATS_PORT` say otherwise. To expose it on a VPN interface, set `STATS_BIND` to that interface's address. The interface must already be up before the process starts. `network_mode: host` makes that bind a host bind. Restrict the port on that address to the authenticated VPN peer. Send `Authorization: Bearer $STATS_TOKEN`. Daily counters live in SQLite for 30 days; the in-memory "since start" window resets on restart.

`/stats` is an HTML message. The last poll uses a Telegram date-time entity, so the app shows it in the viewer's local time. `STATS_TIMEZONE` is only the fallback text (notifications and clients that do not render the entity).

```bash
curl -s -H "Authorization: Bearer $STATS_TOKEN" http://127.0.0.1:8765/status
```

## How filters work

Greenhouse Job Board API:

- `GET https://boards-api.greenhouse.io/v1/boards/{token}/jobs?content=true`

Offices and custom metadata options (Job Category, Team, …) are discovered from that jobs payload. The dedicated `/offices` endpoint is not used in the wizard because some boards embed huge nested department trees.

There is no server-side filter for `offices[]` / custom fields (those exist only on the hosted board UI). Greenwatch matches locally:

- selected offices → OR
- each metadata field (e.g. Job Category) → OR within field, AND across fields
- empty selection → no restriction on that dimension

When you create a watch, current matches are marked as seen so you are not flooded with history.

## Develop

```bash
./gradlew test
./gradlew run
```

## Deploy

Push to `main` builds a Docker image (JDK 26), pushes it to GHCR, and restarts the container over SSH. The host needs systemd, cgroup v2, and amd64. Docker Engine 29.5 or newer is required: before that, rootless `--net=host` stays inside RootlessKit and is not the host network namespace. Use the `docker compose` plugin shipped with that Engine. `deploy` has no sudo and is not in the `docker` group.

The compose file keeps `network_mode: host`, the `./data:/data` SQLite mount, `.env`, and `restart: unless-stopped`. Images are tagged with the commit SHA. Compose does not set a logging driver, so the container uses whatever driver the rootless daemon is configured to use. Docker's default is `json-file`. The `local` driver applies only if the operator sets it, for example in the `deploy` user's `~/.config/docker/daemon.json`. Resource limits are 2 CPUs, 2 GiB of memory, and 512 pids.

The production deploy job runs only for `refs/heads/main`, including `workflow_dispatch`. `cancel-in-progress` is false, so a deploy that is already running is not canceled. GitHub keeps one pending run in that group: a newer pending run supersedes an older one that has not started.

### One-time: VPS

SSH in as an admin user. Create `deploy` without sudo and without the `docker` group, and confirm subordinate ids (rootless needs at least 65536):

```bash
sudo adduser --disabled-password --gecos "" deploy
id deploy
grep '^deploy:' /etc/subuid /etc/subgid
```

Install rootless prerequisites if they are missing, then leave the system-wide daemon stopped so the only engine is the user one. Do not install a standalone `docker-compose` binary. `curl` is required on the host for the stats readiness check. Do not add it to the image.

```bash
sudo apt-get install -y uidmap dbus-user-session curl
command -v dockerd-rootless-setuptool.sh >/dev/null || sudo apt-get install -y docker-ce-rootless-extras
sudo systemctl disable --now docker.service docker.socket
```

Delegate the cgroup controllers the compose limits use (`cpu`, `memory`, and `pids`):

```bash
sudo mkdir -p /etc/systemd/system/user@.service.d
sudo tee /etc/systemd/system/user@.service.d/delegate.conf >/dev/null <<'EOF'
[Service]
Delegate=cpu memory pids
EOF
sudo systemctl daemon-reload
```

Create the app directory owned by `deploy`. `/opt/greenwatch` is mode `750`. `/opt/greenwatch/data` starts as mode `700`. Do not `chown` either directory to `1000:1000`.

```bash
sudo mkdir -p /opt/greenwatch/data
sudo chown -R deploy:deploy /opt/greenwatch
sudo chmod 750 /opt/greenwatch
sudo chmod 700 /opt/greenwatch/data
```

Enable lingering so the user daemon stays up without a login session, start the user manager, then install rootless Docker as `deploy` (not as root):

```bash
sudo loginctl enable-linger deploy
sudo systemctl restart "user@$(id -u deploy).service"
sudo -u deploy env \
  XDG_RUNTIME_DIR="/run/user/$(id -u deploy)" \
  DBUS_SESSION_BUS_ADDRESS="unix:path=/run/user/$(id -u deploy)/bus" \
  bash -c 'dockerd-rootless-setuptool.sh install && systemctl --user enable --now docker && unset DOCKER_CONTEXT && export DOCKER_HOST="unix://${XDG_RUNTIME_DIR}/docker.sock" && docker info'
```

`docker info` should list `rootless` under Security Options and `Cgroup Driver: systemd`. `docker compose version` should be the Engine plugin. Confirm the delegated controllers include `cpu`, `memory`, and `pids`:

```bash
sudo -u deploy cat /sys/fs/cgroup/user.slice/user-$(id -u deploy).slice/user@$(id -u deploy).service/cgroup.controllers
```

The deploy job does not use an inherited `DOCKER_HOST`, `DOCKER_CONTEXT`, or the CLI's saved context. It sets `DOCKER_HOST` to `unix:///run/user/<uid>/docker.sock` for the SSH user and stops if that daemon's security options do not include `name=rootless`.

When `STATS_BIND` is an address on WireGuard interface `wg0`, that interface must already be up and must already own the address before `docker compose up`. This repo does not wait for the interface. `restart: unless-stopped` asks Docker to restart an exited container; that behavior has not been validated as recovery from a failed bind. Bring the interface up first. Allow the stats port on that address only from the authenticated WireGuard peer.

```bash
sudo systemctl enable --now wg-quick@wg0
```

`/opt/greenwatch/.env` stays on the server and is never overwritten by CI. Copy `.env.example` and set at least:

```bash
BOT_TOKEN=...
STATS_BIND=<wireguard-address>
STATS_PORT=8765
STATS_TOKEN=...
ADMIN_TELEGRAM_IDS=...
```

```bash
sudo nano /opt/greenwatch/.env
sudo chown deploy:deploy /opt/greenwatch/.env
sudo chmod 600 /opt/greenwatch/.env
```

CI logs in with a key that `deploy` cannot change. The key file is owned by root. The line starts with the OpenSSH `restrict` option (no forwarding, no PTY, no user `rc`). Keep an admin session open, check the config, then reload sshd:

```bash
sudo mkdir -p /etc/ssh/authorized_keys
sudo tee /etc/ssh/authorized_keys/deploy >/dev/null <<'EOF'
restrict ssh-ed25519 AAAA... github-actions-greenwatch
EOF
sudo chown root:root /etc/ssh/authorized_keys /etc/ssh/authorized_keys/deploy
sudo chmod 755 /etc/ssh/authorized_keys
sudo chmod 644 /etc/ssh/authorized_keys/deploy
sudo tee /etc/ssh/sshd_config.d/deploy.conf >/dev/null <<'EOF'
Match User deploy
    AuthorizedKeysFile /etc/ssh/authorized_keys/%u
    AuthenticationMethods publickey
    PubkeyAuthentication yes
    PasswordAuthentication no
    KbdInteractiveAuthentication no
    DisableForwarding yes
    MaxSessions 2
    PermitTTY no
    PermitUserRC no
    PermitTunnel no
EOF
sudo sshd -t && sudo systemctl reload ssh
```

`sshd_config` must include `sshd_config.d`. `DisableForwarding yes` turns off TCP, agent, X11, and stream-local forwarding. `PermitTTY no` stops sshd from allocating a PTY. It does not block a remote command that runs without a terminal, which is how the deploy job runs (`request_pty: false`). It does not give `deploy` an interactive session. Admin tasks use `sudo -u deploy` from an admin session.

### Rootless ids and the SQLite mount

Rootless mode maps container uid `0` to the host uid of `deploy` (`id -u deploy`). Container uid `n` (`n >= 1`) maps to `<subuid-start> + n - 1`. Gids use `/etc/subgid` the same way. Files owned by `deploy` on the host look like they are owned by root inside the container.

The image does not set `USER`. The entrypoint runs as container uid 0, creates the database directory, `chown`s it to uid/gid 1000 inside that namespace, then `setpriv` drops to 1000 before the JVM starts. Container uid 1000 is `<subuid-start> + 999` on the host, not host uid 1000. Read `<subuid-start>` from `grep '^deploy:' /etc/subuid` (the same line in `/etc/subgid` for gids). The initial mode of `/opt/greenwatch/data` is `700`; the entrypoint changes the owner and leaves the mode alone. After the first start the host owner is that subordinate id, and `deploy` cannot open the database files. Do not `chown` the directory to `1000:1000` or make it world-writable. Do not `chown` it back to `deploy` while the container is running. Do not set `user:` on the service; that skips the entrypoint chown and the JVM cannot write the mount. Do not set `GREENWATCH_UID` or `GREENWATCH_GID`; the image files are owned by 1000.

Back up as an admin, with the container stopped, by copying `/opt/greenwatch/data` (the `.db`, `-wal`, and `-shm` files together). To move an existing database onto this host, stop the old process, copy those files, and `sudo chown -R deploy:deploy /opt/greenwatch/data` before the first start so the entrypoint can take ownership. That does not change the SQLite schema.

### One-time: GitHub

1. Generate a deploy key on your laptop (do not reuse your personal SSH key):

   ```bash
   ssh-keygen -t ed25519 -f greenwatch-deploy -N "" -C "github-actions-greenwatch"
   ```

   Put the public key in `/etc/ssh/authorized_keys/deploy` (the `restrict` line above).  
   Put the **private** key into a GitHub secret. Delete the local private key when done if you do not need it.

2. Read the host key on the VPS itself (do not trust a first `ssh-keyscan` over the network). The pinned deploy actions are `appleboy/scp-action` v0.1.7 and `appleboy/ssh-action` v1.2.2. Both use Go's SSH client, and their host-key preference is the same: ECDSA P-256, then P-384, P-521, RSA, and Ed25519 last. A default OpenSSH server offers ECDSA P-256, so that is the key these actions verify:

   ```bash
   ssh-keygen -lf /etc/ssh/ssh_host_ecdsa_key.pub
   ```

   The line looks like `256 SHA256:… host (ECDSA)`. The secret is only the `SHA256:…` token, with no spaces and no comment. If sshd does not offer that ECDSA key, use the fingerprint of the first type it does offer in the preference order above. Both actions compare it to `ssh.FingerprintSHA256`. An empty fingerprint skips verification, so the workflow refuses to deploy when the secret is missing. A mismatch fails with `ssh: host key fingerprint mismatch` and does not print the secret. Update the secret before the next deploy if the host key changes.

3. Repo **Settings → Secrets and variables → Actions**:

   | Secret                 | Value                                      |
   |------------------------|--------------------------------------------|
   | `SSH_HOST`             | VPS address                                |
   | `SSH_USER`             | `deploy`                                   |
   | `SSH_PRIVATE_KEY`      | contents of `greenwatch-deploy`            |
   | `SSH_PORT`             | `22` (optional)                            |
   | `SSH_HOST_FINGERPRINT` | `SHA256:…` of the host key described above |

4. After the first successful image push: GitHub → **Packages** → `greenwatch` → Package settings → link it to this repository (needed so Actions can pull with `GITHUB_TOKEN`). If the pull on the VPS returns 403, make the package public or leave it private and keep the login step in the workflow.

`BOT_TOKEN` and `STATS_TOKEN` are **not** GitHub secrets; they stay in `/opt/greenwatch/.env`.

`docker compose up -d --wait --wait-timeout 90` returns when the container reaches the running state. There is no healthcheck, so `--wait` does not wait for a healthy state and does not watch the container for 90 seconds. `--wait-timeout 90` is only the maximum time allowed to reach the running state.

When that returns, the script reads `STATS_ENABLED`, `STATS_BIND`, `STATS_PORT`, and whether `STATS_TOKEN` is empty from the container environment with `docker inspect`. The template prints those settings only. It does not print `BOT_TOKEN`, `STATS_TOKEN`, or the rest of the environment. If stats are disabled or the token is empty, it stops there. Otherwise the host runs `curl` against `GET /status` and accepts only HTTP 401. The request does not send the bearer token, and proxies are disabled for it (`--proxy ''` and `--noproxy '*'`). Each attempt uses a 2-second connect timeout and a 3-second request timeout. The attempts stop at a 45-second deadline. `curl` has to be installed on the host. It is not added to the image. The script logs out of GHCR on the way out, including when pull, startup, or the stats probe fails.

### Ship it

Merge or push to `main`, or run **Actions → Deploy → Run workflow** on `main`. From an admin session:

```bash
sudo -u deploy env \
  XDG_RUNTIME_DIR="/run/user/$(id -u deploy)" \
  DOCKER_HOST="unix:///run/user/$(id -u deploy)/docker.sock" \
  bash -lc 'unset DOCKER_CONTEXT; cd /opt/greenwatch && docker compose ps && docker inspect greenwatch --format "cpus={{.HostConfig.NanoCpus}} memory={{.HostConfig.Memory}} pids={{.HostConfig.PidsLimit}} restart={{.HostConfig.RestartPolicy.Name}}"'
```

Expect `cpus=2000000000`, `memory=2147483648`, `pids=512`, and `restart=unless-stopped`. Stats, from a WireGuard peer:

```bash
curl -s -H "Authorization: Bearer $STATS_TOKEN" "http://<wireguard-address>:${STATS_PORT:-8765}/status"
```

## Stack

Kotlin, kotlin-telegram-bot, Ktor Client, kotlinx.serialization, Exposed, SQLite.
