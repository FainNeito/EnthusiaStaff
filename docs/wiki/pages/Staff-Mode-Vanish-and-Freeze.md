# Staff Mode, Vanish, and Freeze

Use this page for the staff-facing procedure. The three systems are related but separate:

- **Staff mode** protects normal player state and supplies the staff hotbar.
- **Vanish** controls who can see staff during an investigation.
- **Freeze** temporarily restricts a player while staff investigate.

For implementation status and source files, use [[Staff Tools, Investigations, and Player-State Safety]]. For packet/visibility internals, use [[Vanish Internals]]. For the advanced tester tool, use [[Cheat Tester]].

> **Deployment boundary:** merged code and automated validation are not production acceptance. Use only the staff workflows approved for the live server, and do not infer Java/Bedrock/Folia/distributed acceptance from a command existing in source.

## Quick actions

```text
/staff
/vanish
/freeze <player> <reason>
/freeze keep <player> <reason> CONFIRM
/freeze status <player|uuid>
/freeze list
/unfreeze <player> <reason> CONFIRM
/stafftools
/stafftools help
/stafftools random
/stafftools spectate <player>
/stafftools follow <player>
/stafftools flyspeed <1-10>
/cheattester ...
```

If a staff-state, storage, provider, scheduler, or recovery error appears, stop repeating the action and use [[Recovery and Troubleshooting]].

## Staff mode

Enter or leave with:

```text
/staff
/staff -v
/staff vanish
/staff -nv
/staff visible
/staff recover
```

Bare `/staff` restores the remembered vanish preference for vanish-capable ranks. `-v` / `vanish` enters vanished, while
`-nv` / `visible` enters visible. **Helpers are always visible and cannot enter full vanish**; a Helper's old remembered or explicit vanish choice is forced visible. `/staff recover` retains its existing durable snapshot-recovery role.

Staff mode durably records the normal player state **before** applying the temporary staff profile. That saved state is the recovery authority for inventory, armor, offhand, XP, health/hunger, effects, location/server, game mode, flight and other owned state.

Entry should fail closed when combat safety, storage, worker capacity, or durable snapshot creation cannot be proved. A reconnect or restart recovers the existing durable session rather than creating a new “normal” snapshot from temporary staff state.

Fresh Staff Mode entry resolves visibility in this order: explicit command override, remembered preference, then first-use default of vanish ON. Helper is the exception: Helper entry is always forced visible and cannot enable vanish through an old preference, an explicit `-v`, a direct permission grant, or a transferred/persisted vanish snapshot. The preference is loaded before Staff Mode activation and the resolved choice is staged for the normal serialized vanish path. If the visibility choice cannot be persisted/applied, the fresh session leaves Staff Mode through normal snapshot restoration; failed restoration retains the existing recovery protections. Recovery and cross-server resume paths preserve allowed visibility state rather than bypassing current rank policy.

Mod, Developer, Admin, and Founder require an active Staff Mode session for normal vanish unless an explicitly unrestricted identity path applies. Helper has no full-vanish authority. Leaving Staff Mode disables the live vanish state but preserves the staff member's last intentional vanish preference for a later vanish-capable rank.

Use the Staff Chat tool or `/staffchat` to switch between the staff channel and your regular RoseChat channel. A public message you intentionally send can be seen by that channel's members while you are vanished. Plain-text replies to moderation GUI prompts are intercepted before public chat and Discord relay, including punishment reasons, private notes and case searches.

DiscordSRV hides real joins, quits and advancement announcements while you are vanished. Turning vanish on while visible uses the configured Discord leave announcement once. This also applies when Staff Mode enables vanish. Reconnecting while already vanished is silent.

### Before entering

- Finish or leave normal combat first.
- Enter only for legitimate staff work.
- Do not rearrange items to work around the snapshot/recovery model.
- Do not enter while status/verification reports a storage or recovery blocker.

Staff mode must never be used to escape combat, travel for normal play, protect ordinary items, find bases, or gain gameplay information.

### Game mode while Staff Mode is active

Staff Mode, vanish, and real game mode are separate states. The entry profile starts
Developer/Admin/Founder in Creative, Mod in protected Survival, and Helper in
Spectator. After activation:

- Developer, Admin, and Founder may freely use any normal Bukkit/Paper game mode,
  including Survival, Creative, Adventure, and Spectator.
- Helper and Mod may use only protected Survival or Spectator; they cannot enter
  Creative or Adventure while Staff Mode is active.
- Developer is a technical testing role: world/container interaction, Ender
  mutation, and combat testing remain available while on duty and are audit-logged.
  This does not elevate Developer into Mod/Admin punishment or approval authority.

While Staff Mode is active, every rank is prevented from activating pressure plates,
tripwire, buttons, levers, and sculk shriekers by contact or use. Sculk sensors,
calibrated sensors, and shriekers ignore vibrations attributed to staff or their
projectiles. Other players and ambient vibrations still trigger these blocks normally.

