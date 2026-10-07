package com.gimw.arco

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.gimw.arco.ui.login.AppGate
import com.gimw.arco.ui.theme.ArcoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ArcoTheme {
                AppGate()
            }
        }
    }
}
