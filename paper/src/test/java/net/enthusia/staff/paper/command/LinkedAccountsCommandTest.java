package net.enthusia.staff.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import net.enthusia.staff.domain.application.AccountLinkingService;
import net.enthusia.staff.domain.application.DiscordSrvMigrationService;
import net.enthusia.staff.domain.application.DiscordSrvMigrationService.MirrorResult;
import net.enthusia.staff.domain.application.MainAccountSelectionService;
import net.enthusia.staff.domain.moderation.DiscordMinecraftLink;
import net.enthusia.staff.domain.moderation.DiscordMinecraftLinkSource;
import net.enthusia.staff.domain.moderation.DiscordUserId;
import net.enthusia.staff.domain.moderation.ModerationSubjectId;
import net.enthusia.staff.domain.ports.AccountLinkAuditStore;
import net.enthusia.staff.domain.ports.AccountLinkingStore;
import net.enthusia.staff.domain.ports.DiscordModerationPersistenceStore;
import net.enthusia.staff.domain.ports.DiscordModerationPersistenceStore.VersionedLink;
import net.enthusia.staff.paper.account.PaperAccountLinkRuntime;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class LinkedAccountsCommandTest {
    private static final String COMMAND = "linkedaccounts";
    private static final String NAME = ".Fixture_Alt";
    private static final String CODE = "SYNTHETICX";
    private static final String OWNER = "100000000000000001";

    @Test
    void successfulLinkUsesTheCallingProfileBeforeDispatchAndRepliesOnThePlayerScheduler() {
        UUID playerId = UUID.randomUUID();
        AtomicReference<Runnable> pending = new AtomicReference<>();
        AtomicReference<Runnable> reply = new AtomicReference<>();
        List<Component> messages = new ArrayList<>();
        ExecutorService worker = proxy(ExecutorService.class, (self, method, args) -> {
            assertEquals("execute", method.getName());
            pending.set((Runnable) args[0]);
            return null;
        });
        EntityScheduler scheduler = proxy(EntityScheduler.class, (self, method, args) -> {
            assertEquals("execute", method.getName());
            reply.set((Runnable) args[1]);
            return true;
        });
        Player player = proxy(Player.class, (self, method, args) -> switch (method.getName()) {
            case "getUniqueId" -> playerId;
            case "getName" -> {
                assertTrue(pending.get() == null, "profile read off player thread");
                yield NAME;
            }
            case "getScheduler" -> scheduler;
            case "sendMessage" -> {
                messages.add((Component) args[0]);
                yield null;
            }
            default -> throw new AssertionError(method.getName());
        });
        AccountLinkCommand command = new AccountLinkCommand(null, () -> runtime(playerId), worker);
        assertTrue(command.onCommand(player, link(), "discordlink", new String[]{CODE}));
        pending.get().run();
        assertTrue(messages.isEmpty());
        reply.get().run();
        assertEquals(1, messages.size());
        Component message = messages.getFirst();
        assertTrue(plain(message).contains("Successfully linked " + NAME + " to Discord."));
        assertTrue(plain(message).contains("/linkedaccounts"));
        assertFalse(plain(message).contains(CODE));
        assertFalse(plain(message).contains(OWNER));
        assertFalse(plain(message).contains(playerId.toString()));
        assertOnlyAccountPage(message);
    }

    @Test
    void authoritativeSuccessRetainsWarningsWithoutLosingFormattingOrAddingActions() {
        for (MirrorResult result : MirrorResult.values()) {
            Component message = AccountLinkCommand.linkSuccessMessage(NAME, result);
            assertTrue(components(message).anyMatch(c -> NamedTextColor.GREEN.equals(c.color())));
            assertOnlyAccountPage(message);
            boolean warned = result != MirrorResult.UPDATED && result != MirrorResult.UNCHANGED;
            assertEquals(warned, plain(message).contains("DiscordSRV"));
            assertTrue(plain(message).contains(NAME));
        }
    }

    @Test
    void listIsPrivateAndDoesNotReadAnIdentityOrSuggestOtherPlayers() {
        LinkedAccountsCommand command = new LinkedAccountsCommand();
        List<Component> sent = new ArrayList<>();
        Player player = recipient(Player.class, sent);
        assertTrue(command.onCommand(player, null, COMMAND, new String[0]));
        assertEquals(1, sent.size());
        assertTrue(plain(sent.getFirst()).contains("Sign in with your linked Discord account"));
        assertOnlyAccountPage(sent.getFirst());
        assertEquals(List.of(), command.onTabComplete(player, null, COMMAND, new String[]{""}));
    }

    @Test
    void listAcceptsNoTargetsAndDoesNotEchoArgumentsOrServeConsole() {
        LinkedAccountsCommand command = new LinkedAccountsCommand();
        List<Component> sent = new ArrayList<>();
        assertTrue(command.onCommand(recipient(Player.class, sent), null, COMMAND, new String[]{CODE}));
        assertTrue(command.onCommand(recipient(CommandSender.class, sent), null, COMMAND, new String[0]));
        assertEquals(List.of("/linkedaccounts", "Use /linkedaccounts in-game."),
                sent.stream().map(LinkedAccountsCommandTest::plain).toList());
        assertTrue(sent.stream().flatMap(LinkedAccountsCommandTest::components).allMatch(c -> c.clickEvent() == null));
    }

    private static PaperAccountLinkRuntime runtime(UUID playerId) {
        Clock clock = Clock.systemUTC();
        DiscordModerationPersistenceStore identities = proxy(DiscordModerationPersistenceStore.class, (self, method, args) -> {
            assertEquals("subjectForDiscord", method.getName());
            return Optional.empty();
        });
        AccountLinkingStore codes = proxy(AccountLinkingStore.class, (self, method, args) -> {
            assertEquals("completeFromMinecraft", method.getName());
            assertEquals(playerId, args[1]);
            var link = new DiscordMinecraftLink(new DiscordUserId(OWNER), playerId, Instant.EPOCH,
                    Optional.empty(), DiscordMinecraftLinkSource.DISCORD_CODE);
            return new VersionedLink(UUID.randomUUID(), new ModerationSubjectId(UUID.randomUUID()), link, 1, false);
        });
        var main = new MainAccountSelectionService(clock, identities, id -> OptionalLong.empty(),
                (actor, action) -> false, proxy(AccountLinkAuditStore.class, (self, method, args) -> {
                    throw new AssertionError(method.getName());
                }));
        var linking = new AccountLinkingService(clock, new SecureRandom(), identities, codes, playerId::equals, main);
        return new PaperAccountLinkRuntime(linking, identities,
                new DiscordSrvMigrationService(clock, identities), Optional.empty());
    }

    private static Command link() {
        return new Command("link") {
            @Override public boolean execute(CommandSender sender, String label, String[] args) { return false; }
        };
    }

    private static <T> T recipient(Class<T> type, List<Component> sent) {
        return proxy(type, (self, method, args) -> {
            assertEquals("sendMessage", method.getName());
            sent.add((Component) args[0]);
            return null;
        });
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[]{type}, handler));
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static Stream<Component> components(Component root) {
        return Stream.concat(Stream.of(root), root.children().stream().flatMap(LinkedAccountsCommandTest::components));
    }

    private static void assertOnlyAccountPage(Component message) {
        assertEquals(List.of(ClickEvent.openUrl("https://enthusia.info/account")),
                components(message).map(Component::clickEvent).filter(Objects::nonNull).toList());
    }
}
