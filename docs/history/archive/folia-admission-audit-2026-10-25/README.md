# Historical Folia admission audit — October 25, 2026

**Historical evidence only; Folia remains NO-GO.** The original [audit](punishment-folia-admission-20261025.md) is preserved using its exact Git blob `cd3cbfd40216ec5fb0a926d1baaf3c2f2fd85879` from [PR #743](https://github.com/wsg138/EnthusiaStaff/pull/743), head `07b02cede773a79faa63e1b676f0781fb1a22ddf`. Its old source locations, artifact assumptions, and readiness statements are dated evidence, not current release instructions.

## Current replacement as of November 28, 2026

- [PR #809](https://github.com/wsg138/EnthusiaStaff/pull/809) integrated the expanded [scanner](../../../../scripts/qa/paper_folia_admission.py) and [regression suite](../../../../scripts/qa/test_paper_folia_admission.py), plus a CI preflight workflow. At main `1f3e940749ce203126d1f6f5616a9427b834ea49`, all four resulting #809 file blobs match exactly.
- The seven original test methods remain in the 14-method mainline suite. The scanner still reads exactly one packaged plugin.yml, fails closed on invalid/duplicate flags, detects legacy scheduler calls and synchronous staff restoration, and never claims runtime readiness. Mainline additionally discovers the runtime JAR dynamically and detects synchronous/asynchronous quit-event teleport, including renamed event parameters.
- [Current design gates](../../../qa/folia-staff-state-restore-design-gates-20261030.md) describe the unresolved quit/teleport lifecycle. The RoseChat scheduling change is on main via #807; its actual runtime compatibility is not established.
- This archive preserves the third #743 changed path. Original branches remain intact, including for #744 which uses #743's head branch as its base. Closing an old PR after archive merge does not authorize deleting its branch, enabling Folia, or deploying anything.
