package com.project.autoledger

import android.app.Application

class ChagokApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Period.init(this)
        ThemePref.init(this)
    }
}