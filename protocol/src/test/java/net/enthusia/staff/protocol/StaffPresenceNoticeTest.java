package net.enthusia.staff.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StaffPresenceNoticeTest {
    private static final String SMP = "SMP";
    private static final String HUB = "HUB";
    private static final String ALEX = "Alex";
    @Test
    void usesStaffChatJoinLeaveAndSwitchText() {
        assertEquals("[+] Alex joined the server.", new StaffPresenceNotice(ALEX, null, SMP, true, true).message());
        assertEquals("[-] Alex left the server.", new StaffPresenceNotice(ALEX, SMP, null, true, true).message());
        StaffPresenceNotice switched = new StaffPresenceNotice(".Alex", HUB, SMP, true, true);
        assertEquals(".Alex switched server from HUB to SMP.", switched.message());
        assertTrue(switched.concernsBackend("hub"));
        assertTrue(switched.concernsBackend(SMP));
        assertFalse(switched.concernsBackend("TEST"));
    }

    @Test
    void rejectsMissingRoutesAndNonPlayerContent() {
        assertThrows(IllegalArgumentException.class,
                () -> new StaffPresenceNotice(ALEX, HUB, SMP, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new StaffPresenceNotice("@everyone", HUB, SMP, true, true));
        assertThrows(IllegalArgumentException.class,
                () -> new StaffPresenceNotice(ALEX, HUB, HUB, true, false));
    }
}
