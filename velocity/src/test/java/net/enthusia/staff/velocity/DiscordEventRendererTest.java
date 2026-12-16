package net.enthusia.staff.velocity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import net.enthusia.staff.domain.discord.DiscordOutboxMessage;
import net.enthusia.staff.domain.player.PlayerIdentity;
import net.enthusia.staff.domain.player.PlayerPlatform;
import org.junit.jupiter.api.Test;

final class DiscordEventRendererTest {
    private static final String TARGET_ID_JSON_PREFIX = "{\"targetId\":\"";
    private static final String JSON_STRING_OBJECT_END = "\"}";
    private static final String JAVA_PLAYER_ID = "8667ba71-b85a-4004-af54-457a9734eed7";
    private static final String REPORTS = "reports";
    private static final String PUNISHMENTS = "punishments";
    private static final String ALERTS = "alerts";
    private static final String STAFF_LOGS = "logs-staffmode";
    private static final String REPORT_CREATED = "REPORT_CREATED";

    private final DiscordEventRenderer renderer = new DiscordEventRenderer();

    @Test
    void reportRenderingUsesReadableNamesWithoutLeakingInternalIdsOrEvidence() {
        String rendered = renderer.render(message(REPORTS, REPORT_CREATED,
                "{\"reportId\":\"r-1\",\"reporterId\":\"private-reporter\","
                        + "\"targetId\":\"target-1\",\"targetName\":\"Steve\","
                        + "\"reporterName\":\"Alex\",\"reasonId\":\"combat.cheating\","
                        + "\"serverId\":\"SMP\",\"description\":\"secret evidence\","
                        + "\"targetClientEvidence\":{\"client\":\"sensitive\"}}"));
        assertTrue(rendered.contains(REPORT_CREATED));
        assertTrue(rendered.contains("reportId=r-1"));
        assertTrue(rendered.contains("targetName=Steve"));
        assertTrue(rendered.contains("reporterName=Alex"));
        assertTrue(rendered.contains("reason=Combat Cheating"));
        assertTrue(rendered.contains("serverId=SMP"));
        assertFalse(rendered.contains("targetId="));
        assertFalse(rendered.contains("reporterId="));
        assertFalse(rendered.contains("private-reporter"));
        assertFalse(rendered.contains("secret evidence"));
        assertFalse(rendered.contains("sensitive"));
    }

    @Test
    void reportCardsResolveLegacyNamesAndIncludeOnlyTheSupportedPlayerAvatar() {
        UUID target = UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7");
        UUID reporter = UUID.fromString("95f5036b-623a-4000-91bd-e4e134a330d1");
        UUID actor = UUID.fromString("9e43008e-e8bd-4516-8400-91d7247abccd");
        DiscordEventRenderer resolved = new DiscordEventRenderer(key -> {
            if (key.equals(target.toString())) {
                return Optional.of(identity(target, "CurrentTarget", PlayerPlatform.JAVA));
            }
            if (key.equals(reporter.toString())) {
                return Optional.of(identity(reporter, "Reporter", PlayerPlatform.BEDROCK));
            }
            return key.equals(actor.toString())
                    ? Optional.of(identity(actor, "Moderator", PlayerPlatform.JAVA)) : Optional.empty();
        });
        String payload = TARGET_ID_JSON_PREFIX + target + "\",\"targetName\":\"" + target
                + "\",\"reporterId\":\"" + reporter + "\",\"reasonId\":\"reputation.false\"}";
        String created = resolved.render(message(REPORTS, REPORT_CREATED, payload));
        assertTrue(created.contains("targetName=CurrentTarget"));
        assertTrue(created.contains("reporterName=Reporter"));
        assertTrue(created.contains("reason=False or unjustified reputation"));
        assertTrue(created.contains("avatarId=8667ba71b85a4004af54457a9734eed7"));
        assertTrue(created.contains("when=2026-08-10T00:00:00Z"));
        assertFalse(created.contains(target.toString()));
        assertFalse(created.contains(reporter.toString()));

        String updated = resolved.render(message(REPORTS, "REPORT_CLOSED",
                TARGET_ID_JSON_PREFIX + reporter + "\",\"targetName\":\"RecordedTarget\",\"actorId\":\""
                        + actor + "\",\"state\":\"CLOSED\",\"note\":\"private note\"}"));
        assertTrue(updated.contains("targetName=RecordedTarget"));
        assertTrue(updated.contains("actor=Moderator"));
        assertFalse(updated.contains(actor.toString()));
        assertFalse(updated.contains("avatarId="));
        assertFalse(updated.contains("private note"));
    }

