package com.tml.pockethoster

import android.app.Application
import android.content.Context

class PocketHosterApplication : Application() {
    // Every process (UI, :server, :workshop) starts here, so all of them use the chosen language.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        AppStrings.install(this)
        SharedTextAndroid.install()
    }
}
