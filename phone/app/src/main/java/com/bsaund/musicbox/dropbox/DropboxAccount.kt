package com.bsaund.musicbox.dropbox

import android.app.Activity
import android.content.Context
import com.bsaund.musicbox.BuildConfig
import com.bsaund.musicbox.library.RemoteFile
import com.dropbox.core.DbxRequestConfig
import com.dropbox.core.android.Auth
import com.dropbox.core.oauth.DbxCredential
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.FileMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Read-only access to Brad's Dropbox /Music folder.
 * Sign-in is OAuth with PKCE (no app secret in the APK) and an offline refresh token,
 * so it stays signed in; the SDK refreshes the short-lived access token itself.
 */
class DropboxAccount(context: Context) {
    val appKey: String = BuildConfig.DROPBOX_APP_KEY
    val hasAppKey: Boolean get() = appKey.isNotBlank()

    private val prefs = context.getSharedPreferences("dropbox", Context.MODE_PRIVATE)
    private val config = DbxRequestConfig.newBuilder("musicbox-phone").build()
    private val _signedIn = MutableStateFlow(loadCredential() != null)
    val signedIn: StateFlow<Boolean> = _signedIn

    private var cachedClient: DbxClientV2? = null

    fun startSignIn(activity: Activity) {
        Auth.startOAuth2PKCE(activity, appKey, config, SCOPES)
    }

    /** Call from onResume after startSignIn; true if a new sign-in finished. */
    fun finishSignIn(): Boolean {
        if (!hasAppKey) return false
        val credential = Auth.getDbxCredential() ?: return false
        prefs.edit().putString("credential", DbxCredential.Writer.writeToString(credential)).apply()
        cachedClient = null
        _signedIn.value = true
        return true
    }

    fun signOut() {
        prefs.edit().remove("credential").apply()
        cachedClient = null
        _signedIn.value = false
    }

    private fun loadCredential(): DbxCredential? =
        prefs.getString("credential", null)?.let { runCatching { DbxCredential.Reader.readFully(it) }.getOrNull() }

    @Synchronized
    private fun client(): DbxClientV2 {
        cachedClient?.let { return it }
        val credential = loadCredential() ?: throw IllegalStateException("Not signed in to Dropbox")
        return DbxClientV2(config, credential).also { cachedClient = it }
    }

    /** Every file under /Music (recursive), with paths relative to /Music. A few paged calls for ~13k files. */
    fun listMusic(): List<RemoteFile> {
        val files = client().files()
        val out = mutableListOf<RemoteFile>()
        var page = files.listFolderBuilder(ROOT).withRecursive(true).withLimit(2000L).start()
        while (true) {
            for (m in page.entries) {
                if (m is FileMetadata) relative(m.pathDisplay)?.let { out += RemoteFile(it, m.size, m.contentHash) }
            }
            if (!page.hasMore) break
            page = files.listFolderContinue(page.cursor)
        }
        return out
    }

    /** Downloads /Music/[path] to [dest] through a temp file, so a cut-off download never looks complete. */
    fun download(path: String, dest: File) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.path + ".part")
        tmp.outputStream().use { out -> client().files().download("$ROOT/$path").use { it.download(out) } }
        if (!tmp.renameTo(dest)) throw IllegalStateException("could not save $dest")
    }

    fun readText(path: String): String? = runCatching {
        val out = ByteArrayOutputStream()
        client().files().download("$ROOT/$path").use { it.download(out) }
        out.toString(Charsets.UTF_8.name())
    }.getOrNull()

    companion object {
        const val ROOT = "/Music"
        val SCOPES = listOf("files.metadata.read", "files.content.read")

        fun relative(pathDisplay: String?): String? {
            if (pathDisplay == null) return null
            val prefix = "$ROOT/"
            return if (pathDisplay.startsWith(prefix, ignoreCase = true)) pathDisplay.substring(prefix.length) else null
        }
    }
}
