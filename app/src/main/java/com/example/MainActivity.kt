package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.AuthScreen
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.remote.BattleRepository
import com.example.ui.game.BattleArenaScreen
import com.example.ui.lobby.LobbyScreen
import com.example.ui.lobby.LobbyViewModel
import com.example.ui.theme.BattleRoyale50Theme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      BattleRoyale50Theme {
        BattleRoyaleApp()
      }
    }
  }
}

@Composable
fun BattleRoyaleApp() {
  var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
  DisposableEffect(Unit) {
    val listener = FirebaseAuth.AuthStateListener { auth ->
      currentUser = auth.currentUser
    }
    Firebase.auth.addAuthStateListener(listener)
    onDispose { Firebase.auth.removeAuthStateListener(listener) }
  }

  val user = currentUser
  if (user == null) {
    AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
  } else {
    val uid = user.uid
    key(uid) {
      AuthenticatedBattleRoot(
        currentUserId = uid,
        displayNameHint = user.displayName,
        onSignedOut = { currentUser = null }
      )
    }
  }
}

@Composable
private fun AuthenticatedBattleRoot(
  currentUserId: String,
  displayNameHint: String?,
  onSignedOut: () -> Unit
) {
  val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
  val repository = remember(currentUserId) {
    val dbId = appContext.getString(R.string.firestore_database_id)
    BattleRepository(FirebaseFirestore.getInstance(dbId))
  }

  val lobbyViewModel: LobbyViewModel = viewModel(
    key = currentUserId,
    factory = viewModelFactory {
      initializer {
        val app = checkNotNull(this[APPLICATION_KEY])
        val dbId = app.getString(R.string.firestore_database_id)
        val repo = BattleRepository(FirebaseFirestore.getInstance(dbId))
        LobbyViewModel(
          repository = repo,
          currentUserId = currentUserId,
          displayNameHint = displayNameHint
        )
      }
    }
  )

  val activeMatch by lobbyViewModel.activeMatch.collectAsStateWithLifecycle()
  val roomCombatants by lobbyViewModel.roomCombatants.collectAsStateWithLifecycle()
  val profileState by lobbyViewModel.profileState.collectAsStateWithLifecycle()

  val match = activeMatch
  if (match != null) {
    val profile = (profileState as? UiState.Success)?.data ?: UserProfile(userId = currentUserId, callsign = match.callsign)
    BattleArenaScreen(
      currentUserId = currentUserId,
      session = match,
      remoteCombatants = roomCombatants,
      repository = repository,
      onMatchFinished = { placement, kills, damage, survivalSec ->
        lobbyViewModel.finishMatchAndRecord(
          profile = profile,
          session = match,
          placement = placement,
          kills = kills,
          damageDealt = damage,
          survivalSeconds = survivalSec
        )
      },
      onAbortMatch = {
        lobbyViewModel.abortMatchWithoutRecording()
      }
    )
  } else {
    LobbyScreen(
      viewModel = lobbyViewModel,
      currentUserId = currentUserId,
      onSignedOut = onSignedOut
    )
  }
}
