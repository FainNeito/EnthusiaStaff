package net.enthusia.staff.domain.website;

import java.util.List;
import java.util.Optional;

public record WebsiteLinkedPunishmentPage(
        List<WebsiteLinkedPunishment> items,
        Optional<String> nextCursor
) {
    public WebsiteLinkedPunishmentPage {
        if (items == null || nextCursor == null) {
            throw new IllegalArgumentException("Linked punishment page fields are required");
        }
        items = List.copyOf(items);
    }
}
