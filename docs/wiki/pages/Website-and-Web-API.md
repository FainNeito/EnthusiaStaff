# Website and Web API

The public Enthusia website, Velocity API, private staff moderation workspace and StaffBot API are separate surfaces. They must not share unrestricted authority or expose raw moderation records.

## Which surface to use

| Surface | Audience and role |
| --- | --- |
| Public Enthusia site | Player-facing punishment/search/appeal workflows and account linking |
| Velocity website API | Server-side authenticated website requests and sanitized public projections |
| Production private staff workspace | Authorized staff browsing and configured Minecraft/Discord moderation actions |
| Staging staff workspace | Read/simulation preview; no live punishment authority |
| StaffBot private API | Authenticated server-side launch, reads, action preparation/confirmation/status; routes to the appropriate authority |

Production workspace and action paths are described in the [production web runbook](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/staff-bot-production-web.md) and [Minecraft punishment flow](https://github.com/wsg138/EnthusiaStaff/blob/main/moderation-web/minecraft-punishments.md). This is source/runbook evidence, not an independent check of the currently deployed service.

## Staff: using the private workspace

Use the supported StaffBot `/moderate` command or authorized user/message context action to obtain a short-lived, one-use launch. Do not share launch links or browser session information.

- Check the selected identity and whether the proposed action is Minecraft or Discord.
- Read history and relevant evidence only within the authorized private interface.
- Choose the configured reason/action and review the prepared outcome.
- Confirm once. For Minecraft, the server-side policy resolves configured sanctions and approval requirements; for Discord, the effect policy and guild hierarchy govern the request.
- Use **Check status** or the durable punishment/case record if a confirmation response is lost. Expired sessions or restarts may require checking history before preparing another action.

Do not treat a simulated preview or queued request as a completed sanction. Inventory/economy/asset operations and unsupported actions stay in their approved in-game or owning-provider workflow. See [Staff Handbook](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Handbook) and [Discord Moderation Platform](https://github.com/wsg138/EnthusiaStaff/wiki/Discord-Moderation-Platform).

## Public site and appeals

The [aggregate public site component](https://github.com/wsg138/EnthusiaStaff/tree/main/components/enthusia-site) includes the synchronized website and Cloudflare Pages Functions. The website is not a privileged MariaDB client. It derives authenticated account identity on the server side and uses the restricted Velocity API.

The merged workflow supports punishment-code claim/revalidation, eligibility, appeal submission, the player's own appeals, editing an eligible unclaimed appeal, reviewer list/claim/decision/reopen, and appeal acceptance through exact-sanction authority. Current permissions, state, expected versions and idempotency prevent stale or conflicting decisions. Do not promise that an appeal is eligible, editable or accepted merely because a button is visible.

Staff reviewing appeals should check the actual case and sanction, consider the submitted explanation, record a factual decision and use the authorized review flow. Never reveal the reporter or private evidence in a public response.

## Velocity API route reference

Current router: [WebsiteApiRouter.java](https://github.com/wsg138/EnthusiaStaff/blob/main/velocity/src/main/java/net/enthusia/staff/velocity/WebsiteApiRouter.java).

Public-safe reads:

```text
GET /v1/public/punishments
GET /v1/public/search
GET /v1/public/cases/{caseId}
```

Authenticated workflow requests:

```text
POST /v1/website/accounts
POST /v1/website/accounts/link
POST /v1/website/punishment-codes/claim
POST /v1/website/punishment-codes/revalidate
POST /v1/website/appeals/eligible
POST /v1/website/appeals/mine
POST /v1/website/appeals/submit
POST /v1/website/appeals/{appealId}/edit
POST /v1/website/appeals/reviewer/list
POST /v1/website/appeals/reviewer/{appealId}/claim
POST /v1/website/appeals/reviewer/{appealId}/decision
POST /v1/website/appeals/reviewer/{appealId}/reopen
POST /v1/website/appeals/accept
```

Account lookup returns only the bounded current identity data belonging to the authenticated website account. The link route supports starting and polling the in-game challenge; browser-supplied Discord identity is not trusted. See [account route reconciliation](https://github.com/wsg138/EnthusiaStaff/blob/main/docs/website-account-reconciliation-20261102.md).

These are merged route definitions, not a public promise that every deployment exposes every route.

## StaffBot and Cloudflare trust boundary

The [moderation-web component](https://github.com/wsg138/EnthusiaStaff/tree/main/moderation-web) uses a protected Worker/static-assets workspace with one-time launches, short-lived browser sessions, CSRF checks and signed private requests. Production and staging deployments use distinct configuration and application identity. The staging preview is not a live authority.

The browser must never supply authoritative staff rank, target identity proof, approved sanctions, durations or approval decisions. The owning server-side service validates current actor/target/policy state at preparation and confirmation. A private StaffBot read credential does not grant mutation or public API authority.

The production Minecraft flow prepares the same configured-policy draft via the signed Paper authority boundary; it cannot add arbitrary sanctions or asset operations. The production Discord flow delegates effects to the durable worker. Authentication and request replay protection are separate from authorization and idempotent application.

Do not publish private tunnel routes, signing keys, raw tokens, actual configuration values or operational credentials in the Wiki.

## Privacy rules

Public projections must be explicitly allowlisted and bounded. Do not expose reporter identity, staff notes, private messages, raw network/alt identity, sensitive coordinates, provider payloads, credentials or private recovery state. Private staff access still requires current permission and a legitimate moderation purpose.

See [Privacy and Data Handling](https://github.com/wsg138/EnthusiaStaff/wiki/Privacy-and-Data-Handling) and [Code Review Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Code-Review-Guide).

## Developer and operator navigation

- [Velocity website implementation](https://github.com/wsg138/EnthusiaStaff/tree/main/velocity/src/main/java/net/enthusia/staff/velocity): WebsiteApiRuntime, WebsiteApiServer, WebsiteApiAuthenticator, WebsiteApiRouter, WebsiteAppealEndpoint, WebsiteAppealWorkflowEndpoint.
- [StaffBot implementation](https://github.com/wsg138/EnthusiaStaff/tree/main/staff-bot/src/main/java/net/enthusia/staff/discordbot): moderation read/action API and launch issuance.
- [Worker source and tests](https://github.com/wsg138/EnthusiaStaff/tree/main/moderation-web): session/security, action forwarding, production and staging builds.
- [Public site component](https://github.com/wsg138/EnthusiaStaff/tree/main/components/enthusia-site): frontend, Pages Functions and synchronized integration contract.
- [Staff Bot Runtime and Operations](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Bot-Runtime-and-Operations), [Configuration](https://github.com/wsg138/EnthusiaStaff/wiki/Configuration), [Build and Testing](https://github.com/wsg138/EnthusiaStaff/wiki/Build-and-Testing), [Recovery and Troubleshooting](https://github.com/wsg138/EnthusiaStaff/wiki/Recovery-and-Troubleshooting).

Review exact artifact/configuration identity, direct-access denial, launch replay, expired/stale authorization, CSRF, private reads, action prepare/confirm/status, public privacy, and actual end-to-end outcomes separately.
