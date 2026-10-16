package com.gimw.arco.desktop

import androidx.compose.material3.Text
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import com.gimw.arco.shared.HelloScaffold

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Arco",
        state = WindowState(size = DpSize(420.dp, 900.dp)),
    ) {
        Text("Arco scaffold / ${HelloScaffold.greeting()}")
    }
}
