// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.common;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuelInvitationsTest {
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);
    private static final UUID FOURTH = new UUID(0, 4);

    @Test
    void allowsOnlyTheRecipientToConsumeAnInvitationOnce() {
        DuelInvitations invitations = new DuelInvitations(2, 10);
        assertFalse(invitations.send(FIRST, FIRST, 100));
        assertTrue(invitations.send(FIRST, SECOND, 100));
        assertTrue(invitations.has(FIRST, 100));
        assertFalse(invitations.send(SECOND, THIRD, 100));
        assertFalse(invitations.accept(FIRST, SECOND, 100));
        assertFalse(invitations.accept(SECOND, THIRD, 100));
        assertTrue(invitations.accept(SECOND, FIRST, 100));
        assertFalse(invitations.accept(SECOND, FIRST, 100));
        assertFalse(invitations.has(FIRST, 100));
    }

    @Test
    void freesBothPlayersOnCancellationOrExpiryAndKeepsCapacityBounded() {
        DuelInvitations invitations = new DuelInvitations(1, 10);
        assertTrue(invitations.send(FIRST, SECOND, 100));
        assertFalse(invitations.send(THIRD, FOURTH, 109));
        assertFalse(invitations.has(SECOND, 110));
        assertFalse(invitations.has(FIRST, 110));
        assertTrue(invitations.send(THIRD, FOURTH, 110));
        assertTrue(invitations.cancel(THIRD));
        assertFalse(invitations.cancel(FOURTH));
        assertTrue(invitations.send(FIRST, SECOND, 120));
        assertTrue(invitations.send(THIRD, FOURTH, 130));
        assertFalse(invitations.accept(SECOND, FIRST, 130));
        assertThrows(IllegalArgumentException.class, () -> new DuelInvitations(0, 10));
        assertThrows(IllegalArgumentException.class, () -> new DuelInvitations(1025, 10));
        assertThrows(IllegalArgumentException.class, () -> new DuelInvitations(1, 0));
    }
}
