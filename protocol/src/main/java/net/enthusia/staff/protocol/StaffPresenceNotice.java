package net.enthusia.staff.protocol;

import java.util.Objects;
import java.util.regex.Pattern;

/** Private, ephemeral staff presence notice sent by Velocity to a backend. */
public record StaffPresenceNotice(String player, String from, String to, boolean inGame, boolean discord) {
    public static final String TYPE = "STAFF_PRESENCE_NOTICE_V1";
    public static final String DISCORD_BACKEND = "SMP";
    private static final Pattern PLAYER = Pattern.compile("[.\\p{L}\\p{N}_ -]{1,32}");
    private static final Pattern BACKEND = Pattern.compile("[a-zA-Z0-9_-]{1,32}");

    public StaffPresenceNotice {
        if (player == null || !PLAYER.matcher(player).matches() || player.isBlank()
                || !validBackend(from) || !validBackend(to) || Objects.equals(from, to)
                || (!inGame && !discord)) {
            throw new IllegalArgumentException("Invalid staff presence notice");
        }
    }

    public String message() {
        if (from == null) {
            return "[+] " + player + " joined the server.";
        }
        if (to == null) {
            return "[-] " + player + " left the server.";
        }
        return player + " switched server from " + from + " to " + to + ".";
    }

    public boolean concernsBackend(String backend) {
        return backend != null && (backend.equalsIgnoreCase(from) || backend.equalsIgnoreCase(to));
    }

    private static boolean validBackend(String value) {
        return value == null || BACKEND.matcher(value).matches();
    }
}
