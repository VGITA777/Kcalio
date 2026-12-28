package com.kcalio.app

import android.app.Application
import com.kcalio.app.di.AppContainer

class KcalioApplication : Application() {

    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this).also { container ->
            container.initializeAsync()
        }
    }
}
