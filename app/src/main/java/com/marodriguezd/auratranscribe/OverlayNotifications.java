package com.marodriguezd.auratranscribe;

/** Content of the floating pill's ongoing notification. */
final class OverlayNotifications {
    private OverlayNotifications() {}

    static int bodyRes(boolean snoozed) {
        return snoozed
                ? R.string.floating_notification_hidden_body
                : R.string.floating_service_description;
    }

    static boolean showsShowAction(boolean snoozed) { return snoozed; }
}
