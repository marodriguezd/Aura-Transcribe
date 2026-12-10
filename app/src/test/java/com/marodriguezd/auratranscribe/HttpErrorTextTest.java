package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class HttpErrorTextTest {

    @Test
    public void aBadRequestPointsAtTheModelAndProvider() {
        assertEquals("bad request (check the model and provider)",
                HttpErrorText.statusMessage(400));
    }

    @Test
    public void anUnauthorizedStatusPointsAtTheApiKey() {
        assertEquals("unauthorized (check the API key)", HttpErrorText.statusMessage(401));
    }

    @Test
    public void aForbiddenStatusPointsAtTheKeyOrAccount() {
        assertEquals("forbidden (check the API key or account)",
                HttpErrorText.statusMessage(403));
    }

    @Test
    public void aMissingEndpointOrModelIsNamed() {
        assertEquals("endpoint or model not found", HttpErrorText.statusMessage(404));
    }

    @Test
    public void aProviderTimeoutIsNamed() {
        assertEquals("provider timed out", HttpErrorText.statusMessage(408));
    }

    @Test
    public void aRateLimitIsNamed() {
        assertEquals("provider rate limit or quota exceeded",
                HttpErrorText.statusMessage(429));
    }

    @Test
    public void anyOtherStatusIsARejection() {
        assertEquals("provider rejected the request", HttpErrorText.statusMessage(500));
        assertEquals("provider rejected the request", HttpErrorText.statusMessage(418));
    }

    @Test
    public void theStatusPrefixesTheMessage() {
        assertEquals("API Error 401: unauthorized (check the API key)",
                HttpErrorText.format(401, "unauthorized (check the API key)"));
    }

    @Test
    public void detailIsAppendedOnlyWhenPresent() {
        assertEquals("provider rejected the request: bad model",
                HttpErrorText.withDetail("provider rejected the request", "bad model"));
        assertEquals("provider rejected the request",
                HttpErrorText.withDetail("provider rejected the request", ""));
    }
}
