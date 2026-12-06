package com.nexus.music.cloud

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

/**
 * Android Keystore-backed storage for OAuth access/refresh tokens.
 * Only authenticated ciphertext and its random GCM IV are written to
 * SharedPreferences; the AES key never leaves Android Keystore.
 */
class AndroidKeystoreCloudCredentialStore(context: Context) : CloudCredentialStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        SECURE_PREFERENCES,
        Context.MODE_PRIVATE
    )

    @Synchronized
    override suspend fun save(accountId: String, credentialName: String, value: String) {
        require(accountId.isNotBlank()) { "Account ID cannot be blank" }
        require(credentialName.isNotBlank()) { "Credential name cannot be blank" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        val payload = ByteArray(cipher.iv.size + encrypted.size)
        System.arraycopy(cipher.iv, 0, payload, 0, cipher.iv.size)
        System.arraycopy(encrypted, 0, payload, cipher.iv.size, encrypted.size)
        check(preferences.edit().putString(storageKey(accountId, credentialName), Base64.encodeToString(payload, Base64.NO_WRAP)).commit()) {
            "Unable to persist encrypted cloud credential"
        }
    }

    @Synchronized
    override suspend fun get(accountId: String, credentialName: String): String? {
        val encoded = preferences.getString(storageKey(accountId, credentialName), null) ?: return null
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        require(payload.size > IV_LENGTH) { "Stored cloud credential is invalid" }
        val iv = payload.copyOfRange(0, IV_LENGTH)
        val encrypted = payload.copyOfRange(IV_LENGTH, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        return String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    @Synchronized
    override suspend fun remove(accountId: String, credentialName: String) {
        preferences.edit().remove(storageKey(accountId, credentialName)).apply()
    }

    @Synchronized
    override suspend fun removeAll(accountId: String) {
        val prefix = "$KEY_PREFIX${accountId}_"
        preferences.edit().also { editor ->
            preferences.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
        }.apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun storageKey(accountId: String, credentialName: String): String =
        "$KEY_PREFIX${accountId}_$credentialName"

    private companion object {
        const val SECURE_PREFERENCES = "nexus_cloud_secure"
        const val KEY_PREFIX = "credential_"
        const val KEY_ALIAS = "nexus_music_cloud_credentials_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BITS = 128
    }
}

/**
 * Account metadata is stored separately from OAuth secrets. No tokens or
 * passwords are included in this JSON document.
 */
class SharedPreferencesCloudAccountStore(context: Context) : CloudAccountStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        ACCOUNT_PREFERENCES,
        Context.MODE_PRIVATE
    )

    @Synchronized
    override suspend fun getAccounts(): List<CloudAccount> {
        val raw = preferences.getString(ACCOUNTS_KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val provider = CloudProviderId.valueOf(item.getString("provider"))
                    val status = runCatching {
                        CloudConnectionStatus.valueOf(item.optString("status", CloudConnectionStatus.DISCONNECTED.name))
                    }.getOrDefault(CloudConnectionStatus.DISCONNECTED)
                    add(
                        CloudAccount(
                            id = item.getString("id"),
                            provider = provider,
                            displayName = item.optString("displayName", provider.displayName),
                            email = item.optString("email").takeIf { it.isNotBlank() },
                            status = status
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    override suspend fun saveAccount(account: CloudAccount) {
        val accounts = getAccounts().filterNot { it.id == account.id } + account
        val array = JSONArray()
        accounts.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("provider", item.provider.name)
                    .put("displayName", item.displayName)
                    .put("email", item.email)
                    .put("status", item.status.name)
            )
        }
        check(preferences.edit().putString(ACCOUNTS_KEY, array.toString()).commit()) {
            "Unable to persist cloud account metadata"
        }
    }

    @Synchronized
    override suspend fun removeAccount(accountId: String) {
        val array = JSONArray()
        getAccounts().filterNot { it.id == accountId }.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("provider", item.provider.name)
                    .put("displayName", item.displayName)
                    .put("email", item.email)
                    .put("status", item.status.name)
            )
        }
        preferences.edit().putString(ACCOUNTS_KEY, array.toString()).apply()
    }

    private companion object {
        const val ACCOUNT_PREFERENCES = "nexus_cloud_accounts"
        const val ACCOUNTS_KEY = "accounts"
    }
}
