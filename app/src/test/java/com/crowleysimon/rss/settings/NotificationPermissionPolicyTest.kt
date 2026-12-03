package com.crowleysimon.rss.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPermissionPolicyTest {
    @Test
    fun `subscribe requests only when permission is missing and never prompted`() {
        assertTrue(NotificationPermissionPolicy.shouldRequestOnSubscribe(granted = false, prompted = false))
        assertFalse(NotificationPermissionPolicy.shouldRequestOnSubscribe(granted = true, prompted = false))
        assertFalse(NotificationPermissionPolicy.shouldRequestOnSubscribe(granted = false, prompted = true))
        assertFalse(NotificationPermissionPolicy.shouldRequestOnSubscribe(granted = true, prompted = true))
    }

    @Test
    fun `toggle disables when notifications are effectively on`() {
        assertEquals(
            NotificationToggle.Disable,
            NotificationPermissionPolicy.toggleAction(enabled = true, granted = true, prompted = true),
        )
        assertEquals(
            NotificationToggle.Disable,
            NotificationPermissionPolicy.toggleAction(enabled = true, granted = true, prompted = false),
        )
    }

    @Test
    fun `toggle requests once and then opens the system settings`() {
        assertEquals(
            NotificationToggle.RequestPermission,
            NotificationPermissionPolicy.toggleAction(enabled = false, granted = false, prompted = false),
        )
        assertEquals(
            NotificationToggle.OpenSystemSettings,
            NotificationPermissionPolicy.toggleAction(enabled = false, granted = false, prompted = true),
        )
    }

    @Test
    fun `toggle enables when the permission is already held`() {
        assertEquals(
            NotificationToggle.Enable,
            NotificationPermissionPolicy.toggleAction(enabled = false, granted = true, prompted = true),
        )
    }
}
