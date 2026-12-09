package dev.notune.transcribe;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SettingsTabsTest {

    @Test
    public void defaultTabIsAppearance() {
        assertEquals(SettingsTabs.Tab.APPEARANCE, SettingsTabs.DEFAULT);
        assertEquals(SettingsTabs.Tab.APPEARANCE, SettingsTabs.fromOrdinal(0));
    }

    @Test
    public void thereAreFiveTabsInOrder() {
        SettingsTabs.Tab[] tabs = SettingsTabs.Tab.values();
        assertEquals(5, tabs.length);
        assertEquals(SettingsTabs.Tab.APPEARANCE, tabs[0]);
        assertEquals(SettingsTabs.Tab.VOICE, tabs[1]);
        assertEquals(SettingsTabs.Tab.SUBTITLES, tabs[2]);
        assertEquals(SettingsTabs.Tab.AI, tabs[3]);
        assertEquals(SettingsTabs.Tab.GENERAL, tabs[4]);
    }

    @Test
    public void unknownOrdinalFallsBackToDefault() {
        assertEquals(SettingsTabs.DEFAULT, SettingsTabs.fromOrdinal(-1));
        assertEquals(SettingsTabs.DEFAULT, SettingsTabs.fromOrdinal(5));
        assertEquals(SettingsTabs.DEFAULT, SettingsTabs.fromOrdinal(99));
    }

    @Test
    public void everyTabHasCardsAndEachCardBelongsToExactlyOneTab() {
        Set<Integer> seen = new HashSet<>();
        int total = 0;
        for (SettingsTabs.Tab tab : SettingsTabs.Tab.values()) {
            assertTrue(tab.cardIds.length > 0);
            for (int cardId : tab.cardIds) {
                assertTrue("card " + cardId + " in two tabs", seen.add(cardId));
                total++;
            }
        }
        // The ten settings cards of activity_main.xml, home cards excluded.
        assertEquals(10, total);
    }

    @Test
    public void everyTabHasADistinctTitle() {
        Set<Integer> titles = new HashSet<>();
        for (SettingsTabs.Tab tab : SettingsTabs.Tab.values()) {
            assertTrue(titles.add(tab.titleRes));
        }
        assertEquals(5, titles.size());
    }
}
