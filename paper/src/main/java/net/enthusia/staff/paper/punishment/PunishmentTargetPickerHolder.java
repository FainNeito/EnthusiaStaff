package net.enthusia.staff.paper.punishment;

import java.util.List;
import java.util.Optional;
import net.enthusia.staff.domain.player.PlayerIdentity;
import net.enthusia.staff.domain.player.PlayerNames;
import java.util.UUID;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

final class PunishmentTargetPickerHolder implements InventoryHolder {
    private final UUID viewerId;
    private final String commandName;
    private final int page;
    private final List<Target> targets;
    record Target(UUID playerId, String playerName) {
        PlayerIdentity withFallbackName(PlayerIdentity identity) {
            String onlineLabel = PlayerNames.display(playerName);
            if (!playerId.equals(identity.playerId()) || !PlayerNames.UNKNOWN_PLAYER.equals(PlayerNames.label(identity))
                    || PlayerNames.UNKNOWN_PLAYER.equals(onlineLabel)) {
                return identity;
            }
            return new PlayerIdentity(playerId, Optional.of(onlineLabel), identity.platform(),
                    identity.firstSeenAt(), identity.lastSeenAt());
        }
    }

    private Inventory inventory;

    PunishmentTargetPickerHolder(UUID viewerId, String commandName, int page, List<Target> targets) {
        if (viewerId == null || commandName == null || commandName.isBlank() || page < 0 || targets == null) {
            throw new IllegalArgumentException("punishment target picker fields must be present");
        }
        this.viewerId = viewerId;
        this.commandName = commandName;
        this.page = page;
        this.targets = List.copyOf(targets);
    }

    UUID viewerId() {
        return viewerId;
    }

    String commandName() {
        return commandName;
    }

    int page() {
        return page;
    }

    List<Target> targets() {
        return targets;
    }

    void attach(Inventory inventory) {
        if (inventory == null || this.inventory != null) {
            throw new IllegalStateException("punishment target picker inventory may be attached exactly once");
        }
        this.inventory = inventory;
    }

    @Override
    public Inventory getInventory() {
        if (inventory == null) {
            throw new IllegalStateException("punishment target picker inventory has not been attached");
        }
        return inventory;
    }
}
