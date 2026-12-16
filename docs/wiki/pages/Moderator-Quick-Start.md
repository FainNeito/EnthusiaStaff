# Staff Quick Start

Use this as a practical command reference. Read [Staff Handbook](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Handbook) for judgment and conduct, [Helper Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Helper-Guide) for new Helpers, and [Implementation Status](https://github.com/wsg138/EnthusiaStaff/wiki/Implementation-Status) for component-specific deployment boundaries. Commands below describe merged interfaces; use them only where approved and authorized.

## When you are online and available

Staff have no scheduled shifts. Help when you are online and available; enter Staff Mode for the work that requires it, rather than as a routine login step.

| Need | Command or action |
| --- | --- |
| See available staff and pending requests | `/staffwho` |
| Toggle the configured staff chat | `/staffchat` |
| Enter or exit Staff Mode | `/staff` |
| Enter visibly / vanished (eligible ranks) | `/staff -nv` / `/staff -v` |
| Toggle staff-tool inventory | `/staffinv` |
| Open staff tools | `/stafftools` |
| See open player reports | `/reports` |
| See AI review queue (authorized, configured) | `/aireview` |

Helpers cannot use full vanish, even if a stale preference exists. Do not enter Staff Mode to escape combat or gain normal gameplay information. Most sensitive in-game actions require usable active duty; the `enthusiastaff.punish.offduty` permission is a specific, deliberate exception for the punishment path, not general off-duty authority.

## Handle a report

1. Open `/reports`. Read the target, reason, description and available context.
2. Claim the report through the GUI, or use the documented revision-bound text command if needed.
3. Investigate using tools you are permitted to use. A report is not proof on its own.
4. Preserve the relevant allowed evidence and factual notes.
5. If warranted, apply the configured punishment or submit an approval request.
6. Check the recorded outcome. Finish the report using the relevant close, no-violation or awaiting-review action and private action note.

The current GUI asks for a private note and separate confirmation for state changes. The text fallbacks are in [Reports and Evidence](https://github.com/wsg138/EnthusiaStaff/wiki/Reports-and-Evidence); use the latest report revision and uppercase `CONFIRM` when required. Never reveal who reported the player.

## Issue a punishment

| Need | Command |
| --- | --- |
| Pick an online target | `/punish` |
| Open the selected target | `/punish <player>` |
| Resume a saved review | `/punish resume <player>` |
| Filter by sanction | `/warn <player>`, `/mute <player>`, `/kick <player>`, `/ban <player>` |
| Read history | `/history <player>` |
| Inspect a case | `/case view <case-id>` |

Select the configured reason; review the recommended sanction(s), duration, relevant history and visibility; add a factual explanation/evidence reference; confirm once. A preview or draft is not a sanction. If approval is required, submit the request and wait for an eligible reviewer. Do not bypass it using a filtered command.

If a sanction must be corrected, identify the exact sanction and use the authorized [Punishment System](https://github.com/wsg138/EnthusiaStaff/wiki/Punishment-System) procedure. Do not create a replacement or erase history.

## Investigate

| Need | Command or action |
| --- | --- |
| Observe without interference | `/stafftools spectate <player>` or authorized staff tools |
| Inspect player context | `/inspect <player>` |
| Capture client context | `/client <player>` |
| Read permitted investigation flags | `/staffflags list <player>` |
| View inventory / Ender chest | `/invsee <player>` / `/endersee <player>` |
| Temporarily freeze during an investigation | `/freeze <player> <reason>` |
| Check an existing freeze | `/freeze status <player>` |
| Release a freeze | `/unfreeze <player> <reason> CONFIRM` |

A client brand, investigation flag, AI alert or suspected alt is not proof of misconduct. View-only access is not permission to edit assets. Keep sensitive coordinates, private messages, and investigation data out of ordinary chat. See [Incident Playbooks](https://github.com/wsg138/EnthusiaStaff/wiki/Incident-Playbooks) and [Inventory and Confiscation Safety](https://github.com/wsg138/EnthusiaStaff/wiki/Inventory-and-Confiscation-Safety).

## Discord and web

Use the approved StaffBot `/moderate` or private user/message context action for the relevant platform. `/review-queue` exposes authorized review queues, and `/review-request` supports eligible reviewers. Use only your own verified linked staff identity; do not share a staff launch link. Confirm the target, platform, intent and actual result. The private staff browser workspace is separate from the public appeal/punishment site.

See [Discord Moderation Platform](https://github.com/wsg138/EnthusiaStaff/wiki/Discord-Moderation-Platform), [Website and Web API](https://github.com/wsg138/EnthusiaStaff/wiki/Website-and-Web-API) and [AI Moderation Review](https://github.com/wsg138/EnthusiaStaff/wiki/AI-Moderation-Review).

## Stop rather than retry

Do not repeatedly click or rerun a destructive action when it reports an error, changed recommendation, conflict, pending approval, unknown delivery or recovery state. Check history/case/status, record the ID and escalate if the outcome is uncertain. If a staff snapshot is not restored correctly, stop normal play and follow [Recovery and Troubleshooting](https://github.com/wsg138/EnthusiaStaff/wiki/Recovery-and-Troubleshooting).

When finished, hand off unresolved reports, release justified temporary restrictions when no longer needed, exit Staff Mode, and confirm your normal state is restored.
