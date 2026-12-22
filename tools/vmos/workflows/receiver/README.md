# Optional deadline receiver

The Python service binds to loopback. The included Caddy configuration terminates HTTPS on port 443 using a public IPv4 address and the short-lived ACME certificate profile. The unit files are deployment examples. The build does not install or start them.

| Endpoint | Behavior |
| --- | --- |
| `GET /v1/vmos/callback` | Reachability check |
| `POST /v1/vmos/callback` | Acknowledge VMOS events and store aggregate counts only. These notices cannot authorize a job. |
| `POST /v1/wos/t10` | Authenticate a phone report, check timestamps and delays, and retain the latest accepted clock. |

## Record-only installation

1. Use an isolated host with HTTPS access and a verified Caddy build. The units expect Caddy, Caddyfile, server.py and schedule.py in `/opt/wos-queue`.
2. Set `WOS_PUBLIC_IP` in `/etc/wos-queue/address`. Keep the Caddy state directory writable to its service for renewal.
3. Supply a root-only `/etc/wos-queue/receiver.json` with the exact device code in `pad`, a lowercase SHA-256 hex digest in `device_digest`, boolean `live` set to false and an empty `pins` object. Hash the ASCII representation of a fresh 64-character lowercase hexadecimal token. Keep the actual token in the phone's single Authorization header using the Bearer scheme.
4. The receiver unit passes only the receiver configuration and permits only loopback traffic. Verify the public health check, rejection of an anonymous private POST with 401 and a fresh authenticated SAVED_ONLY report. Never copy real credentials or phone responses into a test fixture.

## Live gating

Keep dispatch off until both cloud templates have been read back and validated on the intended account. The `pins` command in `src/readback.py` compares the two saved scripts and creates a private candidate pin file. The keys `refresh` and `training` each require an exact positive numeric script ID and the SHA-256 digest of the saved JSON.

The optional `live.conf.example` drop-in changes network access and loads a separate root-only VMOS credential with `access_key` and `secret_key`. Treat that credential as account-wide. Never put it on a phone. Enabling the drop-in alone does not switch on scheduling.

Live mode only manages the designated one-shot jobs. It verifies the two pinned scripts, reads the schedule, checks jobs created disabled, and verifies enabled times against VMOS's UTC+8 timestamps. A stored receipt cannot prove game success. A stopped, uncertain or externally edited job requires operator review. Stopping the service does not cancel a job already accepted by VMOS.
