package com.dimadesu.lifestreamer.ui

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

fun ComponentActivity.enableEdgeToEdgeForDarkBackground() {
    val darkStyle = SystemBarStyle.dark(Color.TRANSPARENT)
    enableEdgeToEdge(
        statusBarStyle = darkStyle,
        navigationBarStyle = darkStyle
    )
}
