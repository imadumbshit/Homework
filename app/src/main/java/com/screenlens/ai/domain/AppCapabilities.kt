package com.screenlens.ai.domain

import com.screenlens.ai.BuildConfig
import com.screenlens.ai.domain.model.AppSettings

/**
 * Trung tâm khai báo tính năng & phiên bản hiện tại của ScreenLens AI Mobile.
 * Giúp UI, Coordinator và các phiên bản cập nhật sau (v1.2+) đồng bộ khả năng hỗ trợ.
 */
object AppCapabilities {
    const val SUPPORTS_MULTIPLE_CHOICE_FILL: Boolean = true
    const val SUPPORTS_TRUE_FALSE_FILL: Boolean = true
    const val SUPPORTS_SHORT_ANSWER_FILL: Boolean = false
    const val SUPPORTS_FULL_AUTOMATION: Boolean = true

    val versionName: String get() = BuildConfig.VERSION_NAME
    val versionCode: Int get() = BuildConfig.VERSION_CODE
    val settingsSchemaVersion: Int get() = AppSettings.CURRENT_SETTINGS_SCHEMA_VERSION
}
