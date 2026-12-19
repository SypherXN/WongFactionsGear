package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlightStateTest {

    private static final double EPS = 1e-9;

    @Test
    void blightAndCauterizeCoexistUsingTheStrongestActiveReduction() {
        final UUID id = UUID.randomUUID();
        try {
            BlightState.applyBlight(id, 0.35, 5_000L, 1_000L);
            BlightState.applyCauterize(id, 0.50, 3_000L, 1_000L);
            assertEquals(5.0, BlightState.reduced(id, 10.0, 1_500L), EPS); // Cauterize 50% beats Blight 35%

            // Cauterize expires at 4_000; Blight is still running at 35%.
            assertEquals(6.5, BlightState.reduced(id, 10.0, 4_000L), EPS);
        } finally {
            BlightState.clear(id);
        }
    }

    @Test
    void applyingOneSourceNeverErasesTheOther() {
        final UUID id = UUID.randomUUID();
        try {
            BlightState.applyCauterize(id, 0.50, 5_000L, 1_000L);
            BlightState.applyBlight(id, 0.20, 5_000L, 1_000L);
            assertEquals(5.0, BlightState.reduced(id, 10.0, 2_000L), EPS);

            BlightState.applyBlight(id, 0.35, 5_000L, 1_000L);
            BlightState.applyCauterize(id, 0.10, 5_000L, 1_000L);
            assertEquals(6.5, BlightState.reduced(id, 10.0, 2_000L), EPS);
        } finally {
            BlightState.clear(id);
        }
    }

    @Test
    void expiredWindowsRestoreHealingAndClearRemovesBothSources() {
        final UUID id = UUID.randomUUID();
        try {
            BlightState.applyBlight(id, 0.60, 1_000L, 1_000L); // expires 2_000
            BlightState.applyCauterize(id, 0.50, 2_000L, 1_000L); // expires 3_000
            assertEquals(4.0, BlightState.reduced(id, 10.0, 1_500L), EPS);
            assertEquals(5.0, BlightState.reduced(id, 10.0, 2_000L), EPS);
            assertEquals(10.0, BlightState.reduced(id, 10.0, 3_000L), EPS);

            BlightState.applyBlight(id, 0.35, 5_000L, 4_000L);
            BlightState.applyCauterize(id, 0.50, 5_000L, 4_000L);
            BlightState.clear(id);
            assertEquals(10.0, BlightState.reduced(id, 10.0, 5_000L), EPS);
        } finally {
            BlightState.clear(id);
        }
    }
}
