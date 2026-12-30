package com.zequi.chargedisplay

import android.service.notification.NotificationListenerService

/** Does nothing itself. Android only lets an app see what's playing if it has notification access. */
class MediaListener : NotificationListenerService()
