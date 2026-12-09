package com.metrolist.shared.settings

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupSettingsRestoreCompatibilityTest {
    @Test
    fun backupWithRetiredAndUnknownKeysValidatesAndImportsCleanly() {
        val backing = MapSettings()
        val settings = Settings(backing)
        val backup =
            PortableSettings(
                entries =
                    listOf(
                        PortableSetting("dynamicTheme", SettingType.BOOLEAN, "true"),
                        PortableSetting("crossfade_dj_mode", SettingType.BOOLEAN, "true"),
                        PortableSetting("crossfade_skip_album", SettingType.BOOLEAN, "false"),
                        PortableSetting("custom_theme_color_hex", SettingType.STRING, "#FF3366"),
                        PortableSetting("keep_youtube_playlist_offline", SettingType.BOOLEAN, "true"),
                        PortableSetting("backup_downloaded", SettingType.BOOLEAN, "true"),
                        PortableSetting("future_setting_v99", SettingType.STRING, "enabled"),
                        PortableSetting("future_flag_v99", SettingType.BOOLEAN, "false"),
                    ),
            )

        settings.validatePortableSettings(backup)
        settings.importBackupSettings(backup)

        assertTrue(settings.dynamicTheme)
        assertFalse(backing.hasKey("crossfade_dj_mode"))
        assertFalse(backing.hasKey("crossfade_skip_album"))
        assertFalse(backing.hasKey("custom_theme_color_hex"))
        assertFalse(backing.hasKey("keep_youtube_playlist_offline"))
        assertFalse(backing.hasKey("backup_downloaded"))
        assertFalse(backing.hasKey("future_setting_v99"))
        assertFalse(backing.hasKey("future_flag_v99"))
    }

    @Test
    fun backupWithWrongTypeForKnownKeyStillFailsValidation() {
        val settings = Settings(MapSettings())
        val invalid =
            PortableSettings(
                entries =
                    listOf(
                        PortableSetting("dynamicTheme", SettingType.INT, "1"),
                    ),
            )

        val error = assertFailsWith<IllegalArgumentException> { settings.validatePortableSettings(invalid) }
        assertEquals("Invalid backup setting type for dynamicTheme", error.message)
    }
}
