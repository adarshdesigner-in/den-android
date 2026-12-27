package de.pandale.den.android.ssh

import android.content.Context
import android.util.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SshKeyStoreTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences("ssh_keys", Context.MODE_PRIVATE)
    private val legacyPrefs = context.getSharedPreferences("keyguard_keys", Context.MODE_PRIVATE)

    @Before
    fun clearStores() {
        prefs.edit().clear().commit()
        legacyPrefs.edit().clear().commit()
    }

    @After
    fun cleanUp() {
        prefs.edit().clear().commit()
        legacyPrefs.edit().clear().commit()
    }

    @Test
    fun legacyEntriesMigrateToGenericStore() {
        val key = "10.20.30.0:22"
        legacyPrefs.edit()
            .putString("${key}_id", "legacy-key")
            .putString("${key}_description", "OpenKeychain")
            .putString("${key}_type", "ssh-ed25519")
            .putString("${key}_blob", Base64.encodeToString(byteArrayOf(1, 2, 3), Base64.NO_WRAP))
            .putString("${key}_provider_package", "org.sufficientlysecure.keychain")
            .putString("${key}_provider_label", "OpenKeychain")
            .commit()

        val store = SshKeyStore(context)
        val restored = requireNotNull(store.load("10.20.30.0", 22))

        assertEquals("legacy-key", restored.keyId)
        assertEquals("OpenKeychain", restored.providerLabel)
        assertTrue(restored.publicKeyBlob.contentEquals(byteArrayOf(1, 2, 3)))
        assertTrue(prefs.contains("${key}_id"))
        assertTrue(legacyPrefs.all.isEmpty())
    }

    @Test
    fun malformedLegacyEntryIsSkippedDuringMigration() {
        val validKey = "10.20.30.0:22"
        val brokenKey = "10.20.30.1:22"
        legacyPrefs.edit()
            .putString("${brokenKey}_id", "broken-key")
            .putString("${brokenKey}_blob", "a")
            .putString("${validKey}_id", "valid-key")
            .putString("${validKey}_type", "ssh-ed25519")
            .putString(
                "${validKey}_blob",
                Base64.encodeToString(byteArrayOf(7, 8, 9), Base64.NO_WRAP),
            )
            .commit()

        val store = SshKeyStore(context)

        assertNull(store.load("10.20.30.1", 22))
        assertEquals("valid-key", requireNotNull(store.load("10.20.30.0", 22)).keyId)
        assertTrue(prefs.contains("${validKey}_id"))
    }

    @Test
    fun genericEntriesRoundTripAndRemove() {
        val store = SshKeyStore(context)
        val entry = SshKeyEntry(
            keyId = "current-key",
            description = "SSH key app",
            publicKeyType = "ssh-ed25519",
            publicKeyBlob = byteArrayOf(4, 5, 6),
            providerPackage = "com.example.sshkeys",
            providerLabel = "SSH key app",
        )

        store.save("10.20.30.0", 22, entry)
        val restored = requireNotNull(store.load("10.20.30.0", 22))
        assertEquals(entry.keyId, restored.keyId)
        assertEquals(entry.providerPackage, restored.providerPackage)
        assertTrue(entry.publicKeyBlob.contentEquals(restored.publicKeyBlob))
        assertEquals(setOf("10.20.30.0:22"), store.loadAll().keys)

        store.remove("10.20.30.0", 22)
        assertNull(store.load("10.20.30.0", 22))
        assertTrue(store.loadAll().isEmpty())
    }
}
