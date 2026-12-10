package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SubtitleCueLogTest {

    @Test
    public void eachCueEndsWhereTheNextOneStarts() {
        SubtitleCueLog log = new SubtitleCueLog();
        log.add(0, "one");
        log.add(2500, "two");
        log.add(5000, "three");
        List<SrtFormatter.Cue> cues = log.buildCues(8000);
        assertEquals(3, cues.size());
        assertEquals(0, cues.get(0).startMs);
        assertEquals(2500, cues.get(0).endMs);
        assertEquals(2500, cues.get(1).startMs);
        assertEquals(5000, cues.get(1).endMs);
        assertEquals(5000, cues.get(2).startMs);
        assertEquals(8000, cues.get(2).endMs);
    }

    @Test
    public void theLastCueGetsTheMinimumDurationWhenTheSessionEndsAtOnce() {
        SubtitleCueLog log = new SubtitleCueLog();
        log.add(4000, "late line");
        List<SrtFormatter.Cue> cues = log.buildCues(4100);
        assertEquals(1, cues.size());
        assertEquals(4000 + SubtitleCueLog.MIN_CUE_DURATION_MS, cues.get(0).endMs);
    }

    @Test
    public void blankCaptionsAreNeverLogged() {
        SubtitleCueLog log = new SubtitleCueLog();
        log.add(0, null);
        log.add(100, "   ");
        assertTrue(log.isEmpty());
        assertEquals(0, log.buildCues(1000).size());
    }

    @Test
    public void negativeOffsetsClampToTheSessionStart() {
        SubtitleCueLog log = new SubtitleCueLog();
        log.add(-50, "early");
        List<SrtFormatter.Cue> cues = log.buildCues(2000);
        assertEquals(0, cues.get(0).startMs);
    }

    @Test
    public void theLogIsBoundedAndKeepsTheNewestCues() {
        SubtitleCueLog log = new SubtitleCueLog();
        for (int i = 0; i < SubtitleCueLog.MAX_CUES + 25; i++) {
            log.add(i * 1000L, "line " + i);
        }
        assertEquals(SubtitleCueLog.MAX_CUES, log.size());
        List<SrtFormatter.Cue> cues = log.buildCues((SubtitleCueLog.MAX_CUES + 25) * 1000L);
        assertEquals("line 25", cues.get(0).text);
        assertEquals(25_000L, cues.get(0).startMs);
    }

    @Test
    public void clearDropsEverything() {
        SubtitleCueLog log = new SubtitleCueLog();
        log.add(0, "one");
        log.clear();
        assertTrue(log.isEmpty());
        assertEquals(0, log.buildCues(5000).size());
    }
}
