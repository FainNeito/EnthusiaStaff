package net.enthusia.staff.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import net.enthusia.staff.domain.application.AccountLinkCodeException;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;
import org.junit.jupiter.api.Test;

class AccountLinkCodeMessageTest {
    @Test
    void issuedCodeGivesPrivateInstructionsAndAWebsiteAlternative() {
        var message = AccountLinkCommand.issuedCodeMessage("ABCD234567");
        var nodes = components(message).toList();
        var text = nodes.stream()
                .filter(TextComponent.class::isInstance)
                .map(TextComponent.class::cast)
                .map(TextComponent::content)
                .reduce("", String::concat);
        assertEquals("""
                Link code: ABCD234567  •  Expires in 5 min
                Official private prompt only. Do not share.
                No prompt? https://enthusia.info/account
                Get a code, then run /link <code>.
                """.stripTrailing(), text);
        var code = nodes.stream().filter(TextComponent.class::isInstance)
                .map(TextComponent.class::cast).filter(node -> node.content().equals("ABCD234567"))
                .toList();
        assertEquals(1, code.size());
        assertEquals(StaffMessageStyle.THEME_GOLD, code.getFirst().color());
        assertEquals(TextDecoration.State.TRUE, code.getFirst().decoration(TextDecoration.BOLD));
        assertTrue(nodes.stream().allMatch(node -> node.clickEvent() == null && node.hoverEvent() == null));
    }

    private static Stream<Component> components(Component component) {
        return Stream.concat(Stream.of(component), component.children().stream()
                .flatMap(AccountLinkCodeMessageTest::components));
    }

    @Test
    void expiredAndInvalidCodesHaveDistinctMessages() {
        assertEquals(
                "That link code is invalid.",
                AccountLinkCommand.linkCodeFailureMessage(AccountLinkCodeException.Reason.INVALID)
        );
        assertEquals(
                "That link code has expired. Request a new link code and try again.",
                AccountLinkCommand.linkCodeFailureMessage(AccountLinkCodeException.Reason.EXPIRED)
        );
    }

    @Test
    void replacedAndConsumedCodesHaveActionableMessages() {
        assertEquals(
                "That link code was replaced by a newer code. Use the newest link code.",
                AccountLinkCommand.linkCodeFailureMessage(AccountLinkCodeException.Reason.REPLACED)
        );
        assertEquals(
                "That link code was already used. Request a new link code if you still need to link.",
                AccountLinkCommand.linkCodeFailureMessage(AccountLinkCodeException.Reason.ALREADY_USED)
        );
    }

    @Test
    void malformedInputIsRejectedBeforeAccountLinkServiceInvocation() {
        assertFalse(AccountLinkCommand.validLinkCodeInput(null));
        assertFalse(AccountLinkCommand.validLinkCodeInput("   "));
        assertFalse(AccountLinkCommand.validLinkCodeInput("A".repeat(33)));
        assertTrue(AccountLinkCommand.validLinkCodeInput(" ABCD2345 "));
    }
}
