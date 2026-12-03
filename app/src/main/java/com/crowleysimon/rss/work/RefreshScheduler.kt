package com.crowleysimon.rss.work

interface RefreshScheduler {
    fun schedulePeriodic()
    fun refreshNow()
}
