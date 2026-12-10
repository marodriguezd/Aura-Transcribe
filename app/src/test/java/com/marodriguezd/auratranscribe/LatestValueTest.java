package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class LatestValueTest {

    @Test
    public void onlyTheNewestValueSurvives() {
        LatestValue value = new LatestValue();
        value.set("10,20");
        value.set("30,40");
        assertEquals("30,40", value.take());
    }

    @Test
    public void aTakenValueIsCleared() {
        LatestValue value = new LatestValue();
        value.set("10,20");
        assertEquals("10,20", value.take());
        assertNull(value.take());
    }

    @Test
    public void aValueWrittenAfterATakeIsDelivered() {
        LatestValue value = new LatestValue();
        value.set("1,2");
        value.take();
        value.set("3,4");
        assertEquals("3,4", value.take());
    }
}
