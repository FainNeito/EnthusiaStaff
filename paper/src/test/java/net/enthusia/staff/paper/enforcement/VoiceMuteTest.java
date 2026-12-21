package net.enthusia.staff.paper.enforcement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.maxhenkel.voicechat.api.ServerPlayer;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.enthusia.staff.common.CaseId;
import net.enthusia.staff.domain.sanction.ActiveSanction;
import net.enthusia.staff.domain.sanction.SanctionType;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import net.enthusia.staff.paper.enforcement.MuteEnforcementListener.CachedMuteStatus;
import org.junit.jupiter.api.Test;

class VoiceMuteTest {
    @Test
    void checksSenderEveryPacketWithoutAffectingOtherSpeakers() {
        UUID target = UUID.randomUUID();
        var state = new AtomicReference<>(CachedMuteStatus.UNVERIFIED);
        var hook = new VoiceMute(id -> id.equals(target) ? state.get() : CachedMuteStatus.CLEAR);
        for (var status : CachedMuteStatus.values()) {
            state.set(status);
            assertEquals(status != CachedMuteStatus.CLEAR, cancelled(hook, target));
            assertFalse(cancelled(hook, UUID.randomUUID()));
        }
        state.set(CachedMuteStatus.CLEAR);
        assertFalse(cancelled(hook, target));
        state.set(CachedMuteStatus.MUTED);
        hook.close();
        assertFalse(cancelled(hook, target));
    }

    @Test
    void expiresAtDeadlineButHonorsOverlappingPermanentMute() {
        Instant now = Instant.EPOCH.plusSeconds(5);
        UUID id = UUID.randomUUID();
        var reason = new CaseId("0000000000000001");
        var temporary = new ActiveSanction(id, reason, id, SanctionType.MUTE, "test",
                Instant.EPOCH, Optional.of(now), Optional.empty());
        var permanent = new ActiveSanction(id, reason, id, SanctionType.PUBLIC_MUTE, "test",
                Instant.EPOCH, Optional.empty(), Optional.empty());
        assertEquals(CachedMuteStatus.MUTED, MuteEnforcementListener.voiceStatus(List.of(temporary), now.minusNanos(1)));
        assertEquals(CachedMuteStatus.CLEAR, MuteEnforcementListener.voiceStatus(List.of(temporary), now));
        assertEquals(CachedMuteStatus.PUBLIC_MUTED, MuteEnforcementListener.voiceStatus(List.of(temporary, permanent), now));
    }

    @Test
    @SuppressWarnings("unchecked")
    void registersMicrophoneOnlyAndBlocksUnknownSource() {
        var hook = new VoiceMute(id -> CachedMuteStatus.CLEAR);
        var cancelled = new AtomicBoolean();
        var registration = (EventRegistration) Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
                new Class<?>[]{EventRegistration.class}, (proxy, method, args) -> {
                    assertEquals(MicrophonePacketEvent.class, args[0]);
                    Consumer<MicrophonePacketEvent> handler = (Consumer<MicrophonePacketEvent>) args[1];
                    handler.accept(stub(MicrophonePacketEvent.class, name -> switch (name) {
                        case "getSenderConnection" -> null;
                        case "cancel" -> cancelled.compareAndSet(false, true);
                        default -> throw new AssertionError(name);
                    }));
                    return null;
                });
        hook.registerEvents(registration);
        assertTrue(cancelled.get());
    }

    private static boolean cancelled(VoiceMute hook, UUID id) {
        var cancelled = new AtomicBoolean();
        var player = stub(ServerPlayer.class, name -> id);
        var connection = stub(VoicechatConnection.class, name -> player);
        hook.microphone(stub(MicrophonePacketEvent.class, name -> switch (name) {
            case "getSenderConnection" -> connection;
            case "cancel" -> cancelled.compareAndSet(false, true);
            default -> throw new AssertionError(name);
        }));
        return cancelled.get();
    }

    private static <T> T stub(Class<T> type, Function<String, Object> answer) {
        return type.cast(Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> answer.apply(method.getName())));
    }
}
