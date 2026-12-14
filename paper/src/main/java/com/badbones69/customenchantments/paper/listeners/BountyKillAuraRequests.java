package com.badbones69.customenchantments.paper.listeners;

import com.badbones69.customenchantments.paper.api.utils.KillAuraLogic;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/** Internal handoff; deliberately has no dependency on WildStacker. */
public final class BountyKillAuraRequests {

    static final BountyKillAuraRequests REQUESTS = new BountyKillAuraRequests();

    private final ConcurrentHashMap<Key, Request> requests = new ConcurrentHashMap<>();

    BountyKillAuraRequests() {}

    private record Key(UUID player, UUID mob, Object damageSource) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && player.equals(key.player) && mob.equals(key.mob)
                    && damageSource == key.damageSource;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * player.hashCode() + mob.hashCode()) + System.identityHashCode(damageSource);
        }
    }

    private record Request(int extras, long time) {}

    void record(UUID player, UUID mob, Object damageSource, long now, boolean cancelled,
                int before, int ownExtras, int finalAmount) {
        int extras = cancelled ? 0 : (int) Math.max(0, Math.min(ownExtras, (long) finalAmount - before));
        // Keep a zero entry too: a later unstack must not attach itself to a miss/cancelled attempt.
        requests.putIfAbsent(new Key(player, mob, damageSource), new Request(extras, now));
    }

    public static int consumeExtras(UUID player, UUID mob, Object damageSource) {
        return REQUESTS.consume(player, mob, damageSource, System.currentTimeMillis());
    }

    int consume(UUID player, UUID mob, Object damageSource, long now) {
        final Request request = requests.remove(new Key(player, mob, damageSource));
        return request != null && KillAuraLogic.isRecent(request.time(), now, KillAuraLogic.RECENT_DAMAGE_WINDOW_MILLIS)
                ? request.extras() : 0;
    }

    void prune(long now) {
        requests.values().removeIf(request -> !KillAuraLogic.isRecent(
                request.time(), now, KillAuraLogic.RECENT_DAMAGE_WINDOW_MILLIS));
    }

    void forget(UUID player) {
        requests.keySet().removeIf(key -> key.player().equals(player));
    }

    public static void roll(int extras, BooleanSupplier proc, Runnable payout) {
        for (int remaining = extras; remaining >= 0; remaining--) {
            if (proc.getAsBoolean()) payout.run();
        }
    }
}
