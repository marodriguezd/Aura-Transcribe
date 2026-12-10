package com.marodriguezd.auratranscribe;

public final class ApiKeyRead {
    public enum Status {
        LOADED,

        ABSENT,

        UNREADABLE
    }

    private static final ApiKeyRead ABSENT = new ApiKeyRead(Status.ABSENT, "");
    private static final ApiKeyRead UNREADABLE = new ApiKeyRead(Status.UNREADABLE, "");
    private final Status status;
    private final String key;

    private ApiKeyRead(Status status, String key) {
        this.status = status;
        this.key = key;
    }

    static ApiKeyRead loaded(String key) {
        if (key == null || key.trim().isEmpty()) return ABSENT;
        return new ApiKeyRead(Status.LOADED, key);
    }

    static ApiKeyRead absent() {
        return ABSENT;
    }

    static ApiKeyRead unreadable() {
        return UNREADABLE;
    }

    public Status status() {
        return status;
    }

    public String key() {
        return key;
    }

    public boolean hasCredential() {
        return status == Status.LOADED;
    }

    @Override
    public String toString() {
        return "ApiKeyRead[" + status + "]";
    }
}
