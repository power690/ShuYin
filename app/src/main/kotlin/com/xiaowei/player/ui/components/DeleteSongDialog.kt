package com.xiaowei.player.ui.components

import androidx.compose.runtime.Composable
import com.xiaowei.player.data.Song
import com.xiaowei.player.i18n.Strings

@Composable
fun DeleteSongDialog(
    song: Song,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val isWebDav = song.source == "webdav"
    ConfirmDialog(
        title = Strings.get(if (isWebDav) "song_delete_webdav_title" else "song_delete_title"),
        message = Strings.get(if (isWebDav) "song_delete_webdav_confirm" else "song_delete_local_confirm", song.title),
        confirmText = Strings.get("song_delete_action"),
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}
