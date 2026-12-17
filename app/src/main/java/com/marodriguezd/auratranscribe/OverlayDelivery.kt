package com.marodriguezd.auratranscribe

/** Semantics of an accessibility delivery attempt and what the overlay does next. */
object OverlayDelivery {
    enum class Kind {
        INSERTED,

        COPIED,

        FAILED
    }

    enum class Status {
        INSERTED,

        COPIED,

        READY
    }

    enum class Action {
        CONFIRM,

        CARD_PENDING,

        PILL_PASTE
    }

    @JvmStatic
    fun statusFor(kind: Kind): Status {
        if (kind == Kind.COPIED) return Status.COPIED
        if (kind == Kind.INSERTED) return Status.INSERTED
        return Status.READY
    }

    @JvmStatic
    fun landed(kind: Kind): Boolean {
        return kind == Kind.INSERTED
    }

    @JvmStatic
    fun offersInsert(kind: Kind): Boolean {
        return kind != Kind.INSERTED
    }

    @JvmStatic
    fun afterAttempt(kind: Kind, cardVisible: Boolean): Action {
        if (kind == Kind.INSERTED) return Action.CONFIRM
        return if (cardVisible) Action.CARD_PENDING else Action.PILL_PASTE
    }
}
