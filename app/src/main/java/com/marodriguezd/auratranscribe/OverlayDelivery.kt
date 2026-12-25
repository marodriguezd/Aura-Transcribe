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

    /**
     * Whether the arrival of the final text opens the card. A transcript
     * that landed in the field ([Kind.INSERTED]) confirms on the pill
     * itself and never needs the card. A transcript that was copied to
     * the clipboard because accessibility could not insert it
     * ([Kind.COPIED], the no-accessibility case) does not open it
     * either: like the Wispr Flow bubble, the pill returns to standby
     * — the Aura mark plus the copy badge that says a transcript is
     * waiting to be pasted (`OverlayPillPolicy.showsRestingPasteBadge`)
     * — and tapping it pastes. Only a transcript that landed nowhere
     * ([Kind.FAILED]) opens the card on the final text with its Insert
     * action: that is an error, and it needs the explanation and the
     * manual way out the card provides.
     */
    @JvmStatic
    fun opensCardOnFinalText(kind: Kind): Boolean {
        return kind == Kind.FAILED
    }
}
