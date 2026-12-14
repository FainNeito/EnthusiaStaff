# AI Moderation Review

EnthusiaStaff Paper includes an AI moderation review interface for authorized staff. It connects to a separately configured moderation service; the review queue is not itself the punishment system and an AI label is not a finding of misconduct.

See [Staff Handbook](https://github.com/wsg138/EnthusiaStaff/wiki/Staff-Handbook) for conduct and investigation expectations and [Implementation Status](https://github.com/wsg138/EnthusiaStaff/wiki/Implementation-Status) for deployment boundaries.

## Staff workflow

1. Enter usable Staff Mode and run `/aireview` to open the queue if your permissions and the service configuration allow it.
2. Select an item and read its available context. The model's result, priority or label is a suggestion/record to review, not proof.
3. Consider the actual conduct, relevant conversation and applicable rule. Do not fill gaps with guesses or punish on an ambiguous label alone.
4. Use the permitted review/correction controls. Approving a proposed correction is distinct from applying a Minecraft or Discord sanction.
5. If the queue is stale, the service is disabled/unreachable or context is missing, defer and escalate rather than making an unsupported determination.
6. Use the normal configured punishment or report workflow separately if an independently established violation warrants it.

## Command and permission reference

The merged command provides a GUI and text subcommands including `list`, `refresh`, `view`, `allow`, `block`, `review`, `label`, `approve` and `reject`. Prefer the GUI and its current prompts for specific argument forms.

| Permission | Purpose |
| --- | --- |
| `enthusiastaff.ai-review.queue` | Queue access |
| `enthusiastaff.ai-review.detail` | Authorized event details |
| `enthusiastaff.ai-review.correct` | Authorized corrections |
| `enthusiastaff.ai-review.admin` | Separately enabled Admin/Founder override, with current rank check |

These permissions do not bypass active duty, service availability or action-time authorization. Do not grant administrative override to ordinary reviewers just to make a button work.

## Privacy and failure safety

Use only the available authorized context. Do not copy private chat or raw event details into public messages, external issue trackers or ordinary Discord channels. Do not assume the service retains every exact message or historical punishment explanation. If material is missing, record the limitation rather than inventing evidence.

The queue and alerts must be delivered only to currently authorized recipients, including after an async lookup, disconnect/reconnect or permission change. A successful queue load is not proof of a completed correction, nor is a correction proof of model retraining.

## Source and review

- [Paper AI review package](https://github.com/wsg138/EnthusiaStaff/tree/main/paper/src/main/java/net/enthusia/staff/paper/aireview): AiReviewCommand, AiReviewSubsystem, AiReviewHttpClient, AiReviewPermissions, GUI controller/renderer, load/write fences and queue delivery.
- [Paper plugin command and permission declaration](https://github.com/wsg138/EnthusiaStaff/blob/main/paper/src/main/resources/plugin.yml).
- [PR #822](https://github.com/wsg138/EnthusiaStaff/pull/822): merged authorization and owner-thread alert delivery repair.

Operators should verify the configured service, queue freshness, authorization, safe private output, correction outcomes and provider failure behavior on the exact deployed candidate. Do not disclose endpoints, access keys, real player context or internal moderation service records.

Related: [Moderator Quick Start](https://github.com/wsg138/EnthusiaStaff/wiki/Moderator-Quick-Start), [Reports and Evidence](https://github.com/wsg138/EnthusiaStaff/wiki/Reports-and-Evidence), [Privacy and Data Handling](https://github.com/wsg138/EnthusiaStaff/wiki/Privacy-and-Data-Handling), [Code Review Guide](https://github.com/wsg138/EnthusiaStaff/wiki/Code-Review-Guide).
