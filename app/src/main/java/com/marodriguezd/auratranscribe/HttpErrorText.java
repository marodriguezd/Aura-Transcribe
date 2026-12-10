package com.marodriguezd.auratranscribe;

/** What a provider's HTTP status means for the user. */
final class HttpErrorText {
    private HttpErrorText() {
    }

    static String statusMessage(int code) {
        switch (code) {
            case 400:
                return "bad request (check the model and provider)";
            case 401:
                return "unauthorized (check the API key)";
            case 403:
                return "forbidden (check the API key or account)";
            case 404:
                return "endpoint or model not found";
            case 408:
                return "provider timed out";
            case 429:
                return "provider rate limit or quota exceeded";
            default:
                return "provider rejected the request";
        }
    }

    static String withDetail(String message, String detail) {
        if (detail == null || detail.isEmpty()) return message;
        return message + ": " + detail;
    }

    static String format(int code, String message) {
        return "API Error " + code + ": " + message;
    }
}
