package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayDeliveryTest {

    @Test
    public void insertedTextConfirmsAsInserted() {
        assertEquals(OverlayDelivery.Status.INSERTED,
                OverlayDelivery.statusFor(OverlayDelivery.Kind.INSERTED));
    }

    @Test
    public void copiedTextReportsCopied() {
        assertEquals(OverlayDelivery.Status.COPIED,
                OverlayDelivery.statusFor(OverlayDelivery.Kind.COPIED));
    }

    @Test
    public void failedTextFallsBackToReady() {
        assertEquals(OverlayDelivery.Status.READY,
                OverlayDelivery.statusFor(OverlayDelivery.Kind.FAILED));
    }

    @Test
    public void onlyInsertedTextLandsInTheField() {
        assertTrue(OverlayDelivery.landed(OverlayDelivery.Kind.INSERTED));
        assertFalse(OverlayDelivery.landed(OverlayDelivery.Kind.COPIED));
        assertFalse(OverlayDelivery.landed(OverlayDelivery.Kind.FAILED));
    }

    @Test
    public void landedTextNoLongerOffersInsert() {
        assertFalse(OverlayDelivery.offersInsert(OverlayDelivery.Kind.INSERTED));
        assertTrue(OverlayDelivery.offersInsert(OverlayDelivery.Kind.COPIED));
        assertTrue(OverlayDelivery.offersInsert(OverlayDelivery.Kind.FAILED));
    }

    @Test
    public void insertedTextConfirmsWhetherTheCardIsOpenOrClosed() {
        assertEquals(OverlayDelivery.Action.CONFIRM,
                OverlayDelivery.afterAttempt(OverlayDelivery.Kind.INSERTED, true));
        assertEquals(OverlayDelivery.Action.CONFIRM,
                OverlayDelivery.afterAttempt(OverlayDelivery.Kind.INSERTED, false));
    }

    @Test
    public void textThatDidNotLandStaysInTheOpenCard() {
        assertEquals(OverlayDelivery.Action.CARD_PENDING,
                OverlayDelivery.afterAttempt(OverlayDelivery.Kind.COPIED, true));
        assertEquals(OverlayDelivery.Action.CARD_PENDING,
                OverlayDelivery.afterAttempt(OverlayDelivery.Kind.FAILED, true));
    }

    @Test
    public void textThatDidNotLandFallsToTheClosedPill() {
        assertEquals(OverlayDelivery.Action.PILL_PASTE,
                OverlayDelivery.afterAttempt(OverlayDelivery.Kind.COPIED, false));
        assertEquals(OverlayDelivery.Action.PILL_PASTE,
                OverlayDelivery.afterAttempt(OverlayDelivery.Kind.FAILED, false));
    }
}
