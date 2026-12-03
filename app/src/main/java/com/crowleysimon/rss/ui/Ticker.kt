package com.crowleysimon.rss.ui

import java.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Emits the current time, re-reading it every [intervalMs].
 *
 * Takes the DI-provided [Clock] so the wall-clock read happens once in the DI
 * module. The s3-injected-clock rule allows it nowhere else, and taking a
 * `() -> Long` would make it easy to pass System::currentTimeMillis back in
 * from a composable, which is what TimelineScreen used to do.
 */
internal fun nowTicker(clock: Clock, intervalMs: Long): Flow<Long> = flow {
    while (true) {
        emit(clock.millis())
        delay(intervalMs)
    }
}
