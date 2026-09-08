/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 *
 * Feature Module: Domain Layer Models & Registries
 * File: ShutUpAppConfig.kt
 * Description: Domain model and business logic entry for ShutUpAppConfig.kt.
 */

package com.sameerasw.essentials.domain.model

import androidx.annotation.Keep
import com.sameerasw.essentials.domain.diy.Action

data class ShutUpAppConfig(
    val packageName: String,
    val isEnabled: Boolean = true,
    val settings: List<AppSetting> = emptyList(),
    val attemptShizukuRestart: Boolean = false,
    val autoArchive: Boolean = false,
    val restoreKeyboard: Boolean = false,
    // Nullable since Gson leaves it null for configs saved before custom settings existed
    val customSettings: List<ShutUpCustomSetting>? = null,
) {
    val activeCustomSettings: List<ShutUpCustomSetting>
        get() = customSettings.orEmpty().filter { it.isEnabled && it.key.isNotBlank() }
}

@Keep
data class ShutUpCustomSetting(
    val table: Action.SettingsTable = Action.SettingsTable.GLOBAL,
    val key: String = "",
    val valueOnLaunch: String = "",
    val valueOnRestore: String = "",
    val isEnabled: Boolean = true,
)

val ShutUpAppConfig.disableDevOptions: Boolean
    get() = settings.any { it.key == "development_settings_enabled" && it.enabled }

val ShutUpAppConfig.disableUsbDebugging: Boolean
    get() = settings.any { it.key == "adb_enabled" && it.enabled }

val ShutUpAppConfig.disableWirelessDebugging: Boolean
    get() = settings.any { it.key == "adb_wifi_enabled" && it.enabled }

val ShutUpAppConfig.disableAccessibility: Boolean
    get() = settings.any { it.key == "accessibility_enabled" && it.enabled }

fun ShutUpAppConfig.copy(
    packageName: String = this.packageName,
    isEnabled: Boolean = this.isEnabled,
    attemptShizukuRestart: Boolean = this.attemptShizukuRestart,
    autoArchive: Boolean = this.autoArchive,
    restoreKeyboard: Boolean = this.restoreKeyboard,
    customSettings: List<ShutUpCustomSetting>? = this.customSettings,
    disableDevOptions: Boolean = this.disableDevOptions,
    disableUsbDebugging: Boolean = this.disableUsbDebugging,
    disableWirelessDebugging: Boolean = this.disableWirelessDebugging,
    disableAccessibility: Boolean = this.disableAccessibility
): ShutUpAppConfig {
    val newList = settings.toMutableList()

    fun updateKey(key: String, label: String, enabled: Boolean) {
        val existing = newList.find { it.key == key }
        if (existing != null) {
            newList[newList.indexOf(existing)] = existing.copy(enabled = enabled)
        } else if (enabled) {
            val type = if (key == "accessibility_enabled") "SECURE" else "GLOBAL"
            newList.add(
                AppSetting(
                    label = label,
                    settingType = type,
                    key = key,
                    valueOnLaunch = "0",
                    valueOnRevert = "1",
                    enabled = true
                )
            )
        }
    }

    updateKey("development_settings_enabled", "Hide Developer Options", disableDevOptions)
    updateKey("adb_enabled", "Hide USB Debugging", disableUsbDebugging)
    updateKey("adb_wifi_enabled", "Hide Wireless Debugging", disableWirelessDebugging)
    updateKey("accessibility_enabled", "Hide Accessibility Services", disableAccessibility)

    return ShutUpAppConfig(
        packageName = packageName,
        isEnabled = isEnabled,
        settings = newList,
        attemptShizukuRestart = attemptShizukuRestart,
        autoArchive = autoArchive,
        restoreKeyboard = restoreKeyboard,
        customSettings = customSettings
    )
}

