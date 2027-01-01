package vicent.Bellver.sshmusic.update

import java.io.File

sealed interface UpdateUiState {
    data object Hidden : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Downloading(
        val release: UpdateRelease,
        val progressPercent: Int?
    ) : UpdateUiState

    data class ReadyToInstall(
        val release: UpdateRelease,
        val apkFile: File
    ) : UpdateUiState

    data class PermissionRequired(
        val release: UpdateRelease,
        val apkFile: File
    ) : UpdateUiState

    data class Failed(val message: String) : UpdateUiState

    val isBusy: Boolean
        get() = this is Checking || this is Downloading
}
