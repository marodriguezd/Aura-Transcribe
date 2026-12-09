package dev.notune.transcribe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

/** Pure-logic tests for the bottom-navigation destinations (feat/bottom-nav). */
public class MainDestinationsTest {

    @Test
    public void defaultIsHome() {
        assertEquals(MainDestinations.Destination.HOME, MainDestinations.DEFAULT);
        assertEquals(MainDestinations.Destination.HOME,
                MainDestinations.fromOrdinal(0));
    }

    @Test
    public void destinationsInNavOrder() {
        MainDestinations.Destination[] destinations =
                MainDestinations.Destination.values();
        assertEquals(4, destinations.length);
        assertEquals(MainDestinations.Destination.HOME, destinations[0]);
        assertEquals(MainDestinations.Destination.DICTIONARY, destinations[1]);
        assertEquals(MainDestinations.Destination.STYLE, destinations[2]);
        assertEquals(MainDestinations.Destination.SETTINGS, destinations[3]);
    }

    @Test
    public void unknownOrdinalFallsBackToHome() {
        assertEquals(MainDestinations.DEFAULT, MainDestinations.fromOrdinal(-1));
        assertEquals(MainDestinations.DEFAULT, MainDestinations.fromOrdinal(4));
        assertEquals(MainDestinations.DEFAULT, MainDestinations.fromOrdinal(99));
    }

    @Test
    public void menuItemIdsResolve() {
        for (MainDestinations.Destination destination
                : MainDestinations.Destination.values()) {
            assertEquals(destination,
                    MainDestinations.fromMenuItemId(destination.menuItemId));
        }
        assertEquals(MainDestinations.DEFAULT,
                MainDestinations.fromMenuItemId(0));
    }

    @Test
    public void everyDestinationHasItsOwnScrollView() {
        Set<Integer> scrollViews = new HashSet<>();
        for (MainDestinations.Destination destination
                : MainDestinations.Destination.values()) {
            assertTrue(scrollViews.add(destination.scrollViewId));
        }
    }

    @Test
    public void labelsAndIconsAreDistinct() {
        Set<Integer> titles = new HashSet<>();
        Set<Integer> icons = new HashSet<>();
        for (MainDestinations.Destination destination
                : MainDestinations.Destination.values()) {
            assertTrue(titles.add(destination.titleRes));
            assertTrue(icons.add(destination.iconRes));
        }
    }

    @Test
    public void everyContentViewBelongsToExactlyOneDestination() {
        Set<Integer> seen = new HashSet<>();
        int total = 0;
        for (MainDestinations.Destination destination
                : MainDestinations.Destination.values()) {
            assertTrue(destination.contentIds.length > 0);
            for (int contentId : destination.contentIds) {
                assertTrue(seen.add(contentId));
                total++;
            }
        }
        assertEquals(3 + 1 + 3 + 9, total);
        assertNotEquals(0, total);
    }
}
