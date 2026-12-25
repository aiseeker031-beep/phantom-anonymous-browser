package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.crypto.StealthCryptoManager
import com.example.data.firebase.PhantomCloudRepository
import com.example.data.local.LocalProfileStore
import com.example.engine.AdBlockEngine
import com.example.engine.FreeProxyVpnManager
import com.example.ui.auth.authStateFlow
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.auth.signOutUser
import com.example.ui.browser.PhantomBrowserScreen
import com.example.ui.theme.PhantomTheme
import com.example.ui.viewmodel.BrowserViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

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
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    // Launch directly into the anonymous browser without any Google Sign-In screen at start.
    // Users may optionally sign in later inside Cloud Vault or Team Collaboration if they want cloud sync.
    val uid = currentUser?.uid.orEmpty()
    val email = currentUser?.email.orEmpty()
    val sessionKey = uid.ifBlank { "anonymous_local" }

    key(sessionKey) {
        PhantomBrowserHost(
            sessionKey = sessionKey,
            currentUserId = uid,
            currentUserEmail = email
        )
    }
}

@Composable
private fun PhantomBrowserHost(
    sessionKey: String,
    currentUserId: String,
    currentUserEmail: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var authBusy by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    val viewModel: BrowserViewModel = viewModel(
        key = sessionKey,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val crypto = StealthCryptoManager(app)
                BrowserViewModel(
                    cloudRepository = PhantomCloudRepository(db),
                    localProfileStore = LocalProfileStore(app, crypto),
                    cryptoManager = crypto,
                    vpnManager = FreeProxyVpnManager(),
                    adBlockEngine = AdBlockEngine(),
                    currentUserId = currentUserId,
                    currentUserEmail = currentUserEmail
                )
            }
        }
    )

    val darkTheme by viewModel.darkTheme.collectAsStateWithLifecycle()

    PhantomTheme(darkTheme = darkTheme) {
        PhantomBrowserScreen(
            viewModel = viewModel,
            isSignedIn = viewModel.isCloudSignedIn,
            authBusy = authBusy,
            authError = authError,
            onSignInWithGoogle = {
                authError = null
                authBusy = true
                onGoogleSignInClicked(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = {
                        authBusy = false
                    },
                    onAuthError = { msg ->
                        authBusy = false
                        authError = msg
                    },
                    scope = scope,
                    onAuthCancelled = {
                        authBusy = false
                    }
                )
            },
            onSignOut = {
                signOutUser(credentialManager = credentialManager, scope = scope)
            }
        )
    }
}