Changing game mode does not enter/leave Staff Mode and does not toggle vanish.
The selected mode is the real Bukkit/Paper game mode. Spectator block phasing comes
from actual Spectator mode; vanish itself does not add no-clip to Survival,
Creative, or Adventure. When Staff Mode exits, the exact pre-Staff game mode from
the durable snapshot is restored with the rest of the saved state.

Vanish now honors that same rank-authorized mode selection. Admin and Founder keep
their real Survival or Creative mode and its normal hotbar when enabling vanish;
they can switch into or out of real Spectator without disabling vanish. Lower
staff retain the Spectator-only restriction. Spectator itself uses Minecraft's
spectator controls instead of the normal inventory hotbar.

Java F3+N/F3+F4 shortcuts receive a client capability hint for Admin/Founder who
already have `minecraft.command.gamemode`. No operator status or server command
permission is granted. Real operators keep their existing status; loss of the
rank or command permission clears the hint. The server still authorizes the
requested mode, and vanilla keyboard shortcuts do not apply to Bedrock clients.

## Staff hotbar

The operational hotbar routes into existing commands/services; possessing the item does not grant authority.

| Slot | Tool | Normal action | Text/Bedrock fallback |
| ---: | --- | --- | --- |
| 1 | Random Player Teleport | Choose a suitable online target | `/stafftools random` |
| 2 | Player Inspector | Use on a player | `/inspect <player>` |
| 3 | Freeze | Use on a player | `/freeze <player> <reason>` |
| 4 | Reports | Open report management | `/reports` |
| 5 | Cheat Tester | Cycle/run bounded evidence probes | `/cheattester ...` |
| 6 | Follow / Spectate | Follow an eligible player | `/stafftools spectate <player>` |
| 7 | Vanish | Toggle normal vanish path (Mod/Developer/Admin/Founder only) | `/vanish` |
| 8 | Staff Chat | Toggle configured staff channel | `/staffchat` |
| 9 | Staff Tools Menu | Show available actions | `/stafftools` |

Cheat Tester is merged behavior, not a reserved future slot. It remains an advanced evidence-only tool with its own permissions, recovery rules, fake-entity/provider behavior and fake-base controls. Read [[Cheat Tester]] before using or reviewing it.

Every tool interaction rechecks the active session, owner UUID/session token, current explicit rank, canonical slot/material and action permission. Command-backed actions then continue through their normal policy/provider/operational-mode boundary.

Copied, transferred, stale-session, wrong-slot, wrong-material or wrong-owner staff items are rejected. Staff items are not intentionally merged back into normal inventory when the session ends.

### Staff Tools Menu

The Staff Tools item opens an inventory menu with the actions available to your current staff session. It only shows actions you can use now; every click is checked again before anything runs.

Inspector, Freeze and Follow / Spectate open a player picker. The picker has pages, refresh, back and close controls. It does not list you or vanished players, and it checks the selected player again before running the normal command path. If the player is not listed, is offline, or the menu is not convenient, use the command shown in the hotbar table instead.

Closing the picker while it is loading keeps it closed. Losing the relevant staff session, rank or permission closes the menu instead of letting a stale view run an action.

## Random teleport

Random teleport is an investigation tool, not free travel. Candidates are filtered for unsafe/inappropriate targets such as the actor, staff-mode players, vanished/frozen/exempt players, unsafe player state, and configured disabled worlds/backends.

Target state is sampled on the target's owning scheduler before the final asynchronous teleport. If no safe target exists, the action refuses safely.

Random-teleport/cooldown settings under `staff-tools` are restart-owned; `/estaff reload` must not claim to apply a restart-only change.

## Follow / spectate

`/stafftools spectate <player>` and the hotbar action share one path. The target must be an eligible player on the current backend and the target location is captured on the target's owning scheduler before the staff teleport.

Use `/stafftools flyspeed 5` to make manual Staff Mode flight five times normal speed while tracking a fast target. Staff Mode and the spectate permission are required. `/stafftools flyspeed 1` returns to normal flight during the session. Leaving Staff Mode restores the flight speed saved on entry.

Follow / Spectate does not own the staff member's game mode. It must not silently
toggle Staff Mode or vanish, and lower-rank game-mode restrictions still apply. A
safe refusal is preferable to cross-thread or state-ownership shortcuts.

## Cheat Tester

Cheat Tester performs short, bounded evidence probes such as totem refill, no-fall, velocity, auto-armor and optional fake-entity behavior. Fake-base controls render a client-side virtual structure without changing real world blocks.

It never issues a punishment automatically. State-changing testers journal recovery state before temporary mutations and must restore/verify owned state before becoming terminal.

Commands, limits, permissions, fake-base behavior, ProtocolLib degradation and privacy rules are documented in [[Cheat Tester]].

## Vanish

Toggle with:

```text
/vanish
```

Use vanish only when visible staff presence would interfere with a legitimate investigation. Helpers cannot use full vanish and remain visible in Staff Mode. For Mod, Developer, Admin, and Founder, live vanish is session-bound and uses a rank-aware visibility policy. An intentional `/vanish` change updates the durable preference used by the next bare `/staff` entry; automatic exit/rank reconciliation must not overwrite that preference.

