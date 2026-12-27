package com.tml.pockethoster

import android.app.Application

class PocketHosterApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppStrings.install(this)
        SharedTextAndroid.install()
    }
}
