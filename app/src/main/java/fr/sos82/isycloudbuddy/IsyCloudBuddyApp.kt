package fr.sos82.isycloudbuddy

import android.app.Application

class IsyCloudBuddyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        CrashGuard.step(this, "application_oncreate")
    }
}
