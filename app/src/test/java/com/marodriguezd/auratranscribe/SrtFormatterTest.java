package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SrtFormatterTest {

    @Test
    public void timestampFormatsHoursMinutesSecondsAndMillis() {
        assertEquals("00:00:00,000", SrtFormatter.formatTimestamp(0));
        assertEquals("00:00:00,999", SrtFormatter.formatTimestamp(999));
        assertEquals("00:00:01,000", SrtFormatter.formatTimestamp(1000));
        assertEquals("00:01:01,500", SrtFormatter.formatTimestamp(61_500));
        assertEquals("01:00:00,000", SrtFormatter.formatTimestamp(3_600_000));
        assertEquals("01:02:03,004", SrtFormatter.formatTimestamp(3_723_004));
        assertEquals("10:00:00,000", SrtFormatter.formatTimestamp(36_000_000L));
    }

    @Test
    public void timestampClampsNegativeValuesToZero() {
        assertEquals("00:00:00,000", SrtFormatter.formatTimestamp(-1));
        assertEquals("00:00:00,000", SrtFormatter.formatTimestamp(-60_000));
    }

    @Test
    public void formatNumbersCuesFromOneAndSeparatesThemWithBlankLines() {
        String srt = SrtFormatter.format(Arrays.asList(
                new SrtFormatter.Cue(0, 30_000, "first chunk"),
                new SrtFormatter.Cue(30_000, 60_000, "second chunk")));
        assertEquals("1\n00:00:00,000 --> 00:00:30,000\nfirst chunk\n\n"
                + "2\n00:00:30,000 --> 00:01:00,000\nsecond chunk\n\n", srt);
    }

    @Test
    public void formatSkipsBlankCuesAndKeepsNumberingContiguous() {
        String srt = SrtFormatter.format(Arrays.asList(
                new SrtFormatter.Cue(0, 1000, "  "),
                new SrtFormatter.Cue(1000, 2000, null),
                new SrtFormatter.Cue(2000, 3000, "kept")));
        assertEquals("1\n00:00:02,000 --> 00:00:03,000\nkept\n\n", srt);
    }

    @Test
    public void formatTrimsCueText() {
        String srt = SrtFormatter.format(Collections.singletonList(
                new SrtFormatter.Cue(0, 1000, "  padded  ")));
        assertTrue(srt.contains("\npadded\n"));
    }

    @Test
    public void formatRaisesAnEndThatDoesNotFollowItsStart() {
        String srt = SrtFormatter.format(Collections.singletonList(
                new SrtFormatter.Cue(5000, 5000, "instant")));
        assertEquals("1\n00:00:05,000 --> 00:00:05,001\ninstant\n\n", srt);
    }

    @Test
    public void formatOfNothingUsableIsEmpty() {
        assertEquals("", SrtFormatter.format(null));
        assertEquals("", SrtFormatter.format(Collections.emptyList()));
        assertEquals("", SrtFormatter.format(Collections.singletonList(
                new SrtFormatter.Cue(0, 1000, " "))));
    }
}