Important limitation: hiding an entity through Paper does not automatically prove invisibility from every plugin, command suggestion, tab implementation, voice/chat provider, sound/particle effect, analytics surface or external API. Those are separate integration surfaces.

For exact session fencing, rank reconciliation, Paper visibility, ProtocolLib player-info behavior and uncovered surfaces, read [[Vanish Internals]].

## Freeze

Apply and release with:

```text
/freeze <player> <reason>
/freeze keep <player> <reason> CONFIRM
/freeze status <player|uuid>
/freeze list
/unfreeze <player> <reason> CONFIRM
```

Freeze is an investigation restriction, not a punishment duration. Keep an active staff member responsible for a frozen player and release/handoff the restriction when the investigation cannot continue.

Use `/freeze status` before changing an uncertain freeze. `/freeze list` shows up to 25 active freezes, oldest first, including the original reason and current offline handling. These two commands remain read-only when moderation changes are disabled.

Freeze must survive the durable lifecycle it claims to support and must not rely on one movement event while inventory, interaction, teleport, backend-switch or other bypasses remain open.

A fail-closed temporary restriction while durable freeze status is unavailable is not proof that a freeze row exists. Check authoritative state before unfreezing or retrying.

## Leaving staff mode

Run `/staff` again. Safe exit marks the durable session as exiting, removes temporary staff tools, restores the original snapshot, verifies the restored state, and only then closes the session.

Do not rebuild a failed restoration manually from memory, screenshots, or a new snapshot. Preserve the original durable recovery record and follow [[Recovery and Troubleshooting]].

## When to stop

Stop the workflow and escalate when:

- staff mode does not restore exact normal state;
- a staff tool reports stale/wrong owner/wrong session unexpectedly;
- a player disconnects or switches backend during a sensitive operation;
- storage/provider/scheduler health is uncertain;
- a freeze bypass or visibility leak is observed;
- Cheat Tester cannot prove cleanup/restoration;
- repeating an action might create a second effect.

Record the backend, player UUID, session/operation ID where available, time, exact error and what already happened. Do not clear durable rows or locks manually.

## Permissions and authority

### Snapshot recovery

Quitting does not discard the original snapshot. Rejoin the owning backend and use `/staff recover` when recovery remains pending. A stranded session may return only to its owning backend, including while its durable state still reads ACTIVE during reconnect processing; it cannot leave that backend until restoration is verified.

The owning backend's console can request `staff recover <online-player>`. Targeted recovery is console-only and does not delete a snapshot or bypass verification. Invalid command arguments do not toggle staff mode.

Restoration first verifies the original snapshot's SHA-256 integrity. It then compares every decoded saved field with freshly captured runtime state, including ordered inventory slots and item amounts/metadata, effects, location, experience, health and interaction flags. Equivalent serializer ordering and complete yaw rotations do not require identical serialized bytes. An actual mismatch retains recovery and logs only the differing field names; never clear the lock manually.

The invulnerability value is the stored entity flag paired with Bukkit's setter. Paper's computed damage-immunity getter also treats removed entities as immune, which can produce a false restoration mismatch during teleport processing. The reader is isolated to the verified Mojang-mapped Paper runtime methods and fails closed if those methods are unavailable. A failed restore remains available for a subsequent `/staff recover` attempt.

Staff Mode now cancels damage for protected ranks through its active session listener, so it does not write persistent invulnerability on entry. Recovery can clear a stored legacy flag on an inactive or restored protected profile. A protected staff rank, old staff tools, or paired collision and pickup flags can identify a legacy profile after reconnect. Unrestricted identities are exempt. Recovery verifies stored snapshots before repairing any leaked protection after exit.

The relevant command/tool permissions are listed in [[Commands and Permissions]]. Rank semantics are explained in [[Roles and Permissions|Rank-Authority]].

A permission node is an entry gate, not a replacement for central rank/action policy. Staff-mode items and Discord/GUI surfaces must not become alternate authority implementations.

## Go deeper

- [[Cheat Tester]] — tester controls, fake entities/bases, journaling and evidence interpretation.
- [[Vanish Internals]] — visibility, scheduler and packet details.
- [[Inventory and Confiscation Safety]] — player asset mutation/recovery.
- [[Staff Tools, Investigations, and Player-State Safety]] — merged-main status and source map.
- [[Commands and Permissions]] — command and node reference.
- [[Recovery and Troubleshooting]] — failure handling.
- [[Code Review Guide]] — developer/reviewer invariants.

## Owner fork staff privacy and restoration

Active staff mode uses the staff visibility matrix even with its separate vanish toggle off. Ordinary players cannot see on-duty staff through the Staff visibility service or Velocity tab bridge. Public player counts, samples, deaths, and advancements exclude these sessions. Staff tools use the EnthusiaStaff command namespace to prevent command collisions.

Explicit staff exit disables its vanish state for every rank and preserves the restored game mode. Delayed durable vanish reads cannot reapply Creative during restoration. Guild invite commands reject hidden and unavailable targets identically; GUI and provider integration require client acceptance.
