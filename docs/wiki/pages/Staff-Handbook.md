# Staff Handbook

This is the day-to-day guide for Enthusia staff, from a new Helper to an experienced Moderator. Your job is to keep the community fair and enjoyable, not to catch the largest possible number of people or win arguments with players.

EnthusiaStaff is in use on the network and continues to change. Use the tools approved and available in your environment. [Implementation Status](https://github.com/wsg138/EnthusiaStaff/wiki/Implementation-Status) distinguishes merged features from deployment and acceptance; this handbook does not grant permissions or create new punishment rules.

## Start here

| I need to… | Where to go |
| --- | --- |
| Learn the basic commands and workflow | [Moderator Quick Start](https://github.com/wsg138/EnthusiaStaff/wiki/Moderator-Quick-Start) |
| Understand what I can do as a Helper | [Helper Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Helper-Guide) |
| Investigate a report or possible violation | [Reports and Evidence](https://github.com/wsg138/EnthusiaStaff/wiki/Reports-and-Evidence) |
| Issue, review or correct a punishment | [Punishment System](https://github.com/wsg138/EnthusiaStaff/wiki/Punishment-System) |
| Observe a player or use staff tools | [Staff Mode Vanish and Freeze](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Mode-Vanish-and-Freeze) |
| Handle an incident I have not seen before | [Incident Playbooks](https://github.com/wsg138/EnthusiaStaff/wiki/Incident-Playbooks) |
| Moderate Discord or use the private staff website | [Discord Moderation Platform](https://github.com/wsg138/EnthusiaStaff/wiki/Discord-Moderation-Platform), [Website and Web API](https://github.com/wsg138/EnthusiaStaff/wiki/Website-and-Web-API) |
| Check authority or resolve an error | [Rank Authority](https://github.com/wsg138/EnthusiaStaff/wiki/Rank-Authority), [Recovery and Troubleshooting](https://github.com/wsg138/EnthusiaStaff/wiki/Recovery-and-Troubleshooting) |

## 1. Expectations on and off duty

- Be respectful and impartial. Apply the same standard to friends, guild members, rivals and strangers.
- Keep staff work separate from gameplay. Do not use teleportation, observation, inventories, staff chat, hidden information or staff permissions to benefit yourself or someone else.
- Use the least intrusive authorized action that actually addresses the problem. Being staff does not mean intervening in every disagreement.
- Keep investigation material and internal discussions private. Only share relevant information with authorized staff who need it.
- Hand off a case involving your own dispute, close friends or guild interests rather than deciding it yourself.
- Admit mistakes promptly. Ask another staff member if you are unsure; do not conceal an incorrect action.

Permanent rank is not the same as active duty. Enter Staff Mode when the workflow requires it, and leave when your work is complete. Never enter it to avoid combat, escape a normal gameplay consequence or protect your own items.

## 2. Roles and escalation

| Role | Everyday responsibility |
| --- | --- |
| Helper | Help players, handle ordinary permitted moderation, collect evidence and submit requests or hand off more serious cases. Helpers are visible in Staff Mode, not fully vanished. |
| Moderator | Investigate more complex incidents, apply authorized policy outcomes and review eligible requests. |
| Developer | Technical diagnosis, testing and authorized investigation. Technical access does not automatically grant Minecraft punishment authority. Discord authority is separate. |
| Admin | Complex decisions, higher-level reviews, serious incidents, recovery coordination and configuration within assigned authority. |
| Founder/Owner | Exceptional authorization, final policy and operational decisions, major incidents and owner-level recovery. |

These are practical responsibilities, not a substitute for [Rank Authority](https://github.com/wsg138/EnthusiaStaff/wiki/Rank-Authority). Permissions, current duty state, target protection, platform and the configured policy determine whether an individual action is allowed. Never use a different command, another staff account or another platform to bypass a denial or required approval.

## 3. Helping while online

Enthusia does not schedule staff shifts. Staff help whenever they are online and available. Joining the server does not mean you have to enter Staff Mode or stop normal gameplay. Use Staff Mode when you need it for staff work.

1. When you are available to help, check staff chat and pending work. Use `/staffwho` to see the authorized staff roster and pending request count when available.
2. Enter `/staff` when the staff action requires active duty. Helpers remain visible; vanish-capable ranks can choose visible or vanished entry. See [Staff Mode Vanish and Freeze](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Mode-Vanish-and-Freeze).
3. Open `/reports` or the appropriate authorized review queue. Take responsibility for one investigation rather than duplicating another staff member's work.
4. Collect the facts, choose a response, and record the outcome using the workflow below.
5. If you need to return to gameplay or log off, finish or hand off any investigation you have taken responsibility for. Release temporary restrictions you own when they are no longer justified, using the approved procedure.
6. Exit Staff Mode and ensure your normal state has returned. If restoration is incomplete, stop normal gameplay and escalate rather than forcing it.

The separately granted `enthusiastaff.punish.offduty` permission permits the `/punish` path without an active Staff Mode session. Do not assume your rank automatically has this grant or that it applies to all other staff tools.

## 4. Investigate before deciding

Use this process for chat incidents, suspected cheating, player reports and Discord concerns.

1. **Identify the subject and scope.** Confirm the correct Minecraft account/UUID or Discord user. Check whether the conduct occurred in Minecraft, Discord or another supported surface. A similar username is not identity proof.
2. **Understand the context.** A report, AI flag, anticheat alert, network relationship or screenshot is an investigation lead, not an automatic finding. Consider the messages/events immediately before and after the incident.
3. **Stop ongoing harm if necessary.** Use an authorized temporary restriction or ask a qualified staff member to intervene. Preserve evidence before it is lost, when safe.
4. **Choose the exact configured reason.** Match the behavior you can establish, not the punishment duration you personally want. Check relevant history and distinguish repeated behavior from a first incident.
5. **Review and act once.** Check target, scope, reason, recommended result, visibility and any required approval. Submit through the normal workflow.
6. **Verify and record.** Check the actual outcome (committed, requested, denied, pending, unknown or failed). Update the report/case or hand it off. Do not treat a queued request as an applied punishment.

If there is insufficient evidence, leave the decision open for review or close it as no violation according to the report procedure. Do not invent an offense to make a report actionable.

## 5. Choosing a proportionate response

The following examples help identify an appropriate workflow; the configured policy, evidence and authorization decide the actual sanction.

| Situation | Practical response |
| --- | --- |
| Ordinary question or misunderstanding | Explain the rule or help the player; no punishment is needed solely because someone asks a question. |
| Minor disruption | Use a calm reminder or the matching warning workflow if the policy calls for it. |
| Continued or serious chat misconduct | Preserve the relevant context and select the matching configured reason; review the warning/mute recommendation. |
| Suspected cheating | Observe safely, collect supported evidence and ask for a second opinion if uncertain. An alert alone is not proof. |
| Active exploitation, serious threats, exposure of private information | Limit ongoing harm within your authority and escalate promptly. Keep sensitive details private. |
| Possible ban/mute evasion or an alt | Inspect the actual active sanction and verified account relationship. Do not independently punish every suspected alt. |
| Wrong or questionable sanction | Preserve the case; use the authorized correction/appeal path, not a compensating punishment. |

## 6. Minecraft punishments and approvals

Open `/punish` for the online-player picker, or `/punish <player>` for a specific account. Filtered commands such as `/warn <player>`, `/mute <player>` and `/ban <player>` enter the same central configured-policy workflow.

- Check the exact target and current history.
- Select the category and reason that match the incident.
- Review the configured outcome, including every sanction, duration and public/private visibility.
- Provide a concise factual explanation and permitted evidence reference.
- Confirm once. If a request is required, submit it and leave the decision to an eligible reviewer.
- Check the recorded result. If the interface says the policy/history changed, reopen or refresh the review and assess the new recommendation before confirming.

An unfinished review may be resumable with `/punish resume <player>`. A draft or preview is not a punishment. The configured ladder, not a remembered duration or an AI recommendation, governs the current authoritative workflow. Policy v2 shadow results and unmerged guided-punishment work must not be treated as authority.

See [Punishment System](https://github.com/wsg138/EnthusiaStaff/wiki/Punishment-System) for creation/corrections and [Moderator Quick Start](https://github.com/wsg138/EnthusiaStaff/wiki/Moderator-Quick-Start) for the concise command flow.

## 7. Reports, evidence and notes

Open `/reports`, read the original description/context, claim when appropriate and investigate. Use the available private note and confirmation screens. Resolve the report after you know the outcome, not merely because you opened the punishment GUI.

A useful note separates observations from interpretations. Include:

- **What happened:** concise description of the relevant conduct.
- **When and where:** approximate time, server or channel, and relevant incident identifiers.
- **Evidence:** permitted references, what they establish, and what they do not.
- **Decision:** chosen reason, action or approval status, and why it fits.
- **Next step:** what remains uncertain or who is taking over.

Example (fictional): “Repeated unsolicited advertising in public chat after a reminder. Relevant chat context retained in the report. Reviewed the advertising reason; request submitted for review. No sanction confirmed yet.”

Do not paste raw private messages, unrelated player information, or passwords into notes, public reasons or Discord channels. Do not assume all historical messages or exact punishment explanations are retained; use only evidence the approved system actually provides. See [Reports and Evidence](https://github.com/wsg138/EnthusiaStaff/wiki/Reports-and-Evidence) and [Privacy and Data Handling](https://github.com/wsg138/EnthusiaStaff/wiki/Privacy-and-Data-Handling).

## 8. Discord, website and AI review

### Discord and the private staff workspace

Use the authorized StaffBot commands and private moderation workspace. Start with `/moderate`, an approved user/message context action, or `/review-queue` as appropriate. A staff Discord role alone does not authorize moderation; your linked staff identity, current rank and action-specific permissions must be valid.

The browser workspace uses short-lived staff launches. Do not share launch links. Check whether the action is Minecraft or Discord, check the subject, and review the result before confirming. Cross-platform restrictions and verified-account inheritance follow the configured service policy; do not assume every sanction applies everywhere. If an effect or notification is pending/unknown, look up the existing record before creating another action.

Use the authorized website appeal process for appeals. Keep staff evidence and deliberation out of the public punishment listing.

### AI moderation review

When configured and permitted, `/aireview` opens the in-game AI review queue while on duty. Read the original context available to you, judge the conduct independently and use only the permitted review/correction controls. Do not blindly approve a model result, manufacture missing evidence, or punish separately merely because an AI label exists. If context is insufficient or the service is stale/unavailable, defer and escalate. Review actions and actual sanctions are distinct.

See [AI Moderation Review](https://github.com/wsg138/EnthusiaStaff/wiki/AI-Moderation-Review) for the detailed queue and permission guide, and [Discord Moderation Platform](https://github.com/wsg138/EnthusiaStaff/wiki/Discord-Moderation-Platform) and [Website and Web API](https://github.com/wsg138/EnthusiaStaff/wiki/Website-and-Web-API) for current implementation boundaries.

## 9. Communicating with players

Keep explanations short, neutral and factual. Do not debate a case in public chat or reveal reporter identity.

- Reminder: “Please stop sending repeated messages in chat.”
- Investigation: “We're reviewing the situation. Please give us a moment to check the context.”
- Dispute: “If you believe the decision is incorrect, please use the approved appeal process so it can be reviewed.”
- Uncertain outcome: “I'm checking whether the action completed. I don't want to give you incorrect information.”

These are examples, not required scripts. Disagreeing with a staff member is not by itself another violation. If the conversation becomes unproductive, step away or hand off.

## 10. Stop conditions and handoffs

Stop and involve the appropriate reviewer or Admin/Owner when a target is protected, evidence conflicts, an exploit or major economy loss is suspected, a severe or permanent outcome needs approval, a service is unavailable, or a punishment/storage/recovery result is ambiguous.

For a handoff, include the report or case reference, what you observed, permitted evidence, what you attempted, the result actually shown, and the outstanding decision. Do not submit the same sanction again just because Discord delivery, network enforcement or the GUI response is delayed. For inventory or Staff Mode failures, stop further changes and preserve the recovery record.

See [Incident Playbooks](https://github.com/wsg138/EnthusiaStaff/wiki/Incident-Playbooks), [Recovery and Troubleshooting](https://github.com/wsg138/EnthusiaStaff/wiki/Recovery-and-Troubleshooting) and [Inventory and Confiscation Safety](https://github.com/wsg138/EnthusiaStaff/wiki/Inventory-and-Confiscation-Safety).

## Before returning to gameplay or logging off

- Every claimed report is resolved or explicitly handed off.
- Every submitted action has a known recorded outcome or a named person following up.
- Temporary freezes and other temporary staff interventions are accounted for.
- Private evidence remains private.
- You have exited Staff Mode and your normal state is restored, or you have escalated a recovery problem.
