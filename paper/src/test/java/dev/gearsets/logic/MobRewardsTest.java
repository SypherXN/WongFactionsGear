package dev.gearsets.logic;

import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobRewardsTest {

    @Test
    void eligibleDropsAreMatchedToTheMobType() {
        assertTrue(MobRewards.isEligibleDrop(EntityType.ZOMBIE, Material.ROTTEN_FLESH));
        assertTrue(MobRewards.isEligibleDrop(EntityType.SKELETON, Material.BONE));
        assertTrue(MobRewards.isEligibleDrop(EntityType.COW, Material.COOKED_BEEF));
        assertTrue(MobRewards.isEligibleDrop(EntityType.SHEEP, Material.BLUE_WOOL));
        assertFalse(MobRewards.isEligibleDrop(EntityType.SHEEP, Material.WHITE_CARPET));
        assertFalse(MobRewards.isEligibleDrop(EntityType.ZOMBIE, Material.BONE));
        assertFalse(MobRewards.isEligibleDrop(EntityType.COW, Material.ROTTEN_FLESH));
    }

    @Test
    void rareAndCustomLootIsNotOnTheAllowlist() {
        assertFalse(MobRewards.isEligibleDrop(EntityType.WITHER_SKELETON, Material.WITHER_SKELETON_SKULL));
        assertFalse(MobRewards.isEligibleDrop(EntityType.CREEPER, Material.CREEPER_HEAD));
        assertFalse(MobRewards.isEligibleDrop(EntityType.RAVAGER, Material.SADDLE));
        assertFalse(MobRewards.isEligibleDrop(EntityType.SHULKER, Material.SHULKER_SHELL));
        assertFalse(MobRewards.isEligibleDrop(EntityType.ENDER_DRAGON, Material.DRAGON_EGG));
        assertFalse(MobRewards.isEligibleDrop(EntityType.ENDERMAN, Material.ENDER_PEARL));
    }

    @Test
    void xpMultiplierRoundsAndClamps() {
        assertEquals(10, MobRewards.multipliedXp(5, 2.0));
        assertEquals(15, MobRewards.multipliedXp(10, 1.5));
        assertEquals(10, MobRewards.multipliedXp(10, 1.0));
        assertEquals(0, MobRewards.multipliedXp(0, 2.0));
        assertEquals(0, MobRewards.multipliedXp(5, 0.0));
        assertEquals(50, MobRewards.multipliedXp(5, 100.0));
    }

    @Test
    void extraDropsNeverRemoveAndAreCapped() {
        assertEquals(0, MobRewards.extraDropCount(1, 1.0));
        assertEquals(1, MobRewards.extraDropCount(1, 2.0));
        assertEquals(3, MobRewards.extraDropCount(3, 2.0));
        assertEquals(0, MobRewards.extraDropCount(10, 0.5));
        assertEquals(3, MobRewards.extraDropCount(2, 2.5));
        assertEquals(MobRewards.MAX_EXTRA_PER_DROP, MobRewards.extraDropCount(64, 10.0));
    }
}
