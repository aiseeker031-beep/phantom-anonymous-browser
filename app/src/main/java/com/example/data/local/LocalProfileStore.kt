package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.data.crypto.StealthCryptoManager
import com.example.data.model.BrowserBookmark
import com.example.data.model.BrowserProfile
import com.example.data.model.FingerprintConfig
import com.example.data.model.NetworkMaskConfig
import com.example.data.model.OsPreset
import com.example.data.model.ProfileExtension
import com.example.data.model.SyncedTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Hardware-keystore AES-256-GCM encrypted local store for anonymous browser profiles,
 * allowing Phantom to launch directly into the browser without requiring any sign-in.
 */
class LocalProfileStore(
    context: Context,
    private val cryptoManager: StealthCryptoManager
) {
    private val storeFile: File = File(context.applicationContext.filesDir, "phantom_local_profiles.enc")

    fun loadProfilesSync(): List<BrowserProfile> {
        return try {
            if (!storeFile.exists()) return listOf(defaultLocalProfile())
            val encrypted = storeFile.readText()
            val rawJson = cryptoManager.decryptLocal(encrypted)
            if (rawJson.isBlank()) return listOf(defaultLocalProfile())
            val arr = JSONArray(rawJson)
            val result = mutableListOf<BrowserProfile>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result.add(jsonToProfile(obj))
            }
            result.ifEmpty { listOf(defaultLocalProfile()) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load local encrypted profiles; restoring default", e)
            listOf(defaultLocalProfile())
        }
    }

    suspend fun saveProfiles(profiles: List<BrowserProfile>) = withContext(Dispatchers.IO) {
        try {
            val arr = JSONArray()
            profiles.forEach { arr.put(profileToJson(it)) }
            val encrypted = cryptoManager.encryptLocal(arr.toString())
            if (encrypted.isNotBlank()) {
                storeFile.writeText(encrypted)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save local encrypted profiles", e)
        }
    }

    private fun defaultLocalProfile(): BrowserProfile = BrowserProfile(
        id = "local_default",
        ownerId = LOCAL_OWNER_ID,
        name = "Stealth Default",
        groupName = "Core",
        tags = listOf("default", "anonymous")
    )

    private fun profileToJson(profile: BrowserProfile): JSONObject {
        return JSONObject().apply {
            put("id", profile.id.ifBlank { "local_${System.currentTimeMillis()}" })
            put("name", profile.name)
            put("groupName", profile.groupName)
            put("tags", JSONArray(profile.tags))
            put("osTarget", profile.osPresetEnum.name)
            put("adBlockEnabled", profile.adBlockEnabled)
            put("encryptedSecrets", profile.encryptedSecrets)
            put("fingerprint", JSONObject(profile.fingerprintConfig.toMap()))
            put("network", JSONObject(profile.networkConfig.toMap()))
            put("extensions", JSONArray().apply {
                profile.extensionList.forEach { put(JSONObject(it.toMap())) }
            })
            put("bookmarks", JSONArray().apply {
                profile.bookmarkList.forEach { put(JSONObject(it.toMap())) }
            })
            put("openTabs", JSONArray().apply {
                profile.syncedTabList.forEach { put(JSONObject(it.toMap())) }
            })
        }
    }

    private fun jsonToProfile(obj: JSONObject): BrowserProfile {
        val tagsArr = obj.optJSONArray("tags")
        val tags = mutableListOf<String>()
        if (tagsArr != null) {
            for (i in 0 until tagsArr.length()) {
                val t = tagsArr.optString(i, "")
                if (t.isNotBlank()) tags.add(t)
            }
        }

        val fpMap = jsonObjectToMap(obj.optJSONObject("fingerprint"))
        val netMap = jsonObjectToMap(obj.optJSONObject("network"))

        val extArr = obj.optJSONArray("extensions")
        val extensions = if (extArr != null) {
            (0 until extArr.length()).mapNotNull { idx ->
                extArr.optJSONObject(idx)?.let { ProfileExtension.fromMap(jsonObjectToMap(it)).toMap() }
            }
        } else {
            ProfileExtension.builtInCatalog.map { it.toMap() }
        }

        val bmArr = obj.optJSONArray("bookmarks")
        val bookmarks = if (bmArr != null && bmArr.length() > 0) {
            (0 until bmArr.length()).mapNotNull { idx ->
                bmArr.optJSONObject(idx)?.let { BrowserBookmark.fromMap(jsonObjectToMap(it)).toMap() }
            }
        } else {
            BrowserProfile.defaultBookmarks().map { it.toMap() }
        }

        val tabsArr = obj.optJSONArray("openTabs")
        val openTabs = if (tabsArr != null && tabsArr.length() > 0) {
            (0 until tabsArr.length()).mapNotNull { idx ->
                tabsArr.optJSONObject(idx)?.let { SyncedTab.fromMap(jsonObjectToMap(it)).toMap() }
            }
        } else {
            listOf(SyncedTab("tab_home", "New Tab", "about:blank").toMap())
        }

        val os = OsPreset.fromRaw(obj.optString("osTarget"))
        return BrowserProfile(
            id = obj.optString("id", "local_default").ifBlank { "local_default" },
            ownerId = LOCAL_OWNER_ID,
            name = obj.optString("name", "Stealth Default"),
            groupName = obj.optString("groupName", "Core"),
            tags = tags.ifEmpty { listOf("anonymous") },
            osTarget = os.name,
            fingerprint = if (fpMap.isNotEmpty()) FingerprintConfig.fromMap(fpMap).toMap() else FingerprintConfig().toMap(),
            network = if (netMap.isNotEmpty()) NetworkMaskConfig.fromMap(netMap).toMap() else NetworkMaskConfig().toMap(),
            adBlockEnabled = obj.optBoolean("adBlockEnabled", true),
            extensions = extensions,
            bookmarks = bookmarks,
            openTabs = openTabs,
            encryptedSecrets = obj.optString("encryptedSecrets", "")
        )
    }

    private fun jsonObjectToMap(obj: JSONObject?): Map<String, Any?> {
        if (obj == null) return emptyMap()
        val map = mutableMapOf<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.opt(k)
            if (v != JSONObject.NULL) {
                map[k] = v
            }
        }
        return map
    }

    private companion object {
        const val TAG = "LocalProfileStore"
        const val LOCAL_OWNER_ID = "local_anonymous"
    }
}
