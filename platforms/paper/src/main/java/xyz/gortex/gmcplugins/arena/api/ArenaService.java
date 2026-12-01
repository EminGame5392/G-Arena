// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Provides immutable state for Paper integrations. Request snapshots on the server thread. */
public interface ArenaService {
    Snapshot snapshot();

    enum Phase { DISABLED, WAITING, COUNTDOWN, ACTIVE }

    final class Snapshot {
        private final Phase phase;
        private final List<UUID> queue;
        private final List<UUID> ffa;
        private final Match match;

        public Snapshot(Phase phase, Collection<UUID> queue, Collection<UUID> ffa, Match match) {
            this.phase = phase;
            this.queue = Collections.unmodifiableList(new ArrayList<>(queue));
            this.ffa = Collections.unmodifiableList(new ArrayList<>(ffa));
            this.match = match;
        }

        public Phase phase() { return phase; }
        public List<UUID> queue() { return queue; }
        public List<UUID> ffa() { return ffa; }
        public Optional<Match> match() { return Optional.ofNullable(match); }
    }

    final class Match {
        private final UUID id;
        private final UUID first;
        private final UUID second;

        public Match(UUID id, UUID first, UUID second) {
            this.id = id;
            this.first = first;
            this.second = second;
        }

        public UUID id() { return id; }
        public UUID first() { return first; }
        public UUID second() { return second; }
    }
}
