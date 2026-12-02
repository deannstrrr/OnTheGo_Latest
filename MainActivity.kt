package com.onthego.qc

import android.content.Intent
import android.os.Bundle
import com.onthego.qc.guidance.GuidanceService
import com.onthego.qc.guidance.GuidanceSession
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.onthego.qc.core.theme.OnTheGoTheme
import com.onthego.qc.presentation.navigation.OnTheGoApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleGuidanceIntent(intent)
        setContent {
            OnTheGoTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { OnTheGoApp() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleGuidanceIntent(intent)
    }

    private fun handleGuidanceIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(GuidanceService.EXTRA_OPEN_GUIDANCE, false) == true) GuidanceSession.openRequests.value++
    }
}
