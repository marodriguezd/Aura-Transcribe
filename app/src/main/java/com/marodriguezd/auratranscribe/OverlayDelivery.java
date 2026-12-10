package com.marodriguezd.auratranscribe;

/** Semantics of an accessibility delivery attempt and what the overlay does next. */
final class OverlayDelivery {
    enum Kind {
        INSERTED,

        COPIED,

        FAILED
    }

    enum Status {
        INSERTED,

        COPIED,

        READY
    }

    enum Action {
        CONFIRM,

        CARD_PENDING,

        PILL_PASTE
    }

    private OverlayDelivery() {
    }

    static Status statusFor(Kind kind) {
        if (kind == Kind.COPIED) return Status.COPIED;
        if (kind == Kind.INSERTED) return Status.INSERTED;
        return Status.READY;
    }

    static boolean landed(Kind kind) { return kind == Kind.INSERTED; }

    static boolean offersInsert(Kind kind) { return kind != Kind.INSERTED; }

    static Action afterAttempt(Kind kind, boolean cardVisible) {
        if (kind == Kind.INSERTED) return Action.CONFIRM;
        return cardVisible ? Action.CARD_PENDING : Action.PILL_PASTE;
    }
}
