package dev.canopii.kingdomnpcs.recording;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FrameSampleTest {

    private static FrameTrack track() {
        FrameTrack f = new FrameTrack();
        f.add(0, 0, 64, 0, 170, 0, 170, 0, 0, 0, 0);
        f.add(10, 1, 64, 0, -170, 10, -170, 0, 0, 0, 0);
        f.add(20, 50, 64, 0, 0, 0, 0, FrameFlags.CUT, 0, 0, 0);
        f.add(30, 60, 64, 0, 0, 0, 0, 0, 0, 0, 1);
        return f;
    }

    @Test
    void interpolatesBetweenFrames() {
        FrameSample s = new FrameSample();
        assertTrue(s.sample(track(), 5));
        assertEquals(0.5, s.x, 1e-9);
        assertEquals(5, s.pitch, 1e-4);
    }

    @Test
    void anglesTakeTheShortWay() {
        FrameSample s = new FrameSample();
        s.sample(track(), 5);
        // 170 -> -170 passes through 180, not through 0.
        assertEquals(180, Math.abs(FrameSample.wrapDegrees(s.yaw)), 1e-3);
    }

    @Test
    void neverInterpolatesAcrossACutOrAWorldChange() {
        FrameSample s = new FrameSample();
        s.sample(track(), 15);
        assertEquals(1, s.x, 1e-9, "holds the frame before a cut");
        s.sample(track(), 25);
        assertEquals(50, s.x, 1e-9, "holds the frame before a world change");
    }

    @Test
    void holdsTheEnds() {
        FrameSample s = new FrameSample();
        s.sample(track(), -5);
        assertEquals(0, s.x, 1e-9);
        s.sample(track(), 99);
        assertEquals(60, s.x, 1e-9);
        assertEquals(1, s.world);
        assertFalse(new FrameSample().sample(new FrameTrack(), 0));
    }

    @Test
    void framesMustMoveForward() {
        FrameTrack f = new FrameTrack();
        f.add(5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> f.add(5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
    }
}
