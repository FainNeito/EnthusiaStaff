# Discord Moderation Platform

EnthusiaStaff includes a standalone StaffBot, linked Discord/Minecraft identities, durable Discord punishments, private browser moderation, investigation tools, configured console bridging, chat transport and managed-role reconciliation. They have separate activation and acceptance boundaries.

Start with [Staff Handbook](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Handbook) for staff procedure, [Staff Bot Runtime and Operations](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Bot-Runtime-and-Operations) for deployment, and [Website and Web API](https://github.com/wsg138/EnthusiaStaff/wiki/Website-and-Web-API) for browser/API behavior.

## What is available in source

| Surface | Current merged implementation | Important boundary |
| --- | --- | --- |
| StaffBot | Java/JDA lifecycle, linked staff actor resolution, private read/action UI and signed components | Current application, guild, rank, permissions and action capability are checked. |
| Discord punishment | Configured warnings, mutes, kicks, bans, channel/category restrictions and lifecycle reconciliation | Native effects and DMs can complete independently; enforce only in authorized configuration. |
| Minecraft moderation via bot/web | Configured Minecraft punishment preparation and confirmation using Paper/HUB authority | The browser/bot does not select arbitrary sanctions or grant itself rank. |
| Review and investigation | Review queues, linked identities, cases, notes, evidence and linked-alt alerts | V31 owns Discord investigation persistence; views and evidence are permission/retention scoped. |
| Linking | Bidirectional one-use codes, current/history ownership, main-account selection and reconciliation | Verified relationship and historical relationship are not interchangeable. |
| Console | Authenticated allowlisted command bridge | Specific channel, target, rank, permission and live duty gate; not unrestricted remote console. |
| Chat | RoseChat ↔ Paper/Velocity ↔ StaffBot transport and rich-preview integration | Ephemeral transport and readiness-gated cutover; keep staging isolated. |
| Roles | Managed-role API, configured group-to-role reconciliation and SHADOW evaluation | Do not infer production role migration or DiscordSRV retirement. |
| Browser | Production protected staff workspace plus separate staging preview | See [Website and Web API](https://github.com/wsg138/EnthusiaStaff/wiki/Website-and-Web-API); simulation is not enforcement. |

## Staff workflow

1. Use your own linked staff identity. A Discord staff role or visible slash command is not final authority.
2. Open `/moderate`, **Moderate User**, **Moderate Message**, or an authorized `/review-queue` view. Use `/review-request` only for eligible decisions.
3. Confirm the actual subject, platform and available context. Discord and Minecraft have different action policies.
4. Choose a matching configured action and review the prepared result. Follow any approval requirement.
5. Confirm once and check the durable outcome. A pending or uncertain response does not mean the punishment did not happen.
6. Keep private notes, links and evidence within the appropriate authorized interface.

Do not assume cross-platform scope is automatic. Verified-account sanction inheritance is a defined enforcement policy, not permission to add unrelated suspected accounts manually. See [Alt Investigations](https://github.com/wsg138/EnthusiaStaff/wiki/Alt-Investigations) and [Rank Authority](https://github.com/wsg138/EnthusiaStaff/wiki/Rank-Authority).

The merged listener also supports configured investigation commands and `/moderate-minecraft`; visibility, enablement and rank depend on the registered runtime. Review queue access can differ by view (punishments, reports or alts).

## Durable punishment and investigation state

The domain and persistence layers record intent, idempotency, reconciliation, expiry and separate external notification/effect status. A ban, mute-role change or kick is not an ordinary local database write.

- Verify an uncertain native effect rather than blindly repeating it.
- Check current hierarchy and current target membership before applying any effect.
- Do not delete unrelated roles or sanctions just because they look similar.
- Do not treat a successful DM, embed or notification as proof of enforcement.
- Preserve case/record identity when correcting a sanction.
- Collect only necessary, authorized evidence; a message-context capture does not imply arbitrary message archival.

The current source contains V19 Discord moderation persistence, V20 account linking and V31 Discord investigation state. Recent identity fixes protect verified-account inheritance and reactivation; further unlink/relink reconciliation work remains open. Current source schema reaches V31, not the old V20 ceiling.

## Linked accounts

A Discord identity may represent multiple Minecraft UUIDs, while each current Minecraft link has one owning Discord identity. Use the supported `/link` and `/unlink` flows; one-use codes expire and are hashed at rest. Replacement, unlink, reassignment, current ownership and historical link state must remain explicit.

The main Minecraft account is presentation/default identity, not the only account relevant to verified relationships. Do not equate an unverified shared network relationship with a verified account link. Staff-only linking and investigation information must not be exposed in public punishment or chat output.

The signed website account lookup and link-challenge endpoints are described in [Website and Web API](https://github.com/wsg138/EnthusiaStaff/wiki/Website-and-Web-API).

## Chat and console replacement

Chat bridging uses bounded ephemeral authenticated messages from RoseChat through Paper and Velocity to StaffBot, and the reverse path to a configured backend. It is separate from durable sanction delivery. Expired chat should be dropped, not replayed as old public messages.

The replacement readiness lease controls suppression of the legacy path in authoritative mode. SHADOW, AUTHORITATIVE and disabled operation are distinct. An isolated TEST chat runner/peer and rich-preview handling are merged, but their presence does not prove the production bridge has been cut over.

The configured `/console` bridge is a separate action path. It checks the authorized Discord channel, linked current Minecraft identity, configured target/command policy, rank, permission and usable duty state. It uses authenticated requests, durable replay/audit protection and a single execution attempt. Never retry an ambiguous console execution without checking state.

Operator references: [chat transport](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/discord-chat-transport.md), [chat cutover](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/discord-chat-cutover.md), [console security](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/discord-console-bridge-security-20261015.md).

## Managed roles

The [discord-platform-api module](https://github.com/wsg138/EnthusiaStaff/tree/main/discord-platform-api) defines provider-neutral managed-role keys, namespaces, claims and results. StaffBot contains role-sync and managed-role shadow services. Eligible groups are resolved over current linked identities rather than only the selected main account.

Configured managed roles are the only reconciliation candidates. Unmanaged/protected roles and hierarchy restrictions must be preserved. SHADOW evaluation does not mutate Discord roles. Follow the [role-sync runbook](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/discord-role-sync.md) and the relevant accepted migration gates before changing production authority.

## Source and review map

| Area | Source |
| --- | --- |
| Application, JDA and interactions | [StaffBot source](https://github.com/wsg138/EnthusiaStaff/tree/main/staff-bot/src/main/java/net/enthusia/staff/discordbot) — StaffBotApplication, StaffBotRuntime, JdaDiscordGateway, JdaStaffModerationListener |
| Discord punishment | DiscordPunishmentRuntime, DiscordPunishmentService, DiscordPunishmentWorker, JDA effect/ownership adapters |
| Investigation | DiscordInvestigationRuntime, DiscordInvestigationService, DiscordInvestigationCommandController, DiscordInvestigationWorker |
| Command and chat transport | DiscordCommandBridgeCoordinator, StaffBotChatTransport, StaffBotChatLifecycle, corresponding Paper/Velocity/protocol adapters |
| Role reconciliation | DiscordRoleSyncService, ManagedRoleShadowService, discord-platform-api |
| Database | [Persistence migrations](https://github.com/wsg138/EnthusiaStaff/tree/main/persistence/src/main/resources/db/migration), JDBC stores and integration tests |

Use [Developer Code Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Developer-Code-Guide) for source tracing and [Code Review Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Code-Review-Guide) for authorization, replay and external-effect invariants. [Discord Delivery](https://github.com/wsg138/EnthusiaStaff/wiki/Discord-Delivery) covers the distinct legacy webhook/outbox subsystem.

## Release boundary

Do not enable a production Discord effect, remove a legacy integration, or advertise full cross-platform coverage based solely on merged source. The production and staging configurations, provider behavior, current exact artifact, guild permissions and acceptance evidence determine what is operational. See [Implementation Status](https://github.com/wsg138/EnthusiaStaff/wiki/Implementation-Status).
