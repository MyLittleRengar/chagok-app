package com.project.autoledger

import android.app.Application

class ChagokApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ErrorLog.install(this)
        Period.init(this)
        ThemePref.init(this)
        MaskPref.init(this)
        HomePrefs.init(this)
    }
}