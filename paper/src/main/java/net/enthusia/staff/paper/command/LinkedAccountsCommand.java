package net.enthusia.staff.paper.command;

import java.util.List;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/** The account page verifies its signed-in owner. A Minecraft session alone cannot list other accounts. */
public final class LinkedAccountsCommand implements TabExecutor {
    private static final String ACCOUNT_URL = "https://enthusia.info/account";

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] arguments) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(StaffMessageStyle.info("Use /linkedaccounts in-game."));
            return true;
        }
        if (arguments.length != 0) {
            player.sendMessage(StaffMessageStyle.usage("/linkedaccounts"));
            return true;
        }
        player.sendMessage(Component.empty()
                .append(StaffMessageStyle.header("Linked Minecraft accounts"))
                .append(Component.newline())
                .append(StaffMessageStyle.info("Sign in with your linked Discord account."))
                .append(Component.newline())
                .append(accountPage()));
        return true;
    }

    static Component accountPage() {
        return StaffMessageStyle.command("View linked accounts: enthusia.info/account")
                .clickEvent(ClickEvent.openUrl(ACCOUNT_URL));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] arguments) {
        return List.of();
    }
}
