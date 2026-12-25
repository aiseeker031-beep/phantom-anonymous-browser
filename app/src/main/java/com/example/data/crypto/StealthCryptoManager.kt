package com.example.data.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.model.ProfileSecrets
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware-backed AndroidKeyStore AES-256-GCM encryption for local profile secrets
 * plus PBKDF2-HMAC-SHA256 derived E2EE encryption for cross-device cloud vault sync.
 */
class StealthCryptoManager(context: Context) {

    private val appContext = context.applicationContext
    private val profilesRootDir: File = File(appContext.filesDir, "phantom_profiles").apply { mkdirs() }
    private val secureRandom = SecureRandom()

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encryptLocal(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
            "v1:ks:${Base64.encodeToString(combined, Base64.NO_WRAP)}"
        } catch (_: Exception) {
            ""
        }
    }

    fun decryptLocal(encoded: String): String {
        if (encoded.isBlank() || !encoded.startsWith("v1:ks:")) return ""
        return try {
            val combined = Base64.decode(encoded.removePrefix("v1:ks:"), Base64.NO_WRAP)
            if (combined.size <= GCM_IV_LEN) return ""
            val iv = combined.copyOfRange(0, GCM_IV_LEN)
            val ciphertext = combined.copyOfRange(GCM_IV_LEN, combined.size)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * End-to-end encryption using user-controlled passphrase (or UID-bound fallback) via PBKDF2 + AES-256-GCM.
     */
    fun encryptForCloud(plaintext: String, passphrase: String): String {
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(GCM_IV_LEN).also { secureRandom.nextBytes(it) }
        val key = deriveAesKey(passphrase, salt)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val payload = ByteArray(salt.size + iv.size + ciphertext.size)
        System.arraycopy(salt, 0, payload, 0, salt.size)
        System.arraycopy(iv, 0, payload, salt.size, iv.size)
        System.arraycopy(ciphertext, 0, payload, salt.size + iv.size, ciphertext.size)
        return "v1:e2ee:${Base64.encodeToString(payload, Base64.NO_WRAP)}"
    }

    fun decryptFromCloud(encoded: String, passphrase: String): String? {
        if (!encoded.startsWith("v1:e2ee:")) return null
        return try {
            val payload = Base64.decode(encoded.removePrefix("v1:e2ee:"), Base64.NO_WRAP)
            if (payload.size <= 16 + GCM_IV_LEN) return null
            val salt = payload.copyOfRange(0, 16)
            val iv = payload.copyOfRange(16, 16 + GCM_IV_LEN)
            val ciphertext = payload.copyOfRange(16 + GCM_IV_LEN, payload.size)
            val key = deriveAesKey(passphrase, salt)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun encryptSecrets(secrets: ProfileSecrets, passphrase: String): String {
        val json = JSONObject().apply {
            put("proxyUsername", secrets.proxyUsername)
            put("proxyPassword", secrets.proxyPassword)
            put("sessionNotes", secrets.sessionNotes)
            put("cookiesJson", secrets.cookiesJson)
        }.toString()
        return encryptForCloud(json, passphrase)
    }

    fun decryptSecrets(encoded: String, passphrase: String): ProfileSecrets {
        val raw = decryptFromCloud(encoded, passphrase) ?: return ProfileSecrets()
        return try {
            val obj = JSONObject(raw)
            ProfileSecrets(
                proxyUsername = obj.optString("proxyUsername", ""),
                proxyPassword = obj.optString("proxyPassword", ""),
                sessionNotes = obj.optString("sessionNotes", ""),
                cookiesJson = obj.optString("cookiesJson", "[]")
            )
        } catch (_: Exception) {
            ProfileSecrets()
        }
    }

    // --- Strictly Isolated Per-Profile Local Storage Partition ---

    private fun safeProfileDir(profileId: String): File {
        val cleanId = profileId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "default" }
        val resolved = File(profilesRootDir, cleanId).canonicalFile
        val rootCanonical = profilesRootDir.canonicalPath + File.separator
        require(resolved.path.startsWith(rootCanonical)) { "Invalid profile storage path" }
        if (!resolved.exists()) resolved.mkdirs()
        return resolved
    }

    fun saveIsolatedCookieSnapshot(profileId: String, cookiesJson: String) {
        val file = File(safeProfileDir(profileId), "cookies.enc")
        file.writeText(encryptLocal(cookiesJson))
    }

    fun loadIsolatedCookieSnapshot(profileId: String): String {
        val file = File(safeProfileDir(profileId), "cookies.enc")
        if (!file.exists()) return "[]"
        return decryptLocal(file.readText()).ifBlank { "[]" }
    }

    fun saveIsolatedLocalStorage(profileId: String, storageJson: String) {
        val file = File(safeProfileDir(profileId), "localstorage.enc")
        file.writeText(encryptLocal(storageJson))
    }

    fun loadIsolatedLocalStorage(profileId: String): String {
        val file = File(safeProfileDir(profileId), "localstorage.enc")
        if (!file.exists()) return "{}"
        return decryptLocal(file.readText()).ifBlank { "{}" }
    }

    fun purgeProfileStorage(profileId: String) {
        safeProfileDir(profileId).deleteRecursively()
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 65_536, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "phantom_stealth_master_aes256"
        const val AES_GCM_TRANSFORM = "AES/GCM/NoPadding"
        const val GCM_IV_LEN = 12
        const val GCM_TAG_BITS = 128
    }
}
