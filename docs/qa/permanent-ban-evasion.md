# Permanent ban evasion

## Requirement and plan

Cover new and active direct bans for evasion.ban and evasion.network-identity-ban. Leave unrelated offenses, inherited rows, expired sanctions and overturned cases alone. Preserve approved pair exemptions. Resolve the installed legacy policy first, then bind protected public address tokens to the source sanction and enforce at Velocity admission. Convert existing rows separately under console control.

## Review

The loader preserves configured rank requirements and selects the permanent step. The store refuses temporary ban writes for these reasons. Historical Policy V2 profiles remain unchanged. Verify legacy policy authority before rollout. General automatic inheritance remains opt-in. The active proxy records protected network identity even with inheritance off. Confirm the proxy sees actual client public addresses before enabling this build. Shared public gateways can affect unrelated users.

Each direct banned login can bind its current address. An address match denies admission without issuing a personal ban to another account. SHARED_HOUSEHOLD, APPROVED_ALT and NOT_RELATED exempt the specific pair only. A separate active case can still block that account. Revocation or full overturn stops enforcement. Missing, ambiguous or newer-than-issue observations may leave a case unbound until a direct attempt. Old key versions do not match the current key.

## Verification and rollout

Base fb5e45cd417438a5d5d2f05bbe2bf4371db31713. Initial checks exposed the progressive ladder, missing gate and retained installed ladder. The final domain, persistence, Paper and Velocity run passed 2237 tests with one Windows symlink skip. Both shadow JARs contain V33 and BanEvasionGate. H2 exercised admission and conversion. Integration tests compiled. MariaDB and live client login tests are outstanding.

Local only. Before deploying verify backups, V33 on a MariaDB copy, public address forwarding and a stable HMAC key. Update Paper and Velocity together. From the active Velocity console run `estaff evasion-bans preview`, review counts, then `estaff evasion-bans apply` and preview again. Temporary counts should reach zero. Preview reports current missing bindings and apply reports remaining missing bindings. Retain event history for restoring individual previous expirations. Reverting binaries alone does not undo conversions. Verify a direct denial, same-IP denial, exempt admission and revocation on test accounts.