    @Test
    void staffActionEventsExposeStableCorrelationIdOnlyToPrivateStaffLogs() {
        String eventId = "41dfab4a-31a0-442b-8ae9-483140b1a960";
        String payload = "{\"eventId\":\"" + eventId + "\",\"action\":\"staff-mode-exited\","
                + "\"detail\":\"session=test-session path=local-session reason=manual\","
                + "\"token\":\"never-render-this\",\"reasonId\":\"safe-reason\"}";
        String privateLog = renderer.render(message(STAFF_LOGS, "STAFF_ACTION", payload));
        assertTrue(privateLog.contains("eventId=" + eventId));
        assertTrue(privateLog.contains("action=staff-mode-exited"));
        assertFalse(privateLog.contains("never-render-this"));
        assertFalse(privateLog.contains("token="));
        assertFalse(renderer.render(message(REPORTS, REPORT_CREATED, payload)).contains(eventId));
        assertFalse(renderer.render(message(ALERTS, "ALERT_CREATED", payload)).contains(eventId));
        assertFalse(renderer.render(message(PUNISHMENTS, "PUNISHMENT_CREATED", payload)).contains(eventId));
    }

    @Test
    void punishmentWebhookWithholdsPrivateExplanationAndTechnicalIds() {
        String rendered = renderer.render(message(
                PUNISHMENTS,
                "PUNISHMENT_CREATED",
                "{\"caseId\":\"case-privacy\",\"targetId\":\"target-1\","
                        + "\"reasonId\":\"griefing\",\"publicReason\":\"Damaging builds\","
                        + "\"sanctionDetails\":[\"BAN (7 days)\"],"
                        + "\"internalExplanation\":\"Private investigation notes: home IP and evidence\","
                        + "\"investigationNotes\":\"should-never-render\"}"
        ));

        assertTrue(rendered.contains("player=Unknown player"));
        assertTrue(rendered.contains("reason=Damaging builds"));
        assertTrue(rendered.contains("outcome=Ban (7 days)"));
        assertFalse(rendered.contains("case-privacy"));
        assertFalse(rendered.contains("target-1"));
        assertFalse(rendered.contains("reasonId="));
        assertFalse(rendered.contains("Private investigation notes"));
        assertFalse(rendered.contains("home IP"));
        assertFalse(rendered.contains("internalExplanation"));
        assertFalse(rendered.contains("should-never-render"));
    }

    @Test
    void punishmentIdentifiesAnUnresolvedStaffActorWhenRankIsPresent() {
        String actorId = JAVA_PLAYER_ID;
        String rendered = renderer.render(message(PUNISHMENTS, "PUNISHMENT_CREATED",
                "{\"actorName\":\"" + actorId + "\",\"actorRank\":\"ADMIN\"}"));
        assertTrue(rendered.contains("actor=Unknown player (Admin)"));
        assertFalse(rendered.contains(actorId));
    }

    @Test
    void submittedRequestUsesTheRecordedRequesterOrResolvesLegacyRows() {
        UUID requester = UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7");
        DiscordEventRenderer resolved = new DiscordEventRenderer(key -> key.equals(requester.toString())
                ? Optional.of(identity(requester, "RenamedHelper", PlayerPlatform.JAVA)) : Optional.empty());
        String event = "PUNISHMENT_REQUEST_SUBMITTED";
        String legacy = "{\"requesterId\":\"" + requester + "\"}";
        String current = "{\"requesterId\":\"" + requester
                + "\",\"requesterName\":\"OriginalHelper\",\"requesterRank\":\"HELPER\"}";

        assertTrue(resolved.render(message(PUNISHMENTS, event, legacy)).contains("actor=RenamedHelper"));
        assertTrue(resolved.render(message(PUNISHMENTS, event, current)).contains("actor=OriginalHelper (Helper)"));
        assertTrue(renderer.render(message(PUNISHMENTS, event, legacy)).contains("actor=Unknown player"));
        assertFalse(resolved.render(message(PUNISHMENTS, event, current)).contains(requester.toString()));
    }

    @Test
    void punishmentArraysAreBoundedAndNestedValuesAreWithheld() {
        String rendered = renderer.render(message(
                PUNISHMENTS,
                "PUNISHMENT_CREATED",
                "{\"caseId\":\"case-1\",\"sanctionDetails\":[\"WARNING\",\"KICK\",\"MUTE\",\"BAN\",\"FREEZE\","
                        + "\"VOICE_MUTE\",\"PUBLIC_MUTE\",\"NETWORK_BAN\",\"NINTH\"],\"reasonId\":{\"raw\":\"secret\"}}"
        ));

        assertTrue(rendered.contains("outcome=Warning, kick, mute, ban, freeze, voice mute, public mute, network ban"));
        assertFalse(rendered.contains("ninth"));
        assertFalse(rendered.contains("case-1"));
        assertFalse(rendered.contains("secret"));
    }

