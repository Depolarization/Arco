// T1a 临时桩，T1d 覆写：仅提供 CompositionLocal 骨架与占位文案，不做真实登录态门控。
package com.gimw.arco.ui.login

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gimw.arco.R

@Composable
fun AppGate() {
    CompositionLocalProvider(
        LocalAccounts provides emptyList(),
        LocalAccountActions provides AccountActions({ _ -> }, { }, { _ -> }),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.appgate_stub))
        }
    }
}
