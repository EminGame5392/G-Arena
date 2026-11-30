// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.common;

import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DuelQueueTest {
    @Test
    void confirmsOnlyTheCurrentHeadAndKeepsOrderOnReplacement() {
        UUID a = new UUID(0, 1);
        UUID b = new UUID(0, 2);
        UUID c = new UUID(0, 3);
        UUID d = new UUID(0, 4);
        DuelQueue queue = new DuelQueue(3);
        assertThrows(IllegalArgumentException.class, () -> new DuelQueue(1));
        assertThrows(IllegalArgumentException.class, () -> new DuelQueue(1025));
        assertFalse(queue.confirm(a, b));
        assertTrue(queue.join(a));
        assertTrue(queue.contains(a));
        assertFalse(queue.join(a));
        assertTrue(queue.join(b));
        assertTrue(queue.join(c));
        assertFalse(queue.join(d));
        assertEquals(Arrays.asList(a, b), queue.headPair());
        assertTrue(queue.leave(b));
        assertFalse(queue.confirm(a, b));
        assertEquals(Arrays.asList(a, c), queue.headPair());
        assertTrue(queue.confirm(a, c));
        assertFalse(queue.contains(a));
        assertTrue(queue.headPair().isEmpty());
    }
}