    @Test
    void requestRendersDirectoryNameAndReadableReasonFromLegacyPayload() {
        UUID id = UUID.fromString(JAVA_PLAYER_ID);
        DiscordEventRenderer resolved = new DiscordEventRenderer(key -> key.equals(id.toString())
                ? Optional.of(identity(id, "Alex", PlayerPlatform.JAVA))
                : Optional.empty());
        String payload = TARGET_ID_JSON_PREFIX + id + "\",\"reasonId\":\"identity.inappropriate-profile\","
                + "\"requestId\":\"private-request\",\"actorName\":\"Moderator\",\"actorRank\":\"ADMIN\"}";

        String rendered = resolved.render(message(PUNISHMENTS, "PUNISHMENT_REQUEST_EXPIRED", payload));

        assertTrue(rendered.contains("player=Alex"));
        assertTrue(rendered.contains("reason=Inappropriate Profile"));
        assertTrue(rendered.contains("actor=Moderator (Admin)"));
        assertTrue(rendered.contains("avatarId=8667ba71b85a4004af54457a9734eed7"));
        assertFalse(rendered.contains("private-request"));
        assertFalse(rendered.contains(id.toString()));
    }

    @Test
    void unavailableOrNonJavaProfilesStillRenderWithoutGuessedAvatars() {
        UUID id = UUID.fromString(JAVA_PLAYER_ID);
        String payload = "{\"subjectId\":\"" + id + "\",\"publicReason\":\"Readable policy label\"}";
        DiscordOutboxMessage event = message(PUNISHMENTS, "SANCTION_CHANGED", payload);
        DiscordEventRenderer bedrock = new DiscordEventRenderer(
                ignored -> Optional.of(identity(id, ".BedrockPlayer", PlayerPlatform.BEDROCK))
        );
        DiscordEventRenderer unavailable = new DiscordEventRenderer(ignored -> {
            throw new IllegalStateException("directory unavailable");
        });

        String resolved = bedrock.render(event);
        assertTrue(resolved.contains("player=.BedrockPlayer"));
        assertTrue(resolved.contains("reason=Readable policy label"));
        assertFalse(resolved.contains("avatarId="));
        assertTrue(unavailable.render(event).contains("player=Unknown player"));
    }

    private static PlayerIdentity identity(UUID id, String name, PlayerPlatform platform) {
        return new PlayerIdentity(id, Optional.of(name), platform, Instant.EPOCH, Instant.EPOCH);
    }

    @Test
    void punishmentChannelNeverRevealsPrivateAltRelationshipMetadata() {
        String payload = "{\"caseId\":\"case-1\",\"targetId\":\"target\","
                + "\"sourcePlayerId\":\"private-source\",\"sourceSanctionId\":\"private-sanction\","
                + "\"relationshipState\":\"CONFIRMED_ALT\"}";
        String punishment = renderer.render(message(PUNISHMENTS, "SANCTION_INHERITED", payload));
        assertFalse(punishment.contains("case-1"));
        assertFalse(punishment.contains("private-source"));
        assertFalse(punishment.contains("private-sanction"));
        assertFalse(punishment.contains("relationshipState"));
        String alert = renderer.render(message(ALERTS, "ALT_EVASION_REVIEW", payload));
        assertTrue(alert.contains("sourcePlayerName=Unknown player"));
        assertFalse(alert.contains("private-source"));
        assertTrue(alert.contains("relationshipState=CONFIRMED_ALT"));
    }

    @Test
    void freezeEventsRenderUnderPunishmentsWithReason() {
        String rendered = renderer.render(message(
                PUNISHMENTS,
                "PLAYER_FROZEN",
                "{\"targetId\":\"target\",\"reason\":\"line1\\nline2 `code`\"}"
        ));

        assertTrue(rendered.contains("reason=line1 line2 'code'"));
        assertFalse(rendered.contains("`"));
    }

    @Test
    void alertAndStaffLogShowNamesWithoutPlayerIdentifiers() {
        UUID id = UUID.fromString(JAVA_PLAYER_ID);
        DiscordEventRenderer resolved = new DiscordEventRenderer(key -> Optional.of(
                identity(id, "Alex", PlayerPlatform.JAVA)));
        String payload = TARGET_ID_JSON_PREFIX + id + "\",\"staffId\":\"" + id + "\","
                + "\"actorId\":\"" + id + JSON_STRING_OBJECT_END;

        for (String destination : new String[]{ALERTS, STAFF_LOGS}) {
            String rendered = resolved.render(message(destination, "ALT_EVASION_REVIEW", payload));
            assertTrue(rendered.contains("targetName=Alex"));
            assertFalse(rendered.contains(id.toString()));
        }
    }

