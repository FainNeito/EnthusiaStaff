package net.enthusia.staff.paper.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.List;
import net.enthusia.staff.paper.punishment.PunishmentGuiController;
import net.enthusia.staff.paper.punishment.policyv2.PolicyV2GuiController;
import net.enthusia.staff.paper.sanction.SanctionChangeGuiController;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.junit.jupiter.api.Test;

class StaffPromptEventPriorityTest {
    @SuppressWarnings("deprecation")
    @Test
    void allModerationPromptsRunBeforeRoseChatForBothChatEvents() throws Exception {
        for (Class<?> controller : List.of(PunishmentGuiController.class,
                PolicyV2GuiController.class, SanctionChangeGuiController.class)) {
            assertEquals(EventPriority.LOWEST, controller.getMethod("onChat", AsyncChatEvent.class)
                    .getAnnotation(EventHandler.class).priority());
            assertEquals(EventPriority.LOWEST, controller.getMethod("onLegacyChat", AsyncPlayerChatEvent.class)
                    .getAnnotation(EventHandler.class).priority());
        }
    }
}
