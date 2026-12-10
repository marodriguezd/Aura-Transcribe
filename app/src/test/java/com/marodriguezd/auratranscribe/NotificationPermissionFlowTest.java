package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pure-logic tests for {@link NotificationPermissionFlow}
 * (feat/app-layer-dedup): the request decision, the denial decision
 * and the pending-start slot shared by the four download screens.
 */
public class NotificationPermissionFlowTest {

    private static final int API_32 = 32;
    private static final int API_33 = 33;

    @Test
    public void noRequestBelowApi33() {
        assertFalse(NotificationPermissionFlow.needsRequest(API_32, false));
        assertFalse(NotificationPermissionFlow.needsRequest(26, false));
    }

    @Test
    public void requestOnApi33PlusOnlyWithoutTheGrant() {
        assertTrue(NotificationPermissionFlow.needsRequest(API_33, false));
        assertTrue(NotificationPermissionFlow.needsRequest(37, false));
        assertFalse(NotificationPermissionFlow.needsRequest(API_33, true));
        assertFalse(NotificationPermissionFlow.needsRequest(37, true));
    }

    @Test
    public void denialOnlyCountsAnExplicitFalseOnApi33Plus() {
        assertTrue(NotificationPermissionFlow.wasDenied(API_33, Boolean.FALSE));
        assertFalse(NotificationPermissionFlow.wasDenied(API_33, Boolean.TRUE));
        // No result entry (pre-33 launches, interrupted requests): not a denial.
        assertFalse(NotificationPermissionFlow.wasDenied(API_33, null));
        assertFalse(NotificationPermissionFlow.wasDenied(API_32, Boolean.FALSE));
    }

    @Test
    public void pendingSlotStartsEmpty() {
        NotificationPermissionFlow flow = new NotificationPermissionFlow();
        assertFalse(flow.hasPending());
        assertNull(flow.takePending());
    }

    @Test
    public void stashedStartIsTakenExactlyOnce() {
        NotificationPermissionFlow flow = new NotificationPermissionFlow();
        Runnable start = () -> { };
        flow.stash(start);
        assertTrue(flow.hasPending());
        assertSame(start, flow.takePending());
        assertFalse(flow.hasPending());
        assertNull(flow.takePending());
    }

    @Test
    public void aSecondStashReplacesTheFirst() {
        NotificationPermissionFlow flow = new NotificationPermissionFlow();
        Runnable first = () -> { };
        Runnable second = () -> { };
        flow.stash(first);
        flow.stash(second);
        assertEquals(second, flow.takePending());
        assertNull(flow.takePending());
    }
}
