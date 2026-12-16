# Implementation Status

EnthusiaStaff is a live network plugin under active development. This page distinguishes **current merged source**, **reported deployment**, and **verified operational acceptance** rather than using one completion percentage.

Source checkpoint: December 6, 2026, [main at 9411ce30](https://github.com/wsg138/EnthusiaStaff/commit/9411ce3014387c4051f846416b7cbe7eebc66f5b). Open/draft work is not included as current behavior.

## Production and evidence boundaries

- The [current feature reference](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/feature-reference.md) records that EnthusiaStaff is live and LiteBans has been removed from the current network. Older LiteBans migration/shadow instructions are historical or relevant to a separate migration/rollback, not ordinary staff procedure.
- The November 11 owner-reported Paper 0.1.1 installation is not an independently verified current artifact hash or proof of deployment on every backend.
- The [private production web runbook](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/staff-bot-production-web.md) describes the production StaffBot and browser architecture. Individual live capabilities depend on the installed artifacts, authority configuration, service health and acceptance.
- A merged fix, passing unit test, test-server demonstration, or documentation change does not by itself establish current production deployment. See [Build and Testing](https://github.com/wsg138/EnthusiaStaff/wiki/Build-and-Testing).

## Current feature map

| Area | What is present on merged main | Boundary / remaining proof |
| --- | --- | --- |
| Paper staff runtime | Staff Mode, staff tools, moderation, reports, player inspection, inventory workflows and recovery | Live plugin; exact deployed artifact and feature-specific permissions must be verified separately. |
| Velocity runtime | Network admission, enforcement transport, identity relationships, public and authenticated website API | Verify current proxy configuration and multi-backend behavior. |
| StaffBot | Standalone JDA application with linked staff authority, Discord moderation, review queues, private API and chat integration | Production and staging configurations are distinct; do not infer enabled effects from source. |
| Persistence | MariaDB journals, transactions, audit, leases, revisions, outboxes and migrations through V31 | Check deployed schema history and exact upgrade path. |
| Minecraft punishments | Policy v1 configured reason/ladder, target picker, durable review/draft, requests, exact-sanction lifecycle and public/private visibility | Guided questionnaire/recommendation changes still on open branches must not be treated as available. |
| Policy v2 | Versioned policy snapshots, shadow review, history/decay, remedy observation and durable full-overturn foundations | Bundled mode is disabled; Policy v1 remains authoritative. |
| Reports | Private submissions, staff queues, claim/review/close actions, revision fencing and retained evidence | Expanded report notifications/evidence and broader provider acceptance remain separate. |
| AI moderation review | Paper queue, details, corrections and separate admin authorization | Requires active duty, specific permissions and a configured/healthy external moderation service. |
| Discord moderation | Configured warn/mute/kick/ban/restriction, durable reconciliation, private review UI and notification paths | Effect and notification outcomes are separate; configuration and guild hierarchy determine capability. |
| Discord investigations | V31 evidence/cases/notes/linked-alt alert state and StaffBot controllers/services | Access and retention are scoped; verify deployed runtime and permissions. |
| Cross-platform identity | Current and historical Discord/Minecraft links, verified-account relationships and inherited-sanction safeguards | Use exact active sanction and verified relationship; unlink/relink reconciliation changes remain under review. |
| Staff browser workspace | Production launch/session/read and configured Discord/Minecraft punishment actions; staging preview remains simulated | Browser is never the authority; asset mutations and unsupported actions stay in their owning workflow. |
| Public website / appeals | Public-safe punishment/search/case projections; account lookup/link challenges, eligibility, submission, own appeals, edit, reviewer claim/decision/reopen | Deployed website/proxy version and authorization still matter. |
| Discord console bridge | Configured authenticated single-attempt command bridge with channel/target/rank/duty allowlists | Not general remote console access or proof of completed DiscordSRV retirement. |
| Discord chat bridge | RoseChat/Paper/Velocity/StaffBot outbound and inbound transport, readiness lease and isolated TEST paths | DISABLED/SHADOW/AUTHORITATIVE are separate; no cutover implied. |
| Managed Discord roles | Provider-neutral contracts, role reconciliation and managed-role SHADOW support | Full provider migration, parity and production role authority remain separate. |
| Staff Mode / vanish | Durable snapshot lifecycle, rank-specific profiles, remembered visibility, tool inventory, recovery, duty context | Helpers are visible; current rank and usable session govern action. |
| Player investigation | Durable flags, notes, local activity observations and staff-tool preferences | A flag or local activity signal is not proof of a violation. |
| Inventory / confiscation | Durable journals, lease/revision/restore mechanisms and authorized case actions | Offline/nested/container/provider failures and representative acceptance require feature-specific proof. |
| External providers / release | Provider-neutral contracts and component integration paths | Provider-specific acceptance, Folia/client compatibility and full topology/recovery/load proof remain distinct. |

## Merged database milestones

The highest merged migration version is **V31**. Do not assume versions are contiguous; V22/V23 are not present in this source checkpoint.

| Migration | Ownership |
| --- | --- |
| V17 | Website appeal workflow |
| V18 | Cheat Tester session journal |
| V19 | Discord moderation persistence |
| V20 | Discord account linking |
| V21 | Vanish selected game mode |
| V24 | Player investigation flags |
| V25 | Punishment draft custom duration |
| V26–V27 | Vanish preference and Staff preferences |
| V28–V30 | Policy v2 persistence, remedy enforcement foundations and full-overturn orchestration |
| V31 | Discord investigation state |

Use the [actual migration directory](https://github.com/wsg138/EnthusiaStaff/tree/main/persistence/src/main/resources/db/migration) and [Core Platform and Infrastructure](https://github.com/wsg138/EnthusiaStaff/wiki/Core-Platform-and-Infrastructure) when reviewing upgrades. A migration existing on an open branch does not make it part of the deployed schema.

## Recent changes worth knowing

- [#859](https://github.com/wsg138/EnthusiaStaff/pull/859): explicit `enthusiastaff.punish.offduty` permission for the punishment path.
- [#858](https://github.com/wsg138/EnthusiaStaff/pull/858) and [#857](https://github.com/wsg138/EnthusiaStaff/pull/857): Staff Mode flag repair and recovery retry fixes.
- [#856](https://github.com/wsg138/EnthusiaStaff/pull/856): player names in Velocity alt network relationships.
- [#860](https://github.com/wsg138/EnthusiaStaff/pull/860): curated Discord punishment embeds with player identity.
- [#846](https://github.com/wsg138/EnthusiaStaff/pull/846) and [#839](https://github.com/wsg138/EnthusiaStaff/pull/839): verified-account inherited-sanction safeguards.
- [#822](https://github.com/wsg138/EnthusiaStaff/pull/822): AI review authorization and recipient-owner-thread delivery fixes.
- [#776](https://github.com/wsg138/EnthusiaStaff/pull/776): restored signed website account linking routes.

These describe source merges, not confirmation that the corresponding JARs are currently loaded.

## Keep in-progress work separate

Current development includes additional punishment GUI/approval and guided-policy safeguards, report notification and moderation-case integration, identity unlink/relink reconciliation, Folia compatibility fixes and provider integrations. Consult the actual open PRs and [current roadmap](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/current-roadmap.md); do not train staff on a branch-only command.

## Where to start

Staff: [Staff Handbook](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Handbook), [Moderator Quick Start](https://github.com/wsg138/EnthusiaStaff/wiki/Moderator-Quick-Start), [AI Moderation Review](https://github.com/wsg138/EnthusiaStaff/wiki/AI-Moderation-Review).

Operators: [Configuration](https://github.com/wsg138/EnthusiaStaff/wiki/Configuration), [Installation](https://github.com/wsg138/EnthusiaStaff/wiki/Installation), [Recovery and Troubleshooting](https://github.com/wsg138/EnthusiaStaff/wiki/Recovery-and-Troubleshooting).

Developers: [Developer Guide Index](https://github.com/wsg138/EnthusiaStaff/wiki/Developer-Guide-Index), [Developer Code Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Developer-Code-Guide), [Code Review Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Code-Review-Guide).

Feature hubs: [Moderation, Punishments, and Reports](https://github.com/wsg138/EnthusiaStaff/wiki/Moderation%2C-Punishments%2C-and-Reports), [Discord Moderation Platform](https://github.com/wsg138/EnthusiaStaff/wiki/Discord-Moderation-Platform), [Website and Web API](https://github.com/wsg138/EnthusiaStaff/wiki/Website-and-Web-API), [Staff Tools, Investigations, and Player State Safety](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Tools%2C-Investigations%2C-and-Player-State-Safety), [Integrations, Migration, and Release Readiness](https://github.com/wsg138/EnthusiaStaff/wiki/Integrations%2C-Migration%2C-and-Release-Readiness).
