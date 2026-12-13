package dev.gearsets.logic;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SetDetectorTest {

    private static final SetDetector.Tag HEAD = new SetDetector.Tag("yeti", "head");
    private static final SetDetector.Tag CHEST = new SetDetector.Tag("yeti", "chest");
    private static final SetDetector.Tag LEGS = new SetDetector.Tag("yeti", "legs");
    private static final SetDetector.Tag FEET = new SetDetector.Tag("yeti", "feet");

    @Test
    void detectsFullMatchingSet() {
        assertEquals("yeti", SetDetector.resolve(HEAD, CHEST, LEGS, FEET));
    }

    @Test
    void threeWornPiecesIsNotASet() {
        assertNull(SetDetector.resolve(HEAD, CHEST, LEGS, null));
        assertNull(SetDetector.resolve(null, CHEST, LEGS, FEET));
    }

    @Test
    void mixedSetsIsNotASet() {
        assertNull(SetDetector.resolve(HEAD, CHEST, new SetDetector.Tag("phantom", "legs"), FEET));
        assertNull(SetDetector.resolve(HEAD,
                new SetDetector.Tag("phantom", "chest"), LEGS, FEET));
    }

    @Test
    void wrongPieceTagIsNotASet() {
        assertNull(SetDetector.resolve(new SetDetector.Tag("yeti", "chest"), CHEST, LEGS, FEET));
        assertNull(SetDetector.resolve(HEAD, CHEST, new SetDetector.Tag("yeti", "head"), FEET));
        assertNull(SetDetector.resolve(HEAD, CHEST, LEGS, new SetDetector.Tag("yeti", null)));
    }

    @Test
    void nothingWornIsNotASet() {
        assertNull(SetDetector.resolve(null, null, null, null));
    }

    @Test
    void blankTagsAreTreatedAsMissing() {
        assertNull(SetDetector.resolve(
                new SetDetector.Tag("yeti", "head"),
                new SetDetector.Tag("yeti", "chest"),
                new SetDetector.Tag("yeti", "legs"),
                new SetDetector.Tag(" ", "feet")));
        assertNull(SetDetector.resolve(
                new SetDetector.Tag("", "head"),
                new SetDetector.Tag("", "chest"),
                new SetDetector.Tag("", "legs"),
                new SetDetector.Tag("", "feet")));
    }
}
