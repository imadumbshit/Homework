package com.screenlens.desktop

import com.screenlens.ai.domain.model.AppSettings

/**
 * Trung tâm khai báo phiên bản & khả năng của ScreenLens AI PC Desktop.
 * Đồng bộ với AppCapabilities trên Android để chuẩn bị cho lộ trình v1.2 (tự luận).
 */
object DesktopCapabilities {
    const val VERSION_NAME: String = "1.1.0"
    const val VERSION_CODE: Int = 2
    const val SUPPORTS_MULTIPLE_CHOICE_FILL: Boolean = true
    const val SUPPORTS_TRUE_FALSE_FILL: Boolean = true
    const val SUPPORTS_SHORT_ANSWER_FILL: Boolean = false
    const val SUPPORTS_FULL_AUTOMATION: Boolean = true

    val settingsSchemaVersion: Int get() = AppSettings.CURRENT_SETTINGS_SCHEMA_VERSION
}
