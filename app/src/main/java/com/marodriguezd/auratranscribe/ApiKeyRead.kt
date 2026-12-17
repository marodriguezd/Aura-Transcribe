package com.marodriguezd.auratranscribe

class ApiKeyRead private constructor(
    private val statusValue: Status,
    private val keyValue: String,
) {
    enum class Status {
        LOADED,
        ABSENT,
        UNREADABLE,
    }

    fun status(): Status = statusValue

    fun key(): String = keyValue

    fun hasCredential(): Boolean = statusValue == Status.LOADED

    override fun toString(): String = "ApiKeyRead[$statusValue]"

    companion object {
        private val ABSENT = ApiKeyRead(Status.ABSENT, "")
        private val UNREADABLE = ApiKeyRead(Status.UNREADABLE, "")

        @JvmStatic
        fun loaded(key: String?): ApiKeyRead =
            if (key == null || key.trim().isEmpty()) ABSENT else ApiKeyRead(Status.LOADED, key)

        @JvmStatic
        fun absent(): ApiKeyRead = ABSENT

        @JvmStatic
        fun unreadable(): ApiKeyRead = UNREADABLE
    }
}
