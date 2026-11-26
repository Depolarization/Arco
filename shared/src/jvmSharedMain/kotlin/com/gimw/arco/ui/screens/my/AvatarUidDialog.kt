// 头像下载 · UID 输入对话框：filter 与校验**逐字照** GIGI `PlayerQueryDialog.kt`
// （`it.filter(Char::isDigit).take(9)`；仅接受 9 位纯数字，不符合提示且不发请求）。
package com.gimw.arco.ui.screens.my

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun AvatarUidDialog(
    onSubmit: (String) -> Unit,
    onClose: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val invalidUidError = stringResource(Res.string.avatar_dialog_uid_invalid)

    fun submit() {
        val trimmed = text.trim()
        if (trimmed.length != 9 || trimmed.any { !it.isDigit() }) {
            error = invalidUidError
            return
        }
        error = ""
        onSubmit(trimmed)
    }

    AlertDialog(
        onDismissRequest = {
            error = ""
            onClose()
        },
        title = { Text(stringResource(Res.string.avatar_dialog_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it.filter(Char::isDigit).take(9)
                        error = ""
                    },
                    label = { Text(stringResource(Res.string.avatar_dialog_uid_hint)) },
                    singleLine = true,
                    isError = error.isNotEmpty(),
                    supportingText = { if (error.isNotEmpty()) Text(error) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
                Text(stringResource(Res.string.avatar_dialog_action_download))
            }
        },
        dismissButton = {
            TextButton(onClick = {
                error = ""
                onClose()
            }) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}
