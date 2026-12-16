package net.enthusia.staff.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.enthusia.staff.domain.application.AccountLinkingService;
import net.enthusia.staff.domain.application.DiscordSrvMigrationService;
import net.enthusia.staff.domain.application.MainAccountSelectionService;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.ports.AccountLinkAuditStore;
import net.enthusia.staff.domain.ports.AccountLinkingStore;
import net.enthusia.staff.domain.ports.DiscordModerationPersistenceStore;
import net.enthusia.staff.paper.account.PaperAccountLinkRuntime;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AccountLinkCommandIssuanceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC);
    private static final UUID PLAYER = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Pattern CODE_LINE = Pattern.compile("^Link code: ([A-Z2-9]{10})  •  Expires in 5 min$");

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void noArgumentRouteUsesRealIssuerAndOnlyThePlayersScheduler(boolean schedulerAccepts) throws Exception {
        String expectedJar = System.getProperty("enthusia.link.expectedJar");
        if (expectedJar != null) {
            Path loadedFrom = Path.of(AccountLinkCommand.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            assertEquals(Path.of(expectedJar), loadedFrom);
        }
        AtomicReference<String> storedHash = new AtomicReference<>();
        AtomicInteger ensuredIdentities = new AtomicInteger();
        var identities = proxy(DiscordModerationPersistenceStore.class, (instance, method, args) -> {
            assertEquals("ensureMinecraftSubject", method.getName());
            assertEquals(PLAYER, args[0]);
            assertEquals(CLOCK.instant(), args[1]);
            ensuredIdentities.incrementAndGet();
            return null;
        });
        var codes = proxy(AccountLinkingStore.class, (instance, method, args) -> {
            assertEquals("issueFromMinecraft", method.getName());
            assertEquals(PLAYER, args[0]);
            assertEquals(CLOCK.instant(), args[2]);
            assertEquals(CLOCK.instant().plusSeconds(300), args[3]);
            assertTrue(storedHash.compareAndSet(null, (String) args[1]));
            return null;
        });
        var main = new MainAccountSelectionService(CLOCK, identities, ignored -> OptionalLong.empty(),
                proxy(AuthorizationPolicy.class, AccountLinkCommandIssuanceTest::unexpected),
                proxy(AccountLinkAuditStore.class, AccountLinkCommandIssuanceTest::unexpected));
        var linking = new AccountLinkingService(CLOCK, new SecureRandom(), identities, codes, PLAYER::equals, main);
        var runtime = new PaperAccountLinkRuntime(linking, identities,
                new DiscordSrvMigrationService(CLOCK, identities), Optional.empty());
        AtomicReference<Runnable> queued = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        var scheduler = proxy(EntityScheduler.class, (instance, method, args) -> {
            assertEquals("execute", method.getName());
            assertEquals(1L, args[3]);
            calls.incrementAndGet();
            if (schedulerAccepts) {
                assertTrue(queued.compareAndSet(null, (Runnable) args[1]));
            }
            return schedulerAccepts;
        });
        List<Component> messages = new ArrayList<>();
        var player = proxy(Player.class, (instance, method, args) -> switch (method.getName()) {
            case "getUniqueId" -> PLAYER;
            case "getScheduler" -> scheduler;
            case "sendMessage" -> {
                messages.add((Component) args[0]);
                yield null;
            }
            default -> unexpected(instance, method, args);
        });
        var bukkitCommand = new Command("link") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                throw new AssertionError("Test must call the same registered executor as /link");
            }
        };
        try (var workers = Executors.newSingleThreadExecutor()) {
            var executor = new AccountLinkCommand(null, () -> runtime, workers);
            assertTrue(executor.onCommand(player, bukkitCommand, "link", new String[0]));
        }

        assertEquals(1, ensuredIdentities.get());
        assertNotNull(storedHash.get());
        assertEquals(1, calls.get());
        assertTrue(messages.isEmpty(), "worker cannot send the code directly");
        if (!schedulerAccepts) {
            return;
        }
        queued.get().run();
        assertEquals(1, messages.size());
        String message = nodes(messages.getFirst())
                .filter(TextComponent.class::isInstance)
                .map(TextComponent.class::cast)
                .map(TextComponent::content)
                .reduce("", String::concat);
        var matched = CODE_LINE.matcher(message.lines().findFirst().orElseThrow());
        assertTrue(matched.matches());
        String code = matched.group(1);
        assertEquals(message.indexOf(code), message.lastIndexOf(code));
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(code.getBytes(StandardCharsets.UTF_8)));
        assertEquals(digest, storedHash.get());
        assertTrue(message.contains("Official private prompt only. Do not share."));
        assertTrue(message.contains("https://enthusia.info/account"));
        assertTrue(message.contains("/link <code>"));
    }

    private static Stream<Component> nodes(Component root) {
        return Stream.concat(Stream.of(root), root.children().stream()
                .flatMap(AccountLinkCommandIssuanceTest::nodes));
    }

    private static Object unexpected(Object instance, java.lang.reflect.Method method, Object[] args) {
        throw new AssertionError("Unexpected call: " + method.getName());
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
