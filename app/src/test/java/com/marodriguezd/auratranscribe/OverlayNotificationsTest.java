package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayNotificationsTest {

    @Test
    public void aRunningPillDescribesTheService() {
        assertEquals(R.string.floating_service_description,
                OverlayNotifications.bodyRes(false));
    }

    @Test
    public void aSnoozedPillSaysItIsHidden() {
        assertEquals(R.string.floating_notification_hidden_body,
                OverlayNotifications.bodyRes(true));
    }

    @Test
    public void onlyASnoozedPillOffersTheWayBack() {
        assertTrue(OverlayNotifications.showsShowAction(true));
        assertFalse(OverlayNotifications.showsShowAction(false));
    }
}
