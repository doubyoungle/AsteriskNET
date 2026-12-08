// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import features.network.NetworkStatusScreen
import ui.AsteriskNetTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AsteriskNetTheme {
                NetworkStatusScreen()
            }
        }
    }
}
