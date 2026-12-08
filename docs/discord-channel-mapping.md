# Discord Channel Mapping — Staff Plugin Logging

**Authoritative mapping of Staff plugin Discord outbox destinations to Discord channels.**
Last updated: 2026-10-12 (source-verified event matrix and punishment-note privacy; staging release only)

## Destination → Channel Map

| Outbox Destination | Discord Channel | Status | Purpose |
|---|---|---|---|
| `punishments` | #in-game-punishments | ⚠️ CONFIG REQUIRED | Central log for every punishment originating from EnthusiaStaff's authoritative event pipeline (external anticheat sources not covered). |
| `logs-staffmode` | #staff-logs | ⚠️ CONFIG REQUIRED | Staff entry/exit, vanish and detailed StaffActionLogger events, now using the supported delivery route. |
| `reports` | Private #staff-reviews or a replacement report channel | ⚠️ CONFIG REQUIRED | Private report notifications with current reporter/target usernames and readable reason labels; keep this destination restricted to staff. |
| `alerts` | Private #staff-reviews | ⚠️ CONFIG REQUIRED | Punishment approval required, alt-suspicion join, inherited-muted chat attempt; optional exactly one reviewer-role ping. |

**Important:** All four webhook destinations currently require valid configured URLs whenever `discord.enabled=true`. These messages now use clean embeds. See `docs/discord-integration-rollout-20261010.md` for the exact enabled/not-yet-enabled breakdown and bot-side approval blockers.

## What Gets Logged to #in-game-punishments

### Event: `PLAYER_FROZEN` / `PLAYER_UNFROZEN`
Fired for every freeze/unfreeze from **every** source (staff `/freeze` command, API, network
reconciliation). These are punishments: they land in #in-game-punishments with the target,
the acting staffer, and the freeze reason.

The card identifies the player and staff member by name when available and shows the freeze reason and time.

### Event: `PUNISHMENT_CREATED`
Emitted for new punishments committed through **EnthusiaStaff's punishment pipeline** (not independent external punishment sources):
- Staff commands (`/punish`, `/ban`, `/mute`, `/kick`, `/warn`, `/freeze`)
- RoseChat AI automated moderation (30-day public mutes)
- Other sources invoking `PunishmentService.create()` with the required authority and policy

The card shows the player's current Minecraft name, a readable reason, the outcome and duration, staff name and rank where available, and a Discord-localized timestamp. Confirmed Java profiles use an MC Heads skin thumbnail. Bedrock and unresolved profiles appear without a thumbnail.

Case, request and sanction identifiers remain available in durable audit records. The webhook excludes raw identifiers and internal investigation notes.

### Event: `SANCTION_CHANGED`
Fired when a sanction is modified after creation:
- Duration reduced (`REDUCE_DURATION`)
- Ended early (`END_EARLY`)
- Revoked (`REVOKE`)
- Fully overturned on appeal (`FULL_OVERTURN`)

The update card shows the action, player and staff names when found, reason, event time, and a new expiration when available.

### Event: `PUNISHMENT_REQUEST_*`
Helper punishment request workflow (not final punishments):
- `PUNISHMENT_REQUEST_SUBMITTED` — Helper submitted a request for Mod+ approval
- `PUNISHMENT_REQUEST_CLAIMED` — A Mod+ claimed the request for review
- `PUNISHMENT_REQUEST_APPROVED` / `DENIED` — Decision
- `PUNISHMENT_REQUEST_EXPIRED` — Timed out without review
- `PUNISHMENT_REQUEST_FULFILLED_EXTERNALLY` — Resolved outside the system

## What Gets Logged to #staff-logs

| Event | Producer | Fields |
|---|---|---|
| `STAFF_MODE_ENTERED` / `STAFF_MODE_EXITED` | JdbcStaffSessionStore | staffId, actorId, sessionId, rank, active, reason, serverId |
| `VANISH_CHANGED` | JdbcVanishStore | staffId, actorId, rank, vanished |

### Additional staff-action events

`StaffActionLogger` also sends `STAFF_ACTION` (command identity without private arguments, teleport, gamemode, inventory/container/world interactions) through `logs-staffmode`. This is an asynchronous best-effort database enqueue backed by local JSONL auditing; a busy server may need queue scaling/digesting before every frequent interaction can reliably reach Discord.

## Punishment Sources — Coverage Status

| Source | Integration | Logged? |
|---|---|---|
| Staff `/punish` command | PunishmentService | ✅ Yes |
| Staff `/ban` (Founder only) | PunishmentService | ✅ Yes |
| Staff `/mute`, `/kick`, `/warn` | PunishmentService | ✅ Yes |
| Staff `/freeze` | FreezeStore → punishments | ✅ Yes (in #in-game-punishments) |
| RoseChat AI moderation | RoseChatAutomatedModerationProvider → PunishmentService | ✅ Via the Staff punishment pipeline when enabled; **offending chat text and internal investigation notes are not shown in the Discord embed** |
| Polar anticheat | **No integration** | ❌ Not logged |
| Other automated systems | **No integration** | ❌ Not logged |

### Gap: Anticheat Punishments
Polar (anticheat) has no integration with the Staff plugin. When Polar issues
punishments, they are not logged to #in-game-punishments. Options:
1. **Recommended:** Add a webhook/API endpoint for external systems to report
   punishments (with check/flag details) into the Staff punishment pipeline.
2. Configure Polar to use Staff `/punish` commands (if supported).
3. Manual staff entry.

## Webhook Configuration

Each destination requires a `discord.<destination>.webhook-environment` property
pointing to an environment variable containing the Discord webhook URL:

```properties
discord.punishments.webhook-environment=DISCORD_PUNISHMENTS_WEBHOOK
discord.logs-staffmode.webhook-environment=DISCORD_STAFF_LOGS_WEBHOOK
discord.reports.webhook-environment=ES_DISCORD_REPORTS_WEBHOOK
discord.alerts.webhook-environment=ES_DISCORD_ALERTS_WEBHOOK
```

Webhooks are disabled by default. All four webhook destinations must be configured to start the delivery worker. This does not activate Discord approval buttons: those still need the signed StaffBot-to-Paper review action bridge.
