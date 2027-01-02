package com.anisync.android.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Backup must never carry credentials, even nested in JSON-string prefs. */
class BackupManagerTest {

    @Test
    fun `secret names detected`() {
        assertTrue(BackupManager.isSecretName("access_token"))
        assertTrue(BackupManager.isSecretName("simkl_client_secret"))
        assertTrue(BackupManager.isSecretName("customClientSecret"))
        assertTrue(BackupManager.isSecretName("pkce_verifier"))
        assertFalse(BackupManager.isSecretName("guest_mode_no_anilist"))
        assertFalse(BackupManager.isSecretName("download_root_path"))
    }

    @Test
    fun `nested json secrets scrubbed, other values kept`() {
        val raw = """{"autoSyncProgress":true,"customClientId":"abc","customClientSecret":"shh","nested":{"refreshToken":"x","keep":1}}"""
        val scrubbed = BackupManager.scrubJsonSecrets(raw)
        assertFalse(scrubbed.contains("shh"))
        assertFalse(scrubbed.contains("refreshToken"))
        assertTrue(scrubbed.contains("autoSyncProgress"))
        assertTrue(scrubbed.contains("customClientId"))
        assertTrue(scrubbed.contains("\"keep\""))
    }

    @Test
    fun `plain strings unchanged`() {
        assertEquals("dark", BackupManager.scrubJsonSecrets("dark"))
        assertEquals("/storage/emulated/0/Anisync", BackupManager.scrubJsonSecrets("/storage/emulated/0/Anisync"))
    }
}
