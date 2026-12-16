package dev.sypherxn.customenchantments.sim.combat;

/**
 * Production resolver: sword/axe duels go to {@link MeleeResolver}, bow duels to {@link BowResolver}.
 * Each delegate ignores the other category, and Matchup/SetupSpace reject mixed matchups up front.
 */
public final class CombatResolver implements HitResolver {

    private final MeleeResolver melee;
    private final BowResolver bow;

    public CombatResolver() { this(new MeleeResolver(), new BowResolver()); }

    public CombatResolver(final MeleeResolver melee, final BowResolver bow) {
        this.melee = melee;
        this.bow = bow;
    }

    @Override
    public void tick(final Hit hit) {
        melee.tick(hit);
        bow.tick(hit);
    }

    @Override
    public void resolve(final Hit hit) {
        melee.resolve(hit);
        bow.resolve(hit);
    }
}
