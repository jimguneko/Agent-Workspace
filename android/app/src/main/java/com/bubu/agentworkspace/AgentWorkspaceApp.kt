package com.bubu.agentworkspace

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Hilt Application. Also the WorkManager Configuration.Provider so the
 * Hilt-injected QueueWorker / BriefingWorker (which take DAOs) can be
 * built by WorkManager. The default WorkManager initializer is removed
 * in AndroidManifest.xml so this configuration is the one used.
 */
@HiltAndroidApp
class AgentWorkspaceApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
