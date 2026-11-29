package com.branchphotovault

import android.app.Application
import androidx.work.Configuration

class BranchPhotoVaultApplication : Application(), Configuration.Provider, com.phantom.camera.core.CaptureQueueOwner {
    override val persistentCaptureQueue get() = container.captureController.queue

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        persistentCaptureQueue.kick()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(container.workerFactory)
            .build()
}

