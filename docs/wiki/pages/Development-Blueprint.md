# Remaining Development Map

EnthusiaStaff is live and under active development. This map is not a package-worker dashboard or a declaration that the entire project is pre-release. [Implementation Status](https://github.com/wsg138/EnthusiaStaff/wiki/Implementation-Status) tracks merged source; [current roadmap](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/current-roadmap.md), open issues and PRs track assigned work.

## Remaining areas

| Area | Work and evidence still needed |
| --- | --- |
| Minecraft moderation | Reconcile active guided punishment, approval, stale GUI/worker and exact-sanction fixes; preserve Policy v1 authority while Policy v2 remains disabled/shadow. |
| Reports and AI | Complete scoped report delivery/case-integration work; verify current AI service, staff review, provider/privacy and failure behavior. |
| Staff Mode and tools | Continue exact restoration/recovery, inventory and client/provider/Folia acceptance; preserve current rank and visibility rules. |
| Discord and identity | Verify configured moderation, investigation and inheritance behavior; finish outstanding unlink/relink, broader combined actions, role/chat/console parity and migration work. |
| Web | Verify private production action capabilities, public site/appeal/account route deployment, authentication and actual end-to-end outcomes. |
| Providers and infrastructure | Finish scoped provider integrations and exact release/topology/upgrade/recovery/load acceptance. |

These are themes, not permission to duplicate an active package or claim an open PR has merged.

## What already exists

The merged repository includes Paper/Velocity, standalone StaffBot, the transition authority bridge, provider-neutral contracts, V31 as the highest schema version, Discord moderation/identity/investigation state, configured console/chat/role paths, signed private browser actions, public website account and appeal routes, AI moderation review and Staff Mode/player-state workflows. Details belong in the focused hubs rather than this roadmap.

LiteBans has been removed from the current network according to the [current feature reference](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/feature-reference.md); retain old migration/cutover evidence as historical. DiscordSRV retirement and each replacement integration remain component-specific decisions.

## Release discipline

- Resolve active ownership and migration collisions before editing a shared surface.
- Keep current merged, deployed and accepted behavior distinct.
- Review authorization and durable state/transaction boundaries before presentation.
- Validate the exact candidate across relevant Java/Bedrock/Folia, Discord, website, provider, upgrade, restart, recovery and failure scenarios.
- Preserve single-authority cutover and safe rollback boundaries.
- Use supported provider contracts; do not add competing direct SQL or duplicate enforcement paths.
- Treat private evidence, credentials and identity data as restricted; record only sanitized acceptance evidence.
- Reconcile an affected component when a later change invalidates its earlier proof.

## Start here

- [Developer Guide Index](https://github.com/wsg138/EnthusiaStaff/wiki/Developer-Guide-Index) and [Developer Code Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Developer-Code-Guide) — source navigation
- [Build and Testing](https://github.com/wsg138/EnthusiaStaff/wiki/Build-and-Testing) and [Code Review Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Code-Review-Guide) — evidence and review
- [Moderation, Punishments, and Reports](https://github.com/wsg138/EnthusiaStaff/wiki/Moderation%2C-Punishments%2C-and-Reports) and [AI Moderation Review](https://github.com/wsg138/EnthusiaStaff/wiki/AI-Moderation-Review) — moderation
- [Staff Tools, Investigations, and Player State Safety](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Tools%2C-Investigations%2C-and-Player-State-Safety) — staff and recovery
- [Discord Moderation Platform](https://github.com/wsg138/EnthusiaStaff/wiki/Discord-Moderation-Platform) and [Website and Web API](https://github.com/wsg138/EnthusiaStaff/wiki/Website-and-Web-API) — Discord/web
- [Integrations, Migration, and Release Readiness](https://github.com/wsg138/EnthusiaStaff/wiki/Integrations%2C-Migration%2C-and-Release-Readiness) — provider and cutover boundaries
