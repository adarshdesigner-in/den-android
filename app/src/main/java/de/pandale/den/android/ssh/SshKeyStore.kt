package de.pandale.den.android.ssh

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64

data class SshKeyEntry(
    val keyId: String,
    val description: String,
    val publicKeyType: String,
    val publicKeyBlob: ByteArray,
    val providerPackage: String = "",
    val providerLabel: String = "",
)

class SshKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val legacyPrefs = context.getSharedPreferences(LEGACY_PREFERENCES_NAME, Context.MODE_PRIVATE)

    init {
        migrateLegacyEntries()
    }

    fun save(host: String, port: Int, entry: SshKeyEntry) {
        val key = keyFor(host, port)
        putEntry(prefs.edit(), key, entry).apply()
        removeEntry(legacyPrefs.edit(), key).apply()
    }

    fun load(host: String, port: Int): SshKeyEntry? = readEntry(prefs, keyFor(host, port))

    fun remove(host: String, port: Int) {
        val key = keyFor(host, port)
        removeEntry(prefs.edit(), key).apply()
        removeEntry(legacyPrefs.edit(), key).apply()
    }

    fun loadAll(): Map<String, SshKeyEntry> = readEntries(prefs)

    private fun migrateLegacyEntries() {
        val legacyEntries = readEntries(legacyPrefs)
        if (legacyEntries.isEmpty()) {
            return
        }
        val editor = prefs.edit()
        legacyEntries.forEach { (key, entry) ->
            if (readEntry(prefs, key) == null) {
                putEntry(editor, key, entry)
            }
        }
        editor.apply()
        legacyPrefs.edit().clear().apply()
    }

    private fun putEntry(
        editor: SharedPreferences.Editor,
        key: String,
        entry: SshKeyEntry,
    ): SharedPreferences.Editor = editor
        .putString("${key}_id", entry.keyId)
        .putString("${key}_description", entry.description)
        .putString("${key}_type", entry.publicKeyType)
        .putString(
            "${key}_blob",
            Base64.encodeToString(entry.publicKeyBlob, Base64.NO_WRAP),
        )
        .putString("${key}_provider_package", entry.providerPackage)
        .putString("${key}_provider_label", entry.providerLabel)

    private fun readEntry(prefs: SharedPreferences, key: String): SshKeyEntry? {
        try {
            val keyId = prefs.getString("${key}_id", null) ?: return null
            val blobBase64 = prefs.getString("${key}_blob", null) ?: return null
            return SshKeyEntry(
                keyId = keyId,
                description = prefs.getString("${key}_description", "").orEmpty(),
                publicKeyType = prefs.getString("${key}_type", "").orEmpty(),
                publicKeyBlob = Base64.decode(blobBase64, Base64.NO_WRAP),
                providerPackage = prefs.getString("${key}_provider_package", "").orEmpty(),
                providerLabel = prefs.getString("${key}_provider_label", "").orEmpty(),
            )
        } catch (_: RuntimeException) {
            return null
        }
    }

    private fun readEntries(prefs: SharedPreferences): Map<String, SshKeyEntry> {
        val result = mutableMapOf<String, SshKeyEntry>()
        val hosts = prefs.all.keys
            .filter { it.endsWith("_id") }
            .map { it.removeSuffix("_id") }
            .toSet()
        hosts.forEach { key ->
            readEntry(prefs, key)?.let { result[key] = it }
        }
        return result
    }

    private fun removeEntry(
        editor: SharedPreferences.Editor,
        key: String,
    ): SharedPreferences.Editor = editor
        .remove("${key}_id")
        .remove("${key}_description")
        .remove("${key}_type")
        .remove("${key}_blob")
        .remove("${key}_provider_package")
        .remove("${key}_provider_label")

    private fun keyFor(host: String, port: Int): String = "$host:$port"

    private companion object {
        const val PREFERENCES_NAME = "ssh_keys"
        const val LEGACY_PREFERENCES_NAME = "keyguard_keys"
    }
}
