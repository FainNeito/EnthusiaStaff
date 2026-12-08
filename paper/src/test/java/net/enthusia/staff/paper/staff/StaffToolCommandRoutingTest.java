package net.enthusia.staff.paper.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class StaffToolCommandRoutingTest {
    @Test
    void flightMultiplierAcceptsOnlyBoundedWholeNumbers() {
        assertEquals(1, StaffToolDispatcher.flightMultiplier("1"));
        assertEquals(5, StaffToolDispatcher.flightMultiplier("5"));
        assertEquals(10, StaffToolDispatcher.flightMultiplier("10"));
        for (String value : List.of("0", "-1", "11", "2.5", "NaN", "Infinity", "999999999999")) {
            assertEquals(0, StaffToolDispatcher.flightMultiplier(value), value);
        }
    }

    @Test
    void internalToolsCannotBeRoutedToAnotherPluginsCommand() {
        for (String command : new String[]{"inspect Target", "freeze Target investigation", "reports", "vanish", "staffchat", "staff"}) {
            assertEquals("enthusiastaff:" + command, StaffToolDispatcher.ownedCommand(command));
        }
    }
}
