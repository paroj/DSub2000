package github.paroj.dsub2000.fragments;

import org.junit.Test;

import static github.paroj.dsub2000.fragments.NowPlayingFragment.getMinutes;
import static github.paroj.dsub2000.fragments.NowPlayingFragment.timerPosition;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SleepTimerTest {
    @Test
    public void everyDurationReopensAtItsOriginalPosition() {
        int previous = 0;
        for (int position = 1; position <= 92; position++) {
            int minutes = getMinutes(position);
            assertTrue(minutes > previous);
            assertEquals(position, timerPosition(minutes, 92));
            previous = minutes;
        }
        assertEquals(1, getMinutes(1));
        assertEquals(120, getMinutes(48));
        assertEquals(3600, getMinutes(92));
    }
}
