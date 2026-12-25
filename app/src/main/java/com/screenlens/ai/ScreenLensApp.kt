package com.screenlens.ai

import android.app.Application
import com.screenlens.ai.data.local.DataStoreSettingsRepository
import com.screenlens.ai.data.remote.MultiProviderAiClient
import com.screenlens.ai.domain.ai.AiFallbackExecutor
import com.screenlens.ai.domain.repository.SettingsRepository
import com.screenlens.ai.domain.routing.RoutingPolicy

class AppContainer(application: Application) {
    val settingsRepository: SettingsRepository = DataStoreSettingsRepository(application)
    val routingPolicy: RoutingPolicy = RoutingPolicy()
    val aiClient: MultiProviderAiClient = MultiProviderAiClient()
    val fallbackExecutor: AiFallbackExecutor = AiFallbackExecutor(aiClient)
}

class ScreenLensApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
