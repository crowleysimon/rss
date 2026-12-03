package com.crowleysimon.rss.settings

enum class NotificationToggle {
    Disable,
    Enable,
    RequestPermission,
    OpenSystemSettings,
}

object NotificationPermissionPolicy {
    fun shouldRequestOnSubscribe(granted: Boolean, prompted: Boolean): Boolean = !granted && !prompted

    fun toggleAction(enabled: Boolean, granted: Boolean, prompted: Boolean): NotificationToggle = when {
        enabled -> NotificationToggle.Disable
        !granted && !prompted -> NotificationToggle.RequestPermission
        !granted -> NotificationToggle.OpenSystemSettings
        else -> NotificationToggle.Enable
    }
}
