# DiscordSRV migration-period plan (October 6, 2026)

This is historical evidence from [PR #340](https://github.com/wsg138/EnthusiaStaff/pull/340), not an executable deployment plan. Do not use its commands, example values or status claims as current authorization. The [original runbook](ORIGINAL-RUNBOOK.md) is preserved byte-for-byte from commit [7dac7728](https://github.com/wsg138/EnthusiaStaff/commit/7dac77284d2c7887a94e5d8feb841e2d2bc426f3). The original environment-example changes remain available in that commit.

Use the later [retirement preflight](../../../discordsrv-retirement-owner-preflight-20261014.md), [role sync contract](../../../discord-role-sync.md), [console bridge security](../../../discord-console-bridge-security-20261015.md), [StaffBot runtime](../../../discord-staff-bot-runtime.md), and open [retirement issue #264](https://github.com/wsg138/EnthusiaStaff/issues/264) for subsequent decisions and acceptance requirements. Verify against current merged source and installed artifacts before any separately authorized deployment.

The reconciled [placeholder-only runtime example](../../../../staff-bot/runtime.env.example) retains commented optional settings, including the now-required command bridge channel ID. Optional settings remain inactive in the example.
