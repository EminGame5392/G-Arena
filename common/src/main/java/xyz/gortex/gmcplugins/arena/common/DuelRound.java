// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.common;

import java.util.UUID;

public final class DuelRound {
    private final UUID id = UUID.randomUUID();
    private final UUID first;
    private final UUID second;
    private final long start;
    private final long end;

    public DuelRound(UUID first, UUID second, long now, long countdownNanos, long durationNanos) {
        if (first.equals(second) || countdownNanos < 0 || durationNanos <= 0
                || countdownNanos > Long.MAX_VALUE - durationNanos) {
            throw new IllegalArgumentException("Неверные участники или время матча.");
        }
        this.first = first;
        this.second = second;
        start = now + countdownNanos;
        end = start + durationNanos;
    }

    public UUID first() { return first; }
    public UUID second() { return second; }
    public UUID id() { return id; }

    public boolean has(UUID player) {
        return first.equals(player) || second.equals(player);
    }

    public UUID opponent(UUID player) {
        if (first.equals(player)) {
            return second;
        }
        if (second.equals(player)) {
            return first;
        }
        return null;
    }

    public boolean started(long now) {
        return now - start >= 0;
    }

    public boolean expired(long now) {
        return now - end >= 0;
    }
}