    @Test
    void altReviewAlertShowsEvidenceCategoryWithoutRawNetworkAddress() {
        String rendered = renderer.render(message(
                ALERTS, "ALT_EVASION_REVIEW",
                "{\"targetId\":\"joining\",\"relatedPlayerId\":\"sanctioned\","
                        + "\"sanctionType\":\"BAN\",\"relationshipState\":\"SAME_NETWORK\","
                        + "\"confidencePolicyGrade\":0.25,\"trigger\":\"JOIN\","
                        + "\"rawIp\":\"private-address\",\"caseId\":\"case-7\"}"
        ));
        assertTrue(rendered.contains("relatedPlayerName=Unknown player"));
        assertFalse(rendered.contains("relatedPlayerId="));
        assertTrue(rendered.contains("trigger=JOIN"));
        assertTrue(rendered.contains("confidencePolicyGrade=0.25"));
        assertFalse(rendered.contains("private-address"));
        assertFalse(rendered.contains("rawIp"));
    }

    @Test
    void approvalRequiredAlertExposesOnlySafeReviewMetadata() {
        String rendered = renderer.render(message(
                ALERTS, "PUNISHMENT_APPROVAL_REQUIRED",
                "{\"requestId\":\"request-1\",\"targetId\":\"target-1\","
                        + "\"requesterId\":\"staff-1\",\"reasonId\":\"cheating\","
                        + "\"requiredRank\":\"MOD\",\"visibility\":\"PRIVATE\","
                        + "\"internalExplanation\":\"Sensitive evidence: do not post\"}"
        ));
        assertTrue(rendered.contains("PUNISHMENT_APPROVAL_REQUIRED"));
        assertTrue(rendered.contains("requestId=request-1"));
        assertTrue(rendered.contains("requiredRank=MOD"));
        assertFalse(rendered.contains("Sensitive evidence"));
        assertFalse(rendered.contains("internalExplanation"));
    }

    @Test
    void fieldTruncationDoesNotSplitSurrogatePair() {
        String reason = "a".repeat(178) + "😀" + "z";
        String rendered = renderer.render(message(
                PUNISHMENTS,
                "PLAYER_FROZEN",
                "{\"reason\":\"" + reason + JSON_STRING_OBJECT_END
        ));

        String reasonField = rendered.lines().filter(line -> line.startsWith("reason=")).findFirst().orElseThrow();
        assertTrue(reasonField.endsWith("…"));
        assertFalse(Character.isHighSurrogate(reasonField.charAt(reasonField.length() - 2)));
    }

    @Test
    void normalizationCannotHideSurrogatePairSplitAtRawBoundary() {
        String normalizedTail = "a".repeat(79) + "😀z";
        String reason = " ".repeat(100) + normalizedTail;
        String rendered = renderer.render(message(
                STAFF_LOGS,
                "PLAYER_FROZEN",
                "{\"reason\":\"" + reason + JSON_STRING_OBJECT_END
        ));

        assertTrue(rendered.endsWith("reason=" + normalizedTail));
    }

    @Test
    void unmatchedPayloadSurrogateIsReplacedBeforeDelivery() {
        String escapedHighSurrogate = "\\u" + "D83D";
        String rendered = renderer.render(message(
                STAFF_LOGS,
                "PLAYER_FROZEN",
                "{\"reason\":\"before" + escapedHighSurrogate + "after\"}"
        ));

        assertTrue(rendered.endsWith("reason=before�after"));
    }

    @Test
    void contentTruncationDoesNotSplitSurrogatePair() {
        String value = "a".repeat(1_798) + "😀" + "z";
        String rendered = DiscordEventRenderer.truncateWithEllipsis(value, 1_800);

        assertTrue(rendered.endsWith("…"));
        assertFalse(Character.isHighSurrogate(rendered.charAt(rendered.length() - 2)));
        assertTrue(rendered.length() <= 1_800);
    }

    @Test
    void malformedNonObjectAndOversizedPayloadsFailClosed() {
        assertThrows(
                IllegalArgumentException.class,
                () -> renderer.render(message(REPORTS, REPORT_CREATED, "not-json"))
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> renderer.render(message(REPORTS, REPORT_CREATED, "[1,2,3]"))
        );
        String oversized = "{\"reportId\":\"" + "x".repeat(16_500) + JSON_STRING_OBJECT_END;
        assertThrows(
                IllegalArgumentException.class,
                () -> renderer.render(message(REPORTS, REPORT_CREATED, oversized))
        );
    }

    @Test
    void unknownDestinationHasNoFallbackRenderingPolicy() {
        assertThrows(
                IllegalArgumentException.class,
                () -> renderer.render(message("unknown", "UNKNOWN", "{}"))
        );
    }

    private static DiscordOutboxMessage message(String destination, String eventType, String payload) {
        return new DiscordOutboxMessage(
                UUID.randomUUID(),
                destination,
                eventType,
                payload,
                0,
                Instant.parse("2026-08-10T00:00:00Z")
        );
    }
}
