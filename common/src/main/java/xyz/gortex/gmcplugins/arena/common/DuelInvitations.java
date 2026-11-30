// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.common;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Приглашения на локальные дуэли. Вызываются с игрового потока. */
public final class DuelInvitations {
    private final Map<UUID, Invitation> byPlayer = new HashMap<>();
    private final int capacity;
    private final long lifetimeNanos;

    public DuelInvitations(int capacity, long lifetimeNanos) {
        if (capacity < 1 || capacity > 1024 || lifetimeNanos <= 0) {
            throw new IllegalArgumentException("Для приглашений нужны положительный срок и вместимость до 1024.");
        }
        this.capacity = capacity;
        this.lifetimeNanos = lifetimeNanos;
    }

    public boolean send(UUID issuer, UUID recipient, long now) {
        Objects.requireNonNull(issuer);
        Objects.requireNonNull(recipient);
        byPlayer.values().removeIf(invitation -> expired(invitation, now));
        if (issuer.equals(recipient) || byPlayer.size() >= capacity * 2
                || byPlayer.containsKey(issuer) || byPlayer.containsKey(recipient)) {
            return false;
        }
        Invitation invitation = new Invitation(issuer, recipient, now);
        byPlayer.put(issuer, invitation);
        byPlayer.put(recipient, invitation);
        return true;
    }

    public boolean has(UUID participant, long now) {
        Invitation invitation = byPlayer.get(participant);
        if (invitation == null) {
            return false;
        }
        if (expired(invitation, now)) {
            cancel(participant);
            return false;
        }
        return true;
    }

    public boolean accept(UUID recipient, UUID issuer, long now) {
        if (!has(recipient, now)) {
            return false;
        }
        Invitation invitation = byPlayer.get(recipient);
        if (!invitation.issuer.equals(issuer) || !invitation.recipient.equals(recipient)) {
            return false;
        }
        return cancel(recipient);
    }

    public boolean cancel(UUID participant) {
        Invitation invitation = byPlayer.get(participant);
        if (invitation == null) {
            return false;
        }
        byPlayer.remove(invitation.issuer);
        byPlayer.remove(invitation.recipient);
        return true;
    }

    private boolean expired(Invitation invitation, long now) {
        return now - invitation.created >= lifetimeNanos;
    }

    private static final class Invitation {
        final UUID issuer;
        final UUID recipient;
        final long created;

        Invitation(UUID issuer, UUID recipient, long created) {
            this.issuer = issuer;
            this.recipient = recipient;
            this.created = created;
        }
    }
}
