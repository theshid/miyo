# Miyo gateway operations

The Android app sends AI and feedback requests to the Miyo HTTPS gateway. Keep all provider credentials on the server. The only reusable value built into the client for this connection is a public certificate key pin. Never put a provider key or webhook in Gradle, a resource, a URL parameter, a support ticket or a release asset.

## Deployment state

The gateway runs on the DigitalOcean VPS under the separate miyo-ai service account. AI starts disabled with an empty provider credential. Feedback has a separate credential. **Replace any webhook exposed in a previous release at Discord.** Changing the server configuration alone cannot invalidate an old URL.

No activation or release takes place on checkout. The APK needs a new signed release to reach installed apps.

## Operate from a trusted VPS terminal

Run these commands as the server administrator. The credential prompts require an interactive terminal and hide the new value.

```sh
cd /opt/miyo-ai
python3 -B manage.py status
systemctl status --no-pager miyo-ai nginx miyo-renew.timer
journalctl -u miyo-ai --since today --no-pager
```

* Run `python3 -B manage.py feedback-rotate` for a fresh Discord webhook after revoking the exposed one. Use `feedback-off` to disable feedback on this server.
* To enable paid calls, first create a **dedicated** Miyo project key with permission to create Responses only. Confirm that its project is covered by the VPS IP allowlist, restrict the project to the approved model and set an enforced key spending cap of $10 per month or less. Verify available credits, pricing and billing before enabling. Keep the crypto analyst and Miyo credentials separate.
* Run `python3 -B manage.py ai-on` to enter the new key privately. Use `python3 -B manage.py ai-off` to remove it from the active service. If a credential leaks, also revoke it with its provider immediately.
* Restarting the service when changing credentials can interrupt in-flight requests. Verify `curl -fsS https://161.35.93.33/health` afterward. The enabled flag indicates the presence of a correctly formatted AI key. It does not test billing, permissions or upstream availability.
* Credential files under `/etc/miyo-ai` are root-only. systemd passes read-only credentials to the service. Never run the backend, its administration tool or any script from an unreviewed checkout as root.

## Traffic and data

1. A public health request checks availability on opening AI. Chat and recap require opt-in. Sending feedback also requires AniList sign-in.
2. The app sends the AniList bearer token over pinned HTTPS to `/v1/session`. The server queries only the authenticated Viewer ID. AniList grants broad access to that token. It is used transiently and is not written to the database or forwarded to OpenAI or Discord.
3. The server returns a random 15-minute Miyo session. It stores a digest, numeric AniList ID and expiry. The app keeps the session in memory only. A verified AniList account is the eligibility check. It does not attest the Android binary or prevent someone opening multiple accounts.
4. Chat includes up to five recent turns. Recap includes the title, progress and unit. Server-owned instructions, model and response size are fixed. No client-selected tools, system prompts or destinations are supported. OpenAI receives `store=false`. Provider-side retention policies still apply.
5. Feedback sends the category, app version and message to a fixed Discord webhook. Mentions are disabled. No device details or user identifier are attached. Discord stores messages according to its own policies.
6. The gateway stores no message text. Quota records include account IDs, timestamps, random request IDs and reserved cost. Old records are pruned on subsequent activity after 32 days for AI and one day for feedback. Expired sessions are pruned on login. Nginx access logging is disabled for these endpoints.

## Spending and availability

AI allows three requests per rolling minute and ten per UTC day per account. Nginx limits per-IP and aggregate traffic. The SQLite ledger under `/var/lib/miyo-ai` reserves $0.005 per accepted request before network I/O. Failures keep the reservation. The $1 daily and $10 monthly ceilings are UTC reservation limits. Never delete the ledger to restart the service. Journal entries mark 50%, 75%, 90% and 100% of reserved budgets. The status command reports reservations, not invoices.

The fixed model is `gpt-5.4-mini-2026-03-17`. The app and gateway enforce a conservative 1,450-byte input data limit plus fixed server instructions and 500 maximum output tokens. Recalculate the reserve if changing the model, price or limits. See [model pricing](https://developers.openai.com/api/docs/models/gpt-5.4-mini).

Feedback uses a separate limit of one report per minute, three per UTC day per account and 100 per UTC day overall. It spends no OpenAI credits.

## HTTPS and updates

Nginx serves ACME challenges on port 80 and the four gateway paths on 443. Waitress listens only on 127.0.0.1 port 8764. The short-lived Let's Encrypt IP certificate is renewed by `miyo-renew.timer` with a check every six hours. Check renewal with `systemctl list-timers miyo-renew.timer` and `journalctl -u miyo-renew.service`.

Certbot reuses the TLS key. Android verifies both the public TLS chain and the pinned public key in `MiyoGateway.kt`. Plan a signed app update with a second pin before rotating that key. A new VPS address or unplanned key change requires a client update. Never bypass certificate validation.

Server code resides in `/opt/miyo-ai`. Update the reviewed backend files and the Nginx and systemd configurations from `backend/deploy`, preserving the credential files and ledger. Test the backend, run `nginx -t` and reload systemd before restarting the gateway and reloading Nginx.

## Release verification

```sh
python3 -B -m unittest discover -s backend
python3 -B -m unittest discover -s scripts -p 'test_mobile_release.py'
python3 -B scripts/check_mobile_release.py
./gradlew :app:assembleDebug :app:testDebugUnitTest :data-android:testDebugUnitTest :domain:testDebugUnitTest
python3 -B scripts/check_mobile_release.py --apk app/build/outputs/apk/debug/app-debug.apk
```

The GitHub release workflow checks the source before signing and scans the compiled APK before upload. The guard detects common credential formats and direct OpenAI access. It cannot identify arbitrary obfuscated secrets. Review all client code and build inputs as well.
