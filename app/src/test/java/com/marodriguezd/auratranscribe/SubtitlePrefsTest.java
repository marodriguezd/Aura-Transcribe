package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;

public class SubtitlePrefsTest {

    private File dir;

    @Before
    public void setUp() throws IOException {
        dir = Files.createTempDirectory("subtitle-prefs").toFile();
    }

    @After
    public void tearDown() {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) file.delete();
        }
        dir.delete();
    }

    @Test
    public void defaultsApplyWhenNothingWasStored() {
        assertEquals(4, SubtitlePrefs.DEFAULT_MAX_LINES);
        assertEquals(4, MarkerFileHelper.readIntFromFile(dir, "subtitle_lines",
                SubtitlePrefs.DEFAULT_MAX_LINES));
        assertEquals(SubtitlePrefs.DEFAULT_OVERLAY_Y, MarkerFileHelper.readIntFromFile(
                dir, "subtitle_overlay_y", SubtitlePrefs.DEFAULT_OVERLAY_Y));
        assertEquals(SubtitleTranslationTargets.AUTO, MarkerFileHelper.readStringFromFile(
                dir, "subtitle_translation_target", SubtitleTranslationTargets.AUTO));
    }

    @Test
    public void storedValuesWinAndClearingTheTargetRestoresAuto() {
        MarkerFileHelper.writeIntToFile(dir, "subtitle_lines", 2);
        assertEquals(2, MarkerFileHelper.readIntFromFile(dir, "subtitle_lines",
                SubtitlePrefs.DEFAULT_MAX_LINES));

        MarkerFileHelper.writeIntToFile(dir, "subtitle_overlay_y", 150);
        assertEquals(150, MarkerFileHelper.readIntFromFile(dir, "subtitle_overlay_y",
                SubtitlePrefs.DEFAULT_OVERLAY_Y));

        MarkerFileHelper.writeStringToFile(dir, "subtitle_translation_target", "es-ES");
        assertEquals("es-ES", MarkerFileHelper.readStringFromFile(
                dir, "subtitle_translation_target", SubtitleTranslationTargets.AUTO));
        MarkerFileHelper.writeStringToFile(dir, "subtitle_translation_target", "");
        assertEquals("auto", MarkerFileHelper.readStringFromFile(
                dir, "subtitle_translation_target", SubtitleTranslationTargets.AUTO));
    }

    @Test
    public void delayModeDefaultsToAutoAndParsesStoredValues() {
        // Nothing stored: the marker reads back empty and the mode
        // resolves to AUTO, the grill's default (S5).
        assertEquals("", MarkerFileHelper.readStringFromFile(
                dir, "subtitle_delay", ""));
        assertEquals(SubtitleDelayMode.AUTO, SubtitlePrefs.parseDelayMode(
                MarkerFileHelper.readStringFromFile(dir, "subtitle_delay", "")));
        assertEquals(SubtitleDelayMode.AUTO, SubtitlePrefs.parseDelayMode(null));
        assertEquals(SubtitleDelayMode.AUTO, SubtitlePrefs.parseDelayMode("bogus"));

        MarkerFileHelper.writeStringToFile(dir, "subtitle_delay", "long");
        assertEquals(SubtitleDelayMode.LONG, SubtitlePrefs.parseDelayMode(
                MarkerFileHelper.readStringFromFile(dir, "subtitle_delay", "")));
        assertEquals(SubtitleDelayMode.SHORT, SubtitlePrefs.parseDelayMode("short"));
        assertEquals(SubtitleDelayMode.MEDIUM, SubtitlePrefs.parseDelayMode("medium"));
    }

    @Test
    public void delayModesResolveToTheirMilliseconds() {
        assertEquals(600L, SubtitlePrefs.delayMs(SubtitleDelayMode.SHORT));
        assertEquals(1200L, SubtitlePrefs.delayMs(SubtitleDelayMode.MEDIUM));
        assertEquals(2500L, SubtitlePrefs.delayMs(SubtitleDelayMode.LONG));
        // AUTO carries the calibrated default (design §2/L1): equal
        // to MEDIUM today, and the only value calibration may move.
        assertEquals(SubtitlePrefs.AUTO_DELAY_MS,
                SubtitlePrefs.delayMs(SubtitleDelayMode.AUTO));
        assertEquals(1200L, SubtitlePrefs.AUTO_DELAY_MS);
    }
}
