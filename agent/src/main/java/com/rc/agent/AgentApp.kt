package com.rc.agent

import android.app.Application
import com.google.firebase.FirebaseApp

class AgentApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            FirebaseApp.initializeApp(this)
        } catch (_: Throwable) {}
    }
}
