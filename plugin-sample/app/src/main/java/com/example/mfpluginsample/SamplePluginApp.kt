/*
 * SamplePluginApp.kt —— Application 壳（提供全局 Context 给 Service.Stub）
 */
package com.example.mfpluginsample

import android.app.Application

class SamplePluginApp : Application() {
    companion object {
        lateinit var app: SamplePluginApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        app = this
    }
}
