package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.example.core.configureAppCheck
import com.example.service.NotificationHelper
import com.example.ui.RoomLedgerApp
import com.example.ui.theme.RoomLedgerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModel init
        configureAppCheck(this, intent)
        NotificationHelper.ensureChannels(this)

        // STEP 2: Enable full edge-to-edge layout
        enableEdgeToEdge()

        setContent {
            RoomLedgerTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    RoomLedgerApp()
                }
            }
        }
    }
}
