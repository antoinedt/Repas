package com.antoinedt.dinners

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.antoinedt.dinners.ui.DinnersApp
import com.antoinedt.dinners.ui.DinnersTheme
import com.antoinedt.dinners.update.AppUpdater

class MainActivity : ComponentActivity() {
    private val viewModel: DinnersViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleShare(intent)
        AppUpdater.checkAtLaunch(this)
        setContent {
            DinnersTheme {
                DinnersApp(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.reloadIdea()
        // Back from Android's "install unknown apps" switch: carry on with the update.
        AppUpdater.resumeAfterPermission(this)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_IDEAS, false) == true) viewModel.requestOpenIdeas()
        if (intent?.action == Intent.ACTION_SEND) viewModel.onShared(intent.getStringExtra(Intent.EXTRA_TEXT))
    }

    companion object {
        const val EXTRA_OPEN_IDEAS = "open_ideas"
    }
}
