// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.common;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DuelRoundTest {
    @Test
    void separatesCountdownAndTimeoutAcrossMonotonicCounterWrap() {
        UUID a = new UUID(0, 1);
        UUID b = new UUID(0, 2);
        UUID outsider = new UUID(0, 3);
        long now = Long.MAX_VALUE - 2;
        DuelRound round = new DuelRound(a, b, now, 5, 8);
        assertEquals(a, round.first());
        assertEquals(b, round.second());
        assertEquals(a, round.opponent(b));
        assertEquals(b, round.opponent(a));
        assertNull(round.opponent(outsider));
        assertTrue(round.has(a));
        assertTrue(round.has(b));
        assertFalse(round.has(outsider));
        assertFalse(round.started(now + 4));
        assertTrue(round.started(now + 5));
        assertFalse(round.expired(now + 12));
        assertTrue(round.expired(now + 13));
        assertThrows(IllegalArgumentException.class, () -> new DuelRound(a, a, now, 1, 3));
        assertThrows(IllegalArgumentException.class, () -> new DuelRound(a, b, now, -1, 3));
        assertThrows(IllegalArgumentException.class, () -> new DuelRound(a, b, now, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new DuelRound(a, b, now, Long.MAX_VALUE, 1));
    }
}
