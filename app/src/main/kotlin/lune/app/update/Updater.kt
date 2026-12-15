package lune.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import lune.app.BuildConfig
import lune.core.store.PlacesStore
import lune.core.update.UpdateCheck
import lune.core.update.UpdateClient
import lune.core.update.UpdateInfo
import java.io.File

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    /** The APK is downloaded and Android's installer was opened (or needs the "install unknown apps" permission). */
    data class ReadyToInstall(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Checks GitHub releases for a newer Lune, downloads it and hands it to Android's package installer. */
class Updater(private val context: Context, private val store: PlacesStore, private val scope: CoroutineScope) {
    private val client = UpdateClient(BuildConfig.LUNE_REPO)
    private val apk = File(context.cacheDir, "updates/lune-update.apk")
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var job: Job? = null

    val currentVersion: String get() = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"

    private fun token(): String? = store.settings.value.githubToken?.takeIf { it.isNotBlank() }

    /** [quiet]: a background check at app start that never shows an error. */
    fun check(quiet: Boolean = false) {
        if (job?.isActive == true) return
        val token = token()
        job = scope.launch {
            if (!quiet) _state.value = UpdateState.Checking
            _state.value = when (val r = client.check(token, BuildConfig.VERSION_CODE)) {
                UpdateCheck.UpToDate -> if (quiet) UpdateState.Idle else UpdateState.UpToDate
                is UpdateCheck.Available -> UpdateState.Available(r.info)
                is UpdateCheck.Failed -> if (quiet) UpdateState.Idle else UpdateState.Failed(r.message)
            }
        }
    }

    /** Downloads [info] and opens the installer. Call from an activity context. */
    fun install(activity: Context, info: UpdateInfo) {
        if (job?.isActive == true) return
        val token = token()
        job = scope.launch {
            _state.value = UpdateState.Downloading(info, 0f)
            val ok = client.download(token, info, apk) { p -> _state.value = UpdateState.Downloading(info, p) }
            if (!ok) {
                _state.value = UpdateState.Failed("The download failed. Try again.")
                return@launch
            }
            _state.value = UpdateState.ReadyToInstall(info)
            openInstaller(activity)
        }
    }

    /** Opens Android's installer for the downloaded APK, or the permission screen if Lune may not install apps yet. */
    fun openInstaller(activity: Context) {
        val pm = context.packageManager
        if (!pm.canRequestPackageInstalls()) {
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        if (!apk.exists()) {
            _state.value = UpdateState.Failed("The download is gone. Check again.")
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        activity.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Removes a downloaded APK once it's installed (the running build is at least as new). */
    fun cleanUp() {
        apk.parentFile?.listFiles()?.forEach { it.delete() }
    }
}
