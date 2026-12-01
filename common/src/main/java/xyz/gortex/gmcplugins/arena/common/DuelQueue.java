// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.common;

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class DuelQueue {
    private final int capacity;
    private final Set<UUID> waiting = new LinkedHashSet<>();

    public DuelQueue(int capacity) {
        if (capacity < 2 || capacity > 1024) {
            throw new IllegalArgumentException("Вместимость очереди должна быть от 2 до 1024.");
        }
        this.capacity = capacity;
    }

    public boolean join(UUID player) {
        Objects.requireNonNull(player);
        return waiting.size() < capacity && waiting.add(player);
    }

    public boolean leave(UUID player) {
        return waiting.remove(player);
    }

    public boolean contains(UUID player) {
        return waiting.contains(player);
    }

    public List<UUID> snapshot() {
        return Collections.unmodifiableList(new java.util.ArrayList<>(waiting));
    }

    public List<UUID> headPair() {
        if (waiting.size() < 2) {
            return Collections.emptyList();
        }
        Iterator<UUID> players = waiting.iterator();
        return Collections.unmodifiableList(Arrays.asList(players.next(), players.next()));
    }

    public boolean confirm(UUID first, UUID second) {
        List<UUID> head = headPair();
        if (head.size() != 2 || !head.get(0).equals(first) || !head.get(1).equals(second)) {
            return false;
        }
        waiting.remove(first);
        waiting.remove(second);
        return true;
    }
}
