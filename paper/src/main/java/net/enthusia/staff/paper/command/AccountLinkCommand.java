package net.enthusia.staff.paper.command;

import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.enthusia.staff.domain.application.AccountLinkCodeException;
import net.enthusia.staff.domain.application.DiscordSrvMigrationService.MirrorResult;
import net.enthusia.staff.paper.account.PaperAccountLinkRuntime;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Public Minecraft-side account link and confirmed self-unlink commands. */
public final class AccountLinkCommand implements CommandExecutor {
    private static final int NO_ARGUMENTS = 0;
    private static final int ONE_ARGUMENT = 1;
    private static final int MAX_CODE_INPUT_LENGTH = 32;

    private final JavaPlugin plugin;
    private final Supplier<PaperAccountLinkRuntime> runtime;
    private final ExecutorService workers;

    public AccountLinkCommand(
            JavaPlugin plugin,
            Supplier<PaperAccountLinkRuntime> runtime,
            ExecutorService workers
    ) {
        this.plugin = plugin;
        this.runtime = runtime;
        this.workers = workers;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] arguments) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(StaffMessageStyle.style(Component.text("Account linking must be completed by the Minecraft player in-game.")));
            return true;
        }
        UUID playerId = player.getUniqueId();
        if (CommandRoute.canonicalName(command).equals("unlink")) {
            return unlink(player, playerId, arguments);
        }
        if (arguments.length == NO_ARGUMENTS) {
            submit(player, () -> issue(player, playerId), "Account-link request");
            return true;
        }
        if (arguments.length == ONE_ARGUMENT) {
            String code = arguments[0];
            if (!validLinkCodeInput(code)) {
                player.sendMessage(StaffMessageStyle.style(Component.text(linkCodeFailureMessage(AccountLinkCodeException.Reason.INVALID))));
                return true;
            }
            String playerName = player.getName();
            submit(player, () -> complete(player, playerId, playerName, code), "Account-link completion");
            return true;
        }
        player.sendMessage(StaffMessageStyle.style(Component.text("Usage: /link [code]")));
        return true;
    }

    private boolean unlink(Player player, UUID playerId, String[] arguments) {
        if (arguments.length != ONE_ARGUMENT || !arguments[0].equals("CONFIRM")) {
            player.sendMessage(StaffMessageStyle.style(Component.text("No link was changed. Use /unlink CONFIRM to remove your current Discord link.")));
            return true;
        }
        submit(player, () -> unlink(player, playerId), "Account unlink");
        return true;
    }

    private void issue(Player player, UUID playerId) {
        PaperAccountLinkRuntime current = requireRuntime();
        var issued = current.issueFromMinecraft(playerId);
        Component message = issuedCodeMessage(issued.code());
        player.getScheduler().execute(plugin, () -> player.sendMessage(message), null, 1L);
    }

    static Component issuedCodeMessage(String code) {
        return StaffMessageStyle.info("Link code: ")
                .append(Component.text(code, StaffMessageStyle.THEME_GOLD, TextDecoration.BOLD))
                .append(Component.text("  •  Expires in 5 min", StaffMessageStyle.THEME_MUTED))
                .append(Component.newline())
                .append(StaffMessageStyle.info("Official private prompt only. Do not share."))
                .append(Component.newline())
                .append(StaffMessageStyle.info("No prompt? "))
                .append(Component.text("https://enthusia.info/account", StaffMessageStyle.THEME_GOLD))
                .append(Component.newline())
                .append(StaffMessageStyle.info("Get a code, then run "))
                .append(StaffMessageStyle.command("/link <code>"))
                .append(StaffMessageStyle.info("."));
    }

    private void complete(Player player, UUID playerId, String playerName, String code) {
        PaperAccountLinkRuntime current = requireRuntime();
        try {
            var result = current.completeFromMinecraft(code, playerId);
            sendComponent(player, linkSuccessMessage(playerName, result.mirrorResult()));
        } catch (AccountLinkCodeException exception) {
            send(player, linkCodeFailureMessage(exception.reason()));
        }
    }

    private void unlink(Player player, UUID playerId) {
        PaperAccountLinkRuntime current = requireRuntime();
        var result = current.unlinkFromMinecraft(playerId, true);
        send(player, result.changed()
                ? "Discord account unlinked." + mirrorSuffix(result.mirrorResult())
                : "No current Discord link exists.");
    }

    private PaperAccountLinkRuntime requireRuntime() {
        PaperAccountLinkRuntime current = runtime.get();
        if (current == null) {
            throw new IllegalStateException("Account-link storage is not ready");
        }
        return current;
    }

    static boolean validLinkCodeInput(String code) {
        return code != null && !code.isBlank() && code.trim().length() <= MAX_CODE_INPUT_LENGTH;
    }

    static String linkCodeFailureMessage(AccountLinkCodeException.Reason reason) {
        return switch (reason) {
            case INVALID -> "That link code is invalid.";
            case EXPIRED -> "That link code has expired. Request a new link code and try again.";
            case REPLACED -> "That link code was replaced by a newer code. Use the newest link code.";
            case ALREADY_USED -> "That link code was already used. Request a new link code if you still need to link.";
        };
    }

    static Component linkSuccessMessage(String playerName, MirrorResult mirrorResult) {
        Component message = Component.empty()
                .append(StaffMessageStyle.header("Enthusia Account"))
                .append(Component.newline())
                .append(StaffMessageStyle.success("Successfully linked "))
                .append(StaffMessageStyle.player(playerName))
                .append(StaffMessageStyle.success(" to Discord."))
                .append(Component.newline())
                .append(LinkedAccountsCommand.accountPage())
                .append(StaffMessageStyle.info(" or use "))
                .append(StaffMessageStyle.command("/linkedaccounts"));
        String notice = mirrorSuffix(mirrorResult);
        return notice.isEmpty() ? message : message.append(Component.newline())
                .append(StaffMessageStyle.warning(notice.stripLeading()));
    }

    private static String mirrorSuffix(MirrorResult result) {
        return switch (result) {
            case UPDATED, UNCHANGED -> "";
            case CONFLICT -> " DiscordSRV still has a conflicting legacy link; authoritative state was not overwritten.";
            case UNAVAILABLE, NO_MAIN -> " DiscordSRV legacy mirroring is currently unavailable; the authoritative change is saved.";
        };
    }

    private void submit(Player player, Runnable operation, String name) {
        try {
            workers.execute(() -> {
                try {
                    operation.run();
                } catch (RuntimeException exception) {
                    plugin.getLogger().log(Level.WARNING, "{0} failed ({1})",
                            new Object[]{name, exception.getClass().getSimpleName()});
                    send(player, name + " failed; no unverified success is assumed.");
                }
            });
        } catch (RejectedExecutionException exception) {
            player.sendMessage(StaffMessageStyle.style(Component.text("The bounded work queue is full; no account-link operation started.")));
        }
    }

    private void send(Player player, String message) {
        sendComponent(player, StaffMessageStyle.style(Component.text(message)));
    }

    private void sendComponent(Player player, Component message) {
        player.getScheduler().execute(
                plugin,
                () -> player.sendMessage(message),
                null,
                1L
        );
    }
}
