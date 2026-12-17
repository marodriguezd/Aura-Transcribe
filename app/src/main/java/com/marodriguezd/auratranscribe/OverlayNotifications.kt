package com.marodriguezd.auratranscribe

/** Content of the floating pill's ongoing notification. */
object OverlayNotifications {

    @JvmStatic
    fun bodyRes(snoozed: Boolean): Int {
        return if (snoozed) {
            R.string.floating_notification_hidden_body
        } else {
            R.string.floating_service_description
        }
    }

    @JvmStatic
    fun showsShowAction(snoozed: Boolean): Boolean {
        return snoozed
    }
}
