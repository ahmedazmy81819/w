package com.codewidget.studio.update

import kotlinx.serialization.Serializable

/** Contents of update.json in the GitHub repository. */
@Serializable
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String = "",
    val apkUrl: String,
    val sha256: String = "",
) {
    fun isNewerThan(currentVersionCode: Int): Boolean = versionCode > currentVersionCode
}
