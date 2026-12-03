package com.crowleysimon.rss.testing

import android.app.Activity
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Sends a key press through the REAL `Activity.dispatchKeyEvent` path.
 *
 * Returns whether the app CONSUMED the ACTION_DOWN, which is the family's global-key
 * contract: Call, `*` and `#` are consumed so the platform never acts on them, while
 * Back's own value is always true and its *consequence* is what a test asserts.
 * Ignoring the result is allowed, but a test that *claims* consumption must assert it.
 */
fun Activity.dispatchKey(keyCode: Int, repeatCount: Int = 0): Boolean {
    val consumed = dispatchKeyDown(keyCode, repeatCount)
    dispatchKeyUp(keyCode, repeatCount)
    return consumed
}

/**
 * One `ACTION_DOWN` of a held key, returning whether the app consumed it. The
 * single release that ends the hold is [dispatchKeyUp].
 */
fun Activity.dispatchKeyDown(keyCode: Int, repeatCount: Int): Boolean {
    val downTime = SystemClock.uptimeMillis()
    return dispatchKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keyCode, repeatCount))
}

/** The one `ACTION_UP` that ends a held key. */
fun Activity.dispatchKeyUp(keyCode: Int, repeatCount: Int) {
    val downTime = SystemClock.uptimeMillis()
    dispatchKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_UP, keyCode, repeatCount))
}

/**
 * The press must be consumed, so the platform does not act on it.
 *
 * There is deliberately no `assertNotConsumed`: the Activity boundary reports Back as
 * consumed family-wide, so a non-consumption assertion can never hold.
 */
fun assertConsumed(consumed: Boolean, what: String) {
    org.junit.Assert.assertTrue("$what must be consumed", consumed)
}
