// 关于页（规格 §8.5.3，照抄 GIGI 六段式、去掉 i18n / 更新检查）：
// ①软件 ②版本 ③提示 ④数据与隐私 ⑤致谢 ⑥反馈。
// 第 6 段 🔴 必须用系统浏览器 ACTION_VIEW 打开用户 B 站主页（禁内嵌 WebView）；
// 无浏览器（ActivityNotFoundException）时用 Snackbar 提示 W-29，不崩、不静默失败。
// D-15 安全等级在第 ④ 段如实写明：账号隔离，不是强安全边界。
package com.gimw.arco.ui.about

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gimw.arco.BuildConfig
import com.gimw.arco.R
import kotlinx.coroutines.launch

// 常量见规格 §12.8 / §8.5.3（D-10 已裁决：用户 B 站主页）
private const val ARCO_FEEDBACK_URL = "https://space.bilibili.com/560719483"

@Composable
fun AboutScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val noBrowser = stringResource(R.string.about_no_browser)

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // ① 软件
            SectionTitle(stringResource(R.string.about_section_software))
            Body(stringResource(R.string.about_software_desc))

            // ② 版本
            SectionTitle(stringResource(R.string.about_section_version))
            Body(
                stringResource(
                    R.string.about_version_line,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                ),
            )
            Body(stringResource(R.string.about_build_type, BuildConfig.BUILD_TYPE))

            // ③ 提示（W-02/W-03 同源口径）
            SectionTitle(stringResource(R.string.about_section_tips))
            Body(stringResource(R.string.about_tip_30d))
            Body(stringResource(R.string.about_tip_regular))

            // ④ 数据与隐私（含 D-15 安全等级，🔴 必须如实写）
            SectionTitle(stringResource(R.string.about_section_data))
            Body(stringResource(R.string.about_data_source))
            Body(stringResource(R.string.about_data_storage))
            Body(stringResource(R.string.about_data_credential))
            Body(stringResource(R.string.about_data_avatar))
            Body(stringResource(R.string.about_data_avatar_placeholder))
            Body(stringResource(R.string.about_data_security))

            // ⑤ 致谢
            SectionTitle(stringResource(R.string.about_section_thanks))
            Body(stringResource(R.string.about_thanks))

            // ⑥ 反馈：可点击行（主 W-27 / 副 W-28）
            SectionTitle(stringResource(R.string.about_section_feedback))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (!startViewIntent(context, ARCO_FEEDBACK_URL)) {
                            scope.launch { snackbarHostState.showSnackbar(noBrowser) }
                        }
                    }
                    .padding(vertical = 12.dp),
            ) {
                Text(
                    stringResource(R.string.about_feedback_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.about_feedback_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }
}

// 用系统浏览器打开；无可用浏览器时返回 false，由调用方提示 W-29
private fun startViewIntent(context: Context, url: String): Boolean = try {
    context.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
    true
} catch (e: ActivityNotFoundException) {
    false
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun Body(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}
