# Founder-only recovery of imported bans

The ordinary hierarchy is unchanged. This recovery route is for a verified LiteBans account or network ban only. It does not reassign the original issuer, delete the case, overturn the decision or remove its escalation contribution.

1. Grant `enthusiastaff.sanction.recover-litebans` only in the approved active Founder permission context. It is not granted by default and must not be added to the public command whitelist. The player also needs the permanent owner identity and an active Staff Mode session; console and legacy rank aliases alone are not eligible.
2. Obtain the exact case ID from moderation history. Run `/recoverimportedban preview <case-id> <reason>` while Staff Mode is active.
3. Review the sanction UUID, scope and expiration. Use the returned `/recoverimportedban confirm <code>` within 90 seconds on the same backend. The confirmation is single-use and tied to the reviewing Founder, their current Staff Mode session and the sanction revision. If the case or Staff Mode session changed, preview again. The queued write rechecks active mode, the same duty session, the Founder identity and the explicit recovery permission through LuckPerms. If authority cannot be confirmed, nothing is written.
4. Check history for the appended end event. The existing notification and inherited-sanction reconciliation paths apply. A network identity ban can affect other connections matched by that sanction. Independent bans remain unchanged. A later migration reconciliation must not overwrite a Founder recovery.

No schema migration is required by this change. Recovery refuses unverified mappings, native SYSTEM cases and ambiguous direct sanctions.
