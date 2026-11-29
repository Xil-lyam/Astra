package com.xillyam.astra

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class AstraNotif : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try { LireMessages.noter(sbn) } catch (e: Exception) { Journal.erreur("notification", e) }
        if (sbn.packageName != "com.anthropic.claude") return
        if (sbn.isOngoing) return
        if (!ClaudeAppli.enCours) return
        if (sbn.postTime < ClaudeAppli.debutTache) return
        ClaudeAppli.enCours = false
        AstraService.voix?.invoke("Claude a fini.")
    }
}
