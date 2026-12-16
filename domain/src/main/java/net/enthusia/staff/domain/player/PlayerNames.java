package net.enthusia.staff.domain.player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import net.enthusia.staff.domain.ports.PlayerDirectory;

/** Per-response player labels. Directory access belongs on a storage worker, never a region thread. */
public final class PlayerNames implements Function<UUID, String> {
    public static final String UNKNOWN_PLAYER = "Unknown player";
    private static final java.util.regex.Pattern UUID_TEXT = java.util.regex.Pattern.compile(
            "[0-9a-fA-F]{32}|[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"
    );
    private static final int MAX_NAMES = 512;
    private final PlayerDirectory directory;
    private final Map<UUID, String> names = new HashMap<>();

    public PlayerNames(PlayerDirectory directory) {
        this.directory = directory;
    }

    @Override
    public String apply(UUID playerId) {
        java.util.Objects.requireNonNull(playerId, "playerId");
        if (names.containsKey(playerId)) {
            return names.get(playerId);
        }
        if (names.size() >= MAX_NAMES) {
            return UNKNOWN_PLAYER;
        }
        String name = directory == null ? UNKNOWN_PLAYER : directory.find(playerId.toString())
                .filter(identity -> identity.playerId().equals(playerId))
                .map(PlayerNames::label)
                .orElse(UNKNOWN_PLAYER);
        names.put(playerId, name);
        return name;
    }

    public static String label(PlayerIdentity identity) {
        return display(identity.currentUsername().orElse(null));
    }

    public static String display(String username) {
        if (username == null || username.isBlank() || UUID_TEXT.matcher(username.strip()).matches()) {
            return UNKNOWN_PLAYER;
        }
        return username;
    }
}
