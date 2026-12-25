package com.stealthlock.compose

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.stealthlock.compose.data.SecurityRepository

class StealthLockApp : Application() {

    lateinit var securityRepository: SecurityRepository
        private set

    override fun onCreate() {
        super.onCreate()
        securityRepository = SecurityRepository(applicationContext)
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App Lock Guard",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps foreground app protection active"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "stealthlock_monitor_channel"
    }
}
