package io.github.hald2020aa.mdm

import android.app.Application

class App : Application() {
    /** Made on first use, so receivers and services share the activity's. */
    val controller: Controller by lazy { Controller(this) }

    override fun onCreate() {
        super.onCreate()
        Notices.createChannels(this)
    }
}

val android.content.Context.controller: Controller get() = (applicationContext as App).controller
