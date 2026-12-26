package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.crypto.StealthCryptoManager
import com.example.data.local.LocalProfileStore
import com.example.engine.AdBlockEngine
import com.example.engine.FreeVpnProviderEngine
import com.example.ui.browser.PhantomBrowserScreen
import com.example.ui.theme.PhantomTheme
import com.example.ui.viewmodel.BrowserViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PhantomRootApp()
        }
    }
}

@Composable
private fun PhantomRootApp() {
    val viewModel: BrowserViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val crypto = StealthCryptoManager(app)
                BrowserViewModel(
                    localProfileStore = LocalProfileStore(app, crypto),
                    cryptoManager = crypto,
                    vpnEngine = FreeVpnProviderEngine(app, crypto),
                    adBlockEngine = AdBlockEngine()
                )
            }
        }
    )

    val darkTheme by viewModel.darkTheme.collectAsStateWithLifecycle()

    PhantomTheme(darkTheme = darkTheme) {
        PhantomBrowserScreen(viewModel = viewModel)
    }
}
