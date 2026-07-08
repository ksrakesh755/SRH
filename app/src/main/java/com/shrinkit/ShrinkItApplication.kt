package com.shrinkit

import android.app.Application

class ShrinkItApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: ShrinkItApplication
            private set
    }
}
