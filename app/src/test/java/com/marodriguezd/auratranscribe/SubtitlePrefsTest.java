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
}
