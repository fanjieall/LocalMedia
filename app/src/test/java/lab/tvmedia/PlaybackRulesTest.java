package lab.tvmedia;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class PlaybackRulesTest {
    @Test public void loopModeCyclesThroughThreeStates() {
        assertEquals(PlaybackRules.LOOP_ONE, PlaybackRules.cycleLoopMode(PlaybackRules.LOOP_OFF));
        assertEquals(PlaybackRules.LOOP_ALL, PlaybackRules.cycleLoopMode(PlaybackRules.LOOP_ONE));
        assertEquals(PlaybackRules.LOOP_OFF, PlaybackRules.cycleLoopMode(PlaybackRules.LOOP_ALL));
    }

    @Test public void completionAdvancesThenStopsOrLoops() {
        assertEquals(1, PlaybackRules.afterCompletion(0, 3, PlaybackRules.LOOP_OFF));
        assertEquals(2, PlaybackRules.afterCompletion(1, 3, PlaybackRules.LOOP_OFF));
        assertEquals(-1, PlaybackRules.afterCompletion(2, 3, PlaybackRules.LOOP_OFF));
        assertEquals(0, PlaybackRules.afterCompletion(2, 3, PlaybackRules.LOOP_ALL));
        assertEquals(0, PlaybackRules.afterCompletion(0, 1, PlaybackRules.LOOP_ONE));
        assertEquals(-1, PlaybackRules.afterCompletion(0, 0, PlaybackRules.LOOP_ALL));
        assertEquals(-1, PlaybackRules.afterCompletion(-1, 3, PlaybackRules.LOOP_ALL));
        assertEquals(-1, PlaybackRules.afterCompletion(3, 3, PlaybackRules.LOOP_ALL));
    }

    @Test public void manualStepWrapsOnlyWhenLoopingAll() {
        assertEquals(1, PlaybackRules.manualStep(0, 1, 3, PlaybackRules.LOOP_OFF));
        assertEquals(0, PlaybackRules.manualStep(0, -1, 3, PlaybackRules.LOOP_OFF));
        assertEquals(2, PlaybackRules.manualStep(2, 1, 3, PlaybackRules.LOOP_OFF));
        assertEquals(0, PlaybackRules.manualStep(2, 1, 3, PlaybackRules.LOOP_ALL));
        assertEquals(2, PlaybackRules.manualStep(0, -1, 3, PlaybackRules.LOOP_ALL));
        assertEquals(0, PlaybackRules.manualStep(0, -1, 3, PlaybackRules.LOOP_ONE));
        assertEquals(-1, PlaybackRules.manualStep(0, 1, 0, PlaybackRules.LOOP_ALL));
    }
}
