# Repository cleanup — coordinator status

**Tracked by [issue #426](https://github.com/wsg138/EnthusiaStaff/issues/426).**  
**Kickoff:** 2026-11-11, `main` at `2d0e425ed0b59c8ecd1a2485514b873263782390`; workstream start at `8d6ca75909a3568664ac543852a5ac0d94dda4b6`. This status is a dated coordinator summary, not a real-time GitHub count.

**Latest verified source snapshot:** 2026-11-15, `main` at [`ac6c323`](https://github.com/wsg138/EnthusiaStaff/commit/ac6c323ce5eda0ff2ad04705936a256dbd01659a). The PR states and release blockers below were checked against GitHub on that date; they may change after this snapshot. The live EnthusiaStaff 0.1.1 deployment is distinct from the newer, uninstalled source changes and candidate builds.

## December 1 checkpoint

- Main at [d3ec39f8](https://github.com/wsg138/EnthusiaStaff/commit/d3ec39f86d00eb03ae99df1be420f7b6a655d23e): #340 merged with historical runbook and commented optional StaffBot example, all applicable executed checks passed.
- #846 merged to isolated #826 integration branch at 4b1153cc1525c7134d729f317a5c0485585e0ce9 after hosted CI and CodeRabbit; closed superseded #837/#844 and completed assignment issues #827/#828. #826 remains draft, not deployed.
- #853 adds actual Velocity gate tests and disposable MariaDB rollback/replay/payload checks. Exact head fb896ac0 passes hosted aggregate, MariaDB and Codacy; independent review requested. No local Gradle pass claimed.
- #854 corrects two broken CI archive URLs to canonical PrismarineJS/mineflayer at the identical pinned commit f9e7db4447afda7838f08aa13430ec768738c178. Full proof jobs pending; no test pin or matrix removed.
- #848/#849/#850 all executed hosted checks passed on their exact heads; independent review outstanding.
- Deleted obsolete fix/production-deploy-discovery-complexity-2026-10-05 (fe48ba79, already reachable in main, no active PR dependency or branch workflow/deployment). Full current remote ancestry sweep identified only three unused ancestor refs, all artifact/production/integration lineage; held pending dependency review.
- Archived August 5 completion audit and early upgrade manifest with exact source blobs; updated active prompt/ledger and documentation links. No production access, migration or live configuration changes.

## November 30 checkpoint

- Main snapshot [`78c8746c`](https://github.com/wsg138/EnthusiaStaff/commit/78c8746ceb209a7ec79bf2853dc856c17cb86edb): #851 merged after the exact pinned Leaf runtime downloaded successfully, with SHA-256 verification and full compatibility matrix intact. CI-only; CodeRabbit was skipped, so the one-line change was manually reviewed.
- #848, #849 and #850 updated against the repaired main; exact new-head checks remain required.
- #846 previous head `c7e8725d` passed hosted checks; follow-up `f3170760` strengthens the non-verified confirmed-alt automatic-revocation/reactivation test. Local compilation timed out; hosted validation remains required. #826 remains draft/NO-GO; #843 runtime feature-flag acceptance is separate.
- Closed completed worker assignments #829-#834. Their audit findings, runtime blockers and implementation follow-ups remain tracked in #426, #835, #841, #842, #843, #826 and the original PRs.
- Retired two unused remote refs with exact-head checks: `ai/moderation-active-sanction-rule-id` at `0c043cebefcabb44ea29518c52fcb3ba9049b35f` and `fix/spectator-self-gamemode-authority` at `65f3dd92883ff50f9249ae1b9eaf1f5cd62654ea`. Both tips are ancestors of main; neither was an open PR head/base, had historical PR head matches or recorded branch deployment/workflow runs. Remote deletions verified; source commits remain reachable. Retain artifact, production and integration refs pending further review.
- Relocated ES-P10/P11 implementation reports to the [historical archive](../history/archive/early-implementation-reports/README.md), preserving exact Git blobs and updating both package references.
- Six exact duplicate backup website images were identified, but preserved because the site is subject to the cross-repository mirror policy. No deployment, policy activation, live data or runtime configuration changes.

## November 28 checkpoint — current work

- Current main snapshot: [`1f3e9407`](https://github.com/wsg138/EnthusiaStaff/commit/1f3e940749ce203126d1f6f5616a9427b834ea49); live installation not reverified. Documentation PR #836 is merged. 120 open PRs / 111 drafts in the November 28 GitHub listing; counts include stacked drafts and do not measure release readiness.
- Worker sprint [#835](https://github.com/wsg138/EnthusiaStaff/issues/835): W01 #839 and W03 #838 merged to the isolated #826 integration branch only. W02 combined test PR #844 passed hosted MariaDB, aggregate coverage, Codacy and CodeRabbit checks, but **requires policy rework**, not final merge.
- Owner decisions [#840](https://github.com/wsg138/EnthusiaStaff/issues/840) and [#843](https://github.com/wsg138/EnthusiaStaff/issues/843): verified linked accounts share active source punishments even after a child-only revocation; disabling automatic inheritance must still allow cleanup of unsupported existing sanctions. Revise #839/#844 code and assertions accordingly. Preserve unrelated/source-terminal protection, audit revisions and replay safety. Parent #826 remains DRAFT/NO-GO; no deployment.
- Historical #743's unique dated report is preserved in [the Folia archive](../history/archive/folia-admission-audit-2026-10-25/README.md); its scanner and seven tests are superseded by merged #809 (14 tests). #845 merged at `9cdc3798`, #743 closed as superseded after exact archive-blob verification; dependent branch #744 remains intact.

- Historical status-only #605 is preserved in [the offline Discord mute archive](../history/archive/offline-discord-mute-review-2026-10-14/README.md), including the original handoff/contract and all three coordination-file additions. Current implementation stays on #339 + RoseChat #22 and active issue #842, not the archived status branch. Closure pending archive merge.
- Owner-aligned [#846](https://github.com/wsg138/EnthusiaStaff/pull/846) now carries W02 tests plus the scoped verified-account reactivation fix on the #826 integration base. Exact-head CI, review, feature-flag wiring and UI/acceptance remain pending; no source merge to main.

## Completed and merged

- [#788](https://github.com/wsg138/EnthusiaStaff/pull/788) — approved six-workstream scope and frozen list of **142 open PRs**.
- [#789](https://github.com/wsg138/EnthusiaStaff/pull/789) — 7 source-controlled wiki pages; **exact-head Validate Wiki passed**. **Live wiki publication remains separate and is not confirmed.**
- [#790](https://github.com/wsg138/EnthusiaStaff/pull/790) — checked module graph, path-consumer migration plan, and external component/fork catalog.
- [#791](https://github.com/wsg138/EnthusiaStaff/pull/791) — source-linked project timeline, current spec authority guide and 289-path historic/active document catalog.
- [#792](https://github.com/wsg138/EnthusiaStaff/pull/792) — [W1 audit: 71 PRs #697+](W1-PR-AUDIT-NEWER-2026-11-11.md).
- [#793](https://github.com/wsg138/EnthusiaStaff/pull/793) — [W2 audit: 71 PRs #696 and below](W2-OLDER-PR-AUDIT-2026-11-11.md).
- [#794](https://github.com/wsg138/EnthusiaStaff/pull/794) — [W3 audit: 35 issues and 213 branch refs in its own snapshot](W3-ISSUES-AND-BRANCHES-2026-11-11.md). This count includes newly created worker branches; original kickoff had 208.
- [#795](https://github.com/wsg138/EnthusiaStaff/pull/795) — concise root README, role-based [documentation index](../README.md), and this coordinator status page; 103 internal links checked against merged sources.
- [#796](https://github.com/wsg138/EnthusiaStaff/pull/796) — preserved unique historical Velocitab handoffs from old #517 under [the historical archive](../history/archive/velocitab-cache-2026-10-11/) before closing the superseded PR.
- [#798](https://github.com/wsg138/EnthusiaStaff/pull/798) — Folia-safe sanction-change replies; three head workflows passed, source merged but no live release or JAR deployment.
- [#799](https://github.com/wsg138/EnthusiaStaff/pull/799) — preserved Policy v2 OTHER-remedy design proposal from retired #467 without activating Policy v2.
- [#801](https://github.com/wsg138/EnthusiaStaff/pull/801) — Staff session read-only console inspector, rankless-handoff tests, and vanish-restoration guard; final-head Coverage/MariaDB, protocol and Sentinel workflows passed. Runtime TEST/production acceptance still unverified.
- [#802](https://github.com/wsg138/EnthusiaStaff/pull/802) — classified five PR #53 historical handoffs and indexed their provenance; 289-path baseline now has 124 `UNKNOWN` files.
- [#803](https://github.com/wsg138/EnthusiaStaff/pull/803) — preserved byte-identical 445-line MARKET-02 PR #647 handoff and original registry/status provenance in the [Staff recovery historical archive](../history/archive/staff-recovery-market02-2026-10-20/).
- [#800](https://github.com/wsg138/EnthusiaStaff/pull/800) — owner-thread punishment effect and exact-target UUID safety; final-head Coverage/MariaDB, protocol and Sentinel passed with zero Codacy issues.
- [#805](https://github.com/wsg138/EnthusiaStaff/pull/805) — isolated fail-closed ban-evasion migration utility, 18 offline fixture tests, post-replacement uncertainty and backup durability safeguards; **not executed on production**.
- [#806](https://github.com/wsg138/EnthusiaStaff/pull/806) — Staff alert and InteractiveChat owner-thread checks/fanout, preserving recipient rank and authorization tests; all final-head CI passed.
- [#807](https://github.com/wsg138/EnthusiaStaff/pull/807) — RoseChat inbound global-region scheduler and queue-retry tests; no Folia opt-in.
- [#808](https://github.com/wsg138/EnthusiaStaff/pull/808) — archived byte-identical historic guided-punishment release-gate ledger from #761 with current-status warning in [the archive](../history/archive/punishment-release-gates-2026-10-30/).
- [#809](https://github.com/wsg138/EnthusiaStaff/pull/809) — fail-closed Folia source admission audit: 14 Python tests, dynamic Paper JAR selection, no release admission, all CI/Codacy gates passed.
- [#810](https://github.com/wsg138/EnthusiaStaff/pull/810) — two remaining punishment command legacy scheduler reply paths routed through the existing sender entity/global dispatcher; all CI/Codacy passed.
- [#811](https://github.com/wsg138/EnthusiaStaff/pull/811) — corrected the earlier coordinator status to reflect #800–#810 merges and historical closures.
- [#812](https://github.com/wsg138/EnthusiaStaff/pull/812) — BLOCKED-by-default 39-row Java/Bedrock GUI evidence manifest and offline verifier; 20 synthetic Python tests passed.
- [#813](https://github.com/wsg138/EnthusiaStaff/pull/813) — disposable localhost Paper Java-protocol smoke for `/punish` picker and off-duty denial; CI/MariaDB/Codacy passed.
- [#815](https://github.com/wsg138/EnthusiaStaff/pull/815) — safe 49/CLOCK Refresh and 51/BARRIER Close protocol proof, with delayed-click active-window race safeguard; exact-head CI and review passed.
- [#816](https://github.com/wsg138/EnthusiaStaff/pull/816) — one disposable target PLAYER_HEAD click, owner hierarchy via isolated LuckPerms, category screen and exact/ordered Paper–Mineflayer evidence validation. **24/24** Python verifier tests and final-head Paper smoke, Coverage/MariaDB, Sentinel and Codacy zero issues passed; this is **not** actual human Java/Bedrock acceptance.

### November 13–15 continuation (post-#816)

- [#817](https://github.com/wsg138/EnthusiaStaff/pull/817) — documentation-only status reconciliation for #811–#816 and historic protocol-QA closures; merged as `6f63b3f5`. No runtime acceptance or deployment.
- [#818](https://github.com/wsg138/EnthusiaStaff/pull/818) — exact-UUID/revision sanction selector regression: revoking one warning leaves its sibling active; standalone MariaDB and full hosted CI succeeded. Test-only; merged as `ee0a592b`.
- [#819](https://github.com/wsg138/EnthusiaStaff/pull/819) — Staff Mode rank reconciliation uses per-attempt tickets to fence stale quit/rejoin callbacks and isolate scheduling failures; local Paper and exact-head hosted CI, Codacy, CodeRabbit succeeded. Merged as `371e406c`; no Folia opt-in.
- [#820](https://github.com/wsg138/EnthusiaStaff/pull/820) — `/client` target-owner capture and sender-owner reauthorization/response; retains six regression cases. Exact-head CI and review passed; merged as `8e113795`. Stronger whole-command behavioral acceptance remains follow-up rather than claimed complete.
- [#821](https://github.com/wsg138/EnthusiaStaff/pull/821) — delayed `/staffwho` delivery rechecks viewer permission and current vanish visibility on the owning player thread; CI and CodeRabbit passed. Merged as `a14fb199`.
- [#822](https://github.com/wsg138/EnthusiaStaff/pull/822) — AI-review alerts and delayed `/aireview list` responses now recheck permission/duty on the player-owned scheduler. Exact-head Coverage/MariaDB, protocol-state, Sentinel, Codacy and CodeRabbit passed; merged as `e115870f`. A non-blocking execution-level test-quality suggestion remains recorded on #822.
- [#823](https://github.com/wsg138/EnthusiaStaff/pull/823) — documentation-only reconciliation through #822 and historic #748–#752 dispositions; merged as `4b61b027`. No new runtime behavior.
- [#824](https://github.com/wsg138/EnthusiaStaff/pull/824) — production-used AI-review authorization predicates and deferred-delivery tests for revoked duty/permission and disconnect; local Paper build and exact-head hosted Coverage/MariaDB, protocol, Sentinel, Codacy and CodeRabbit passed. Merged as `ac6c323c`; the change is **source/test only, not deployed**.

### November 15 unmerged integration candidates

| PR | GitHub state at snapshot | Scope and outstanding gate |
| --- | --- | --- |
| [#825](https://github.com/wsg138/EnthusiaStaff/pull/825) | **OPEN DRAFT**, stacked on unmerged [#486](https://github.com/wsg138/EnthusiaStaff/pull/486), **not on `main`** | Revision-qualified outbox keys fix a reproduced second-unlink idempotency collision. Focused disposable MariaDB regression passed; broad standalone suite was not certified. This branch is historical integration input, not release approval. |
| [#826](https://github.com/wsg138/EnthusiaStaff/pull/826) | **OPEN DRAFT / NO-GO**, targets `main`; head `75fe8c94` | Consolidates #486/#825 for reviewed fresh-main integration. Initial exact-head hosted functional checks passed, but Codacy reported **four new medium findings** and independent review found a **merge-blocking manual-revocation reactivation risk** from ordering events by timestamps/random UUIDs across clocks. Requires [#827 source fix](https://github.com/wsg138/EnthusiaStaff/issues/827), [#828 MariaDB RED/GREEN regression](https://github.com/wsg138/EnthusiaStaff/issues/828), [#829 issuance/Codacy follow-up](https://github.com/wsg138/EnthusiaStaff/issues/829), full exact-head revalidation and independent review. |

The eight-worker [dispatch #835](https://github.com/wsg138/EnthusiaStaff/issues/835) tracks these repairs and independent audits. An already-green earlier head does not authorize merging revised code; release still requires real client/staging checks, policy/data decisions and owner-approved rollback. No verified production deployment of #817–#826 changes is recorded.

The completed merges above are source-level and test evidence only. They neither install a Paper/Velocity plugin JAR nor approve real Java/Bedrock acceptance, guided punishments, migration or Folia admission.

The six original worker deliverables are **fully reported and reviewable on `main`**. Audits are provisional evidence records, not blanket permission for deletion or merging.

### Evidence-backed closures

| Original PR | Merged replacement | Decision |
| --- | --- | --- |
| [#630](https://github.com/wsg138/EnthusiaStaff/pull/630) | [#779](https://github.com/wsg138/EnthusiaStaff/pull/779) | Closed as superseded; cursor/follow/spectate source and tests retained |
| [#548](https://github.com/wsg138/EnthusiaStaff/pull/548) | [#782](https://github.com/wsg138/EnthusiaStaff/pull/782) | Closed as superseded; [performance issue #545](https://github.com/wsg138/EnthusiaStaff/issues/545) still needs real runtime acceptance |
| [#573](https://github.com/wsg138/EnthusiaStaff/pull/573) | [#785](https://github.com/wsg138/EnthusiaStaff/pull/785) | Closed as superseded; [audit issue #488](https://github.com/wsg138/EnthusiaStaff/issues/488) still needs end-to-end acceptance |
| [#517](https://github.com/wsg138/EnthusiaStaff/pull/517) | [#781](https://github.com/wsg138/EnthusiaStaff/pull/781) + archive [#796](https://github.com/wsg138/EnthusiaStaff/pull/796) | Closed after mainline source/test parity review and preservation of unique historical notes |
| [#762](https://github.com/wsg138/EnthusiaStaff/pull/762) | [#780](https://github.com/wsg138/EnthusiaStaff/pull/780) | Closed after full unified diffs matched byte-for-byte and current `main` has both resulting file blobs; dependent #763 base branch kept |
| [#467](https://github.com/wsg138/EnthusiaStaff/pull/467) | historical design preserved via [#799](https://github.com/wsg138/EnthusiaStaff/pull/799) | Closed without activating policy or provider operations |
| [#479](https://github.com/wsg138/EnthusiaStaff/pull/479) | equivalent current-main CRLF test helper | Closed after four-file content comparison; branch preserved |
| [#480](https://github.com/wsg138/EnthusiaStaff/pull/480) | [#798](https://github.com/wsg138/EnthusiaStaff/pull/798) | Closed as semantically superseded; dependent #481 base branch retained |
| [#777](https://github.com/wsg138/EnthusiaStaff/pull/777) | [#801](https://github.com/wsg138/EnthusiaStaff/pull/801) | GitHub closed alongside #801 merge; all 16 original inspector changed-file additions accounted for and final-head tests passed |
| [#647](https://github.com/wsg138/EnthusiaStaff/pull/647) | [#778](https://github.com/wsg138/EnthusiaStaff/pull/778), [#787](https://github.com/wsg138/EnthusiaStaff/pull/787), [#801](https://github.com/wsg138/EnthusiaStaff/pull/801) + archive [#803](https://github.com/wsg138/EnthusiaStaff/pull/803) | Closed after source/test lineage reconciliation and unique historical handoff preservation; original branch retained |
| [#753](https://github.com/wsg138/EnthusiaStaff/pull/753), [#763](https://github.com/wsg138/EnthusiaStaff/pull/763) | [#800](https://github.com/wsg138/EnthusiaStaff/pull/800) | Closed after source/test parity; old head branches retained for stacked descendants |
| [#764](https://github.com/wsg138/EnthusiaStaff/pull/764) | [#805](https://github.com/wsg138/EnthusiaStaff/pull/805) | Closed; 15 original offline tests retained, three additional safeguards added; no live migration |
| [#754](https://github.com/wsg138/EnthusiaStaff/pull/754) | [#806](https://github.com/wsg138/EnthusiaStaff/pull/806) | Closed after four-file source reconciliation; original owner-thread tests retained and expanded |
| [#761](https://github.com/wsg138/EnthusiaStaff/pull/761) | [#808](https://github.com/wsg138/EnthusiaStaff/pull/808) | Closed after byte-identical historical document archive and NO-GO guide |
| [#768](https://github.com/wsg138/EnthusiaStaff/pull/768) | [#807](https://github.com/wsg138/EnthusiaStaff/pull/807), [#809](https://github.com/wsg138/EnthusiaStaff/pull/809) | Closed after RoseChat source/tests and exact workflow parity; branch retained |
| [#769](https://github.com/wsg138/EnthusiaStaff/pull/769) | [#809](https://github.com/wsg138/EnthusiaStaff/pull/809) | Closed; original 11 Python tests plus 3, scanner and Folia NO-GO design preserved; branch retained for #770 |
| [#770](https://github.com/wsg138/EnthusiaStaff/pull/770) | [#812](https://github.com/wsg138/EnthusiaStaff/pull/812) | Closed; five of six files byte-identical, guide clearly marks older shared-TEST observations as historical; branch retained for old #771 |
| [#771](https://github.com/wsg138/EnthusiaStaff/pull/771) | [#813](https://github.com/wsg138/EnthusiaStaff/pull/813) | Closed; five of six files byte-identical, refactored test helper retains timing and evidence markers; branch retained for old #772 |
| [#772](https://github.com/wsg138/EnthusiaStaff/pull/772), [#814](https://github.com/wsg138/EnthusiaStaff/pull/814) | [#815](https://github.com/wsg138/EnthusiaStaff/pull/815) | Both closed; safe Refresh/Close smoke and current-window guard retained, old branches preserved |
| [#773](https://github.com/wsg138/EnthusiaStaff/pull/773) | [#816](https://github.com/wsg138/EnthusiaStaff/pull/816) | Closed; historical workflow byte-identical, all 13 original verifier tests and 11 new negative cases; old branch preserved |
| [#748](https://github.com/wsg138/EnthusiaStaff/pull/748) | [#819](https://github.com/wsg138/EnthusiaStaff/pull/819) | Closed; same three changed paths, five original ticket regression tests preserved, stale callback protection on main. Head branch retained for historical #749 |
| [#749](https://github.com/wsg138/EnthusiaStaff/pull/749) | existing mainline alert fanout / [#806](https://github.com/wsg138/EnthusiaStaff/pull/806) | Closed; all five original paths reconciled, mainline additionally reports rejected owner scheduler; branch retained for historical #750 |
| [#750](https://github.com/wsg138/EnthusiaStaff/pull/750) | [#820](https://github.com/wsg138/EnthusiaStaff/pull/820) | Closed; two production file blobs byte-identical, all six original tests retained, branch kept for historical #751 |
| [#751](https://github.com/wsg138/EnthusiaStaff/pull/751) | [#821](https://github.com/wsg138/EnthusiaStaff/pull/821) | Closed; three changed files byte-identical, fourth test retains all four original cases, branch kept for historical #752 |
| [#752](https://github.com/wsg138/EnthusiaStaff/pull/752) | [#822](https://github.com/wsg138/EnthusiaStaff/pull/822) | Closed; three production blobs byte-identical, all five original test methods retained, branch preserved for historical #753–#754 lineage |

Original PR branches have **not** been deleted. The PR closure comments explain the evidence. These dispositions close PR conversations, **not** unreviewed issue acceptance or dependent branch history.

## Important unmerged / blocked work

- **Recovery and read-only diagnostics:** #647 and #777 are closed as superseded/archived. Merged [#801](https://github.com/wsg138/EnthusiaStaff/pull/801) now carries the console-only inspector, missing-vanish restoration guard and rankless-handoff regression tests on current `main`, without overwriting #787 recovery leases. Source CI passed; real client TEST/BUILD and production acceptance have not occurred. Historical [MARKET-02 handoff](../history/archive/staff-recovery-market02-2026-10-20/README.md) is archived.
- **Velocitab:** #517 is closed. The functional changes are on `main` via [#781](https://github.com/wsg138/EnthusiaStaff/pull/781), and unique historical handoffs were retained by [#796](https://github.com/wsg138/EnthusiaStaff/pull/796). No Velocity runtime or deployment acceptance is implied.
- **Policy drift:** #762 was closed after its original two-file change matched merged [#780](https://github.com/wsg138/EnthusiaStaff/pull/780). Historical #763 and #764 PR conversations are now also closed after independently merged #800/#805, but old stacked branches remain retained for #765 and its lineage. Do not delete/rebase these refs without checking external users and rollback/deployment references.
- **Offline mute and unlink:** [#339](https://github.com/wsg138/EnthusiaStaff/pull/339) is still an open draft dependent on external [RoseChat #22](https://github.com/wsg138/Enthusia-RoseChat/pull/22). Historical [#486](https://github.com/wsg138/EnthusiaStaff/pull/486) is open/unmerged; its stacked correction #825 and fresh-main consolidation #826 are **not merged**, and #826 has the P0 manual-revocation blocker described above. No live Discord unlink/relink or derived-sanction migration is approved by the test evidence.
- **Punishment stack:** The bounded owner-thread / exact UUID fix [#800](https://github.com/wsg138/EnthusiaStaff/pull/800) and fail-closed **offline** migration tool [#805](https://github.com/wsg138/EnthusiaStaff/pull/805) are merged; their Codacy findings are resolved and CI passed. The actual customized `evasion.ban` policy was **not migrated or loaded**. Broad [#765](https://github.com/wsg138/EnthusiaStaff/pull/765), guided GUI, real Java/Bedrock acceptance, severity approvals, source conflicts and runtime/rollback gates remain unverified. Do not merge the stack or apply migration as a shortcut.
- **Punishment GUI QA:** [#812](https://github.com/wsg138/EnthusiaStaff/pull/812) provides a fail-closed **evidence-record format**, and [#813](https://github.com/wsg138/EnthusiaStaff/pull/813), [#815](https://github.com/wsg138/EnthusiaStaff/pull/815), [#816](https://github.com/wsg138/EnthusiaStaff/pull/816) now have passing automated **disposable Paper Java protocol** tests through the target category overview. **None** proves the 39 human Java/Bedrock A01–A20 acceptance cases, real Geyser/Bedrock client interaction, policy migration, or an approved deployment. A local Windows build from merged `main` commit `87cffe7` produced Paper and Velocity `0.1.1` candidate JARs, but no server installation/real-client acceptance is authorized by that build alone.
- **Folia admission:** [#806](https://github.com/wsg138/EnthusiaStaff/pull/806), [#807](https://github.com/wsg138/EnthusiaStaff/pull/807) and [#810](https://github.com/wsg138/EnthusiaStaff/pull/810) corrected specific global/legacy scheduler paths. The [#809](https://github.com/wsg138/EnthusiaStaff/pull/809) static audit remains **NO-GO**. After the command fixes, two significant source blockers remain: `StaffModeManager.onQuit` synchronously restoring temporary Staff Mode state while a player disconnects and `StaffStateCodec.restore` using a synchronous teleport. They require a dedicated pre-exit/async rejoin recovery design and isolated real-client acceptance before any Folia opt-in. Old #768/#769 branches remain intact because #770 depends on them.
- **Branches:** W3 recorded 65 distinct non-open-PR branches with unmerged commits; only six branches had `ahead_by=0` and were *conditional candidates*, not approved deletions.
- **Documentation:** 124 original scoped paths remain `UNKNOWN` following W8's five-file classification. Historical records and active agent files remain preserved; original branch/handoff sources have not been mass-deleted.
- **External source:** Site, Currency and Commend aggregate copies differ from standalone repository heads; links-only replacement and source relocation need an explicit policy change and consumer/rights review. RoseChat mirror redistribution has a separate license restriction.

## Next coordinated phases

1. **Navigation and status:** keep root README concise, link this index and the [documentation guide](../README.md). Reconcile the old operational manifests only with a tested consumer migration.
2. **PR disposition and release gates:** continue per-PR mainline equivalence and dependency reviews; prioritize #826's #827/#828 P0 source/regression work, #829 static-analysis/test follow-up, and independent [#834 data/release audit](https://github.com/wsg138/EnthusiaStaff/issues/834). Keep #481 exact-sanction GUI, #765 guided punishment integration, #339 external RoseChat acceptance and historical #486/#825 on distinct unmerged tracks. The #770–#773 historical *protocol QA* lineage is closed as superseded; original branches remain protected for references and rollback.
3. **Archive:** classify the remaining 124 `UNKNOWN` baseline paths in small reviewed batches; retain originals and preserve CI/tooling references, using source-linked historical archive indexes rather than wholesale deletion.
4. **Repo layout:** adopt the [staged module plan](MODULE-RELOCATION-PLAN.md) only with exact Gradle, CI, package, server deployment name, external repo and rollback tests. Do not touch running Paper 0.1.1.
5. **Wiki:** keep the source-controlled wiki current; protected live publication is a distinct operation and must be verified.

**Safety:** No mass PR closures, branch deletion, source module movement, provider mirror removal, production data, Cloudflare, LuckPerms, SFTP or live server changes have been approved by these audits.
