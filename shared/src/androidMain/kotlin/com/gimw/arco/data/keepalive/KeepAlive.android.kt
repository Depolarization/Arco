package com.gimw.arco.data.keepalive

import com.gimw.arco.platform.appContextOf

internal actual fun scheduleKeepAlive() = KeepAliveSchedule.schedule(appContextOf(null))

internal actual fun cancelKeepAlive() = KeepAliveSchedule.cancel(appContextOf(null))
