package com.gimw.arco

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.gimw.arco.ui.login.AppGate
import com.gimw.arco.ui.navigation.LocalMyScreen
import com.gimw.arco.ui.screens.my.MyScreen
import com.gimw.arco.ui.theme.ArcoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ArcoTheme {
                // 🔴 W5d：ArcoNavHost 已在共享层，但「我的」页仍留在 :app（heat 链路归 W5e）⇒ 由壳注入槽位。
                CompositionLocalProvider(
                    LocalMyScreen provides { onAbout -> MyScreen(onAbout = onAbout) },
                ) {
                    AppGate()
                }
            }
        }
    }
}
