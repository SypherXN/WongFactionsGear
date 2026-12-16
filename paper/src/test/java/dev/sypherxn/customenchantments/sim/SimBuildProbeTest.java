package dev.sypherxn.customenchantments.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SimBuildProbeTest {

    @Test
    void testSourcesCanRunTheSimProbe() {
        assertEquals(6.0, SimMain.strengthProbe());
    }
}
