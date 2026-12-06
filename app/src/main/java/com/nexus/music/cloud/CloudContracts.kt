package com.nexus.music.cloud

/**
 * Stable identifiers for the cloud services supported by Nexus Music.
 * Provider implementations are added independently so one service cannot
 * break the others.
 */
enum class CloudProviderId(val displayName: String) {
    GOOGLE_DRIVE("Google Drive"),
    ONE_DRIVE("OneDrive"),
    DROPBOX("Dropbox"),
    MEGA("MEGA")
}

enum class CloudConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    NEEDS_REAUTHENTICATION,
    ERROR
}

data class CloudAccount(
    val id: String,
    val provider: CloudProviderId,
    val displayName: String,
    val email: String? = null,
    val status: CloudConnectionStatus = CloudConnectionStatus.DISCONNECTED
)

data class CloudFile(
    val id: String,
    val provider: CloudProviderId,
    val accountId: String,
    val name: String,
    val mimeType: String?,
    val sizeBytes: Long?,
    val modifiedAtEpochMillis: Long?,
    val parentId: String?,
    val isFolder: Boolean
)

data class CloudFilePage(
    val files: List<CloudFile>,
    val nextPageToken: String? = null
)

/**
 * A provider may expose a streamable URL or require a temporary local copy.
 * The player layer decides how to consume the source.
 */
sealed interface CloudPlaybackSource {
    data class StreamUrl(
        val url: String,
        val headers: Map<String, String> = emptyMap()
    ) : CloudPlaybackSource

    data class TemporaryDownload(
        val file: CloudFile
    ) : CloudPlaybackSource
}

/**
 * Provider contract. Implementations own OAuth, paging and service-specific
 * HTTP details. They must never persist raw passwords.
 */
interface CloudProvider {
    val id: CloudProviderId

    suspend fun listFiles(
        account: CloudAccount,
        parentId: String? = null,
        pageToken: String? = null,
        searchQuery: String? = null
    ): CloudFilePage

    suspend fun getPlaybackSource(
        account: CloudAccount,
        file: CloudFile
    ): CloudPlaybackSource

    suspend fun disconnect(account: CloudAccount)
}

/**
 * Persistence boundary for account metadata. Token storage is deliberately
 * separate and must be encrypted before OAuth providers are enabled.
 */
interface CloudAccountStore {
    suspend fun getAccounts(): List<CloudAccount>
    suspend fun saveAccount(account: CloudAccount)
    suspend fun removeAccount(accountId: String)
}

/**
 * Stores OAuth credentials independently from account metadata.
 * Implementations must encrypt values at rest and must never log them.
 */
interface CloudCredentialStore {
    suspend fun save(accountId: String, credentialName: String, value: String)
    suspend fun get(accountId: String, credentialName: String): String?
    suspend fun remove(accountId: String, credentialName: String)
    suspend fun removeAll(accountId: String)
}
