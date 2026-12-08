/*
 *  openCook
 *  Copyright (C) 2026 olie.xdev <olie.xdeveloper@googlemail.com>
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.food.opencook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.food.opencook.BuildConfig
import com.food.opencook.R
import com.food.opencook.data.update.UpdateChecker
import com.food.opencook.ui.theme.Spacing
import kotlinx.coroutines.launch

/**
 * "Check for updates": asks this fork's own GitHub release (`SNBogdanov/openCook`) whether a
 * newer APK is published, then downloads it and hands it to Android's installer. A dev build
 * also offers "Return to release" when the published version is not newer — the APK is signed
 * with the same key under the same application id, so it installs in place.
 */
@Composable
fun UpdateCheckerRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }
    var releaseOlder by remember { mutableStateOf<String?>(null) }
    var upToDate by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val devBuild = UpdateChecker.isDevBuild
    val updateTitle = stringResource(R.string.update_check_title)
    val installLabel = stringResource(R.string.update_install)
    val cancelLabel = stringResource(R.string.processing_cancel)
    val okLabel = stringResource(R.string.action_ok)
    val checkFailed = stringResource(R.string.update_check_failed)
    val downloadFailed = stringResource(R.string.update_download_failed)
    val installFailed = stringResource(R.string.update_install_failed)

    SettingsRow(
        icon = Icons.Outlined.SystemUpdate,
        title = stringResource(R.string.settings_update_check),
        subtitle = stringResource(R.string.settings_update_subtitle, BuildConfig.VERSION_NAME),
        onClick = {
            checking = true
            scope.launch {
                try {
                    when (val result = UpdateChecker.checkForUpdate(devBuild)) {
                        UpdateChecker.CheckResult.UpToDate -> upToDate = true
                        is UpdateChecker.CheckResult.UpdateAvailable -> update = result.info
                        is UpdateChecker.CheckResult.ReleaseOlder -> releaseOlder = result.version
                    }
                } catch (e: Exception) {
                    error = checkFailed.format(e.message.orEmpty())
                } finally {
                    checking = false
                }
            }
        },
        showChevron = true,
    )

    if (checking) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(updateTitle) },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.update_checking))
                }
            },
            confirmButton = {},
        )
    }

    if (downloading) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.update_downloading)) },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                }
            },
            confirmButton = {},
        )
    }

    if (upToDate) {
        AlertDialog(
            onDismissRequest = { upToDate = false },
            title = { Text(updateTitle) },
            text = { Text(stringResource(R.string.update_up_to_date)) },
            confirmButton = {
                TextButton(onClick = { upToDate = false }) { Text(okLabel) }
            },
        )
    }

    releaseOlder?.let { version ->
        AlertDialog(
            onDismissRequest = { releaseOlder = null },
            title = { Text(updateTitle) },
            text = {
                Text(
                    stringResource(
                        R.string.update_release_older,
                        version,
                        BuildConfig.VERSION_NAME,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { releaseOlder = null }) { Text(okLabel) }
            },
        )
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text(updateTitle) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { error = null }) { Text(okLabel) }
            },
        )
    }

    update?.let { info ->
        AlertDialog(
            onDismissRequest = { update = null },
            title = { Text(updateTitle) },
            text = {
                Text(
                    if (devBuild) {
                        stringResource(R.string.update_return_to_release_message, info.version)
                    } else {
                        stringResource(R.string.update_available_message, info.version)
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        update = null
                        downloading = true
                        scope.launch {
                            val file = try {
                                UpdateChecker.downloadApk(context, info)
                            } catch (e: Exception) {
                                error = downloadFailed.format(e.message.orEmpty())
                                downloading = false
                                return@launch
                            }
                            try {
                                UpdateChecker.install(context, file)
                            } catch (e: Exception) {
                                error = installFailed.format(e.message.orEmpty())
                            } finally {
                                downloading = false
                            }
                        }
                    },
                ) {
                    Text(installLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { update = null }) { Text(cancelLabel) }
            },
        )
    }
}
