package com.example.ui.lobby

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.BattleMode
import com.example.data.model.GraphicsTier
import com.example.data.model.LeaderboardEntry
import com.example.data.model.MatchCombatant
import com.example.data.model.MatchRecord
import com.example.data.model.MatchRoom
import com.example.data.model.OperativeSkin
import com.example.data.model.RoomStatus
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.remote.BattleRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LobbyTab(val label: String) {
  DROP("DROP"),
  ARMORY("ARMORY"),
  RANKS("RANKS"),
  PROFILE("PROFILE")
}

data class ActiveMatchSession(
  val roomId: String,
  val isHost: Boolean,
  val mode: BattleMode,
  val callsign: String,
  val skin: OperativeSkin,
  val graphicsTier: GraphicsTier,
  val humanMembersCount: Int
)

class LobbyViewModel(
  private val repository: BattleRepository,
  private val currentUserId: String,
  private val displayNameHint: String?
) : ViewModel() {

  private val _selectedTab = MutableStateFlow(LobbyTab.DROP)
  val selectedTab: StateFlow<LobbyTab> = _selectedTab.asStateFlow()

  private val _bannerMessage = MutableStateFlow<String?>(null)
  val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

  private val _isBusy = MutableStateFlow(false)
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  private val _activeRoom = MutableStateFlow<MatchRoom?>(null)
  val activeRoom: StateFlow<MatchRoom?> = _activeRoom.asStateFlow()

  private val _roomCombatants = MutableStateFlow<List<MatchCombatant>>(emptyList())
  val roomCombatants: StateFlow<List<MatchCombatant>> = _roomCombatants.asStateFlow()

  private val _activeMatch = MutableStateFlow<ActiveMatchSession?>(null)
  val activeMatch: StateFlow<ActiveMatchSession?> = _activeMatch.asStateFlow()

  private val _lastMatchRecord = MutableStateFlow<MatchRecord?>(null)
  val lastMatchRecord: StateFlow<MatchRecord?> = _lastMatchRecord.asStateFlow()

  private var roomListenerJob: Job? = null
  private var combatantsListenerJob: Job? = null

  val profileState: StateFlow<UiState<UserProfile>> = repository.observeUserProfile(currentUserId)
    .map<UserProfile?, UiState<UserProfile>> { profile ->
      if (profile != null) UiState.Success(profile) else UiState.Loading
    }
    .catch { error ->
      val firestoreError = unwrapFirestoreErrorOrRethrow(error)
      Log.w(TAG, "Profile stream error", firestoreError)
      emit(UiState.Error(firestoreError.message ?: "Failed to load player profile"))
    }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
      initialValue = UiState.Loading
    )

  val leaderboardState: StateFlow<UiState<List<LeaderboardEntry>>> = repository.observeLeaderboard(currentUserId)
    .map<List<LeaderboardEntry>, UiState<List<LeaderboardEntry>>> { UiState.Success(it) }
    .catch { error ->
      val firestoreError = unwrapFirestoreErrorOrRethrow(error)
      Log.w(TAG, "Leaderboard stream error", firestoreError)
      emit(UiState.Error(firestoreError.message ?: "Failed to load rankings"))
    }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
      initialValue = UiState.Loading
    )

  val matchHistoryState: StateFlow<UiState<List<MatchRecord>>> = repository.observeMatchHistory(currentUserId)
    .map<List<MatchRecord>, UiState<List<MatchRecord>>> { UiState.Success(it) }
    .catch { error ->
      val firestoreError = unwrapFirestoreErrorOrRethrow(error)
      Log.w(TAG, "History stream error", firestoreError)
      emit(UiState.Error(firestoreError.message ?: "Failed to load match history"))
    }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
      initialValue = UiState.Loading
    )

  val waitingRoomsState: StateFlow<UiState<List<MatchRoom>>> = repository.observeWaitingRooms(currentUserId)
    .map<List<MatchRoom>, UiState<List<MatchRoom>>> { UiState.Success(it) }
    .catch { error ->
      val firestoreError = unwrapFirestoreErrorOrRethrow(error)
      Log.w(TAG, "Waiting rooms stream error", firestoreError)
      emit(UiState.Error(firestoreError.message ?: "Failed to load open squads"))
    }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
      initialValue = UiState.Loading
    )

  init {
    viewModelScope.launch {
      repository.ensureUserProfile(displayNameHint)
        .onFailure { err ->
          _bannerMessage.value = err.localizedMessage ?: "Unable to initialize profile"
        }
    }
  }

  fun selectTab(tab: LobbyTab) {
    _selectedTab.value = tab
  }

  fun clearBanner() {
    _bannerMessage.value = null
  }

  fun clearLastMatchRecord() {
    _lastMatchRecord.value = null
  }

  fun updateMode(profile: UserProfile, mode: BattleMode) {
    viewModelScope.launch {
      repository.updateLoadout(
        userId = currentUserId,
        callsign = profile.callsign,
        selectedSkin = OperativeSkin.fromRaw(profile.selectedSkin),
        preferredMode = mode,
        graphicsTier = GraphicsTier.fromRaw(profile.graphicsTier)
      ).onFailure { _bannerMessage.value = it.localizedMessage }
    }
  }

  fun updateGraphicsTier(profile: UserProfile, tier: GraphicsTier) {
    viewModelScope.launch {
      repository.updateLoadout(
        userId = currentUserId,
        callsign = profile.callsign,
        selectedSkin = OperativeSkin.fromRaw(profile.selectedSkin),
        preferredMode = BattleMode.fromRaw(profile.preferredMode),
        graphicsTier = tier
      ).onSuccess {
        _bannerMessage.value = "Graphics preset: ${tier.title}"
      }.onFailure {
        _bannerMessage.value = it.localizedMessage
      }
    }
  }

  fun updateCallsign(profile: UserProfile, newCallsign: String) {
    val trimmed = newCallsign.trim()
    if (trimmed.length !in 3..24) {
      _bannerMessage.value = "Callsign must be 3–24 characters."
      return
    }
    viewModelScope.launch {
      _isBusy.value = true
      repository.updateLoadout(
        userId = currentUserId,
        callsign = trimmed,
        selectedSkin = OperativeSkin.fromRaw(profile.selectedSkin),
        preferredMode = BattleMode.fromRaw(profile.preferredMode),
        graphicsTier = GraphicsTier.fromRaw(profile.graphicsTier)
      ).onSuccess {
        _bannerMessage.value = "Callsign updated to $trimmed"
      }.onFailure {
        _bannerMessage.value = it.localizedMessage
      }
      _isBusy.value = false
    }
  }

  fun unlockOrEquipSkin(profile: UserProfile, skin: OperativeSkin) {
    viewModelScope.launch {
      _isBusy.value = true
      repository.unlockAndEquipSkin(currentUserId, profile, skin)
        .onSuccess {
          _bannerMessage.value = "${skin.displayName} operative equipped!"
        }
        .onFailure {
          _bannerMessage.value = it.localizedMessage ?: "Cannot equip skin"
        }
      _isBusy.value = false
    }
  }

  fun quickMatchAndDeploy(profile: UserProfile) {
    val mode = BattleMode.fromRaw(profile.preferredMode)
    val skin = OperativeSkin.fromRaw(profile.selectedSkin)
    val tier = GraphicsTier.fromRaw(profile.graphicsTier)
    viewModelScope.launch {
      _isBusy.value = true
      val existingRoom = _activeRoom.value
      val roomResult = if (existingRoom != null) {
        Result.success(existingRoom)
      } else {
        repository.joinRoomByIdOrCode(
          userId = currentUserId,
          callsign = profile.callsign,
          skin = skin,
          targetRoom = null,
          joinCodeInput = null,
          mode = mode
        )
      }
      roomResult.onSuccess { room ->
        attachRoomListeners(room.id, profile, tier)
        if (room.hostId == currentUserId) {
          repository.startMatchRoom(room.id)
        }
        _activeMatch.value = ActiveMatchSession(
          roomId = room.id,
          isHost = room.hostId == currentUserId,
          mode = BattleMode.fromRaw(room.mode),
          callsign = profile.callsign,
          skin = skin,
          graphicsTier = tier,
          humanMembersCount = room.memberUids.size.coerceAtLeast(1)
        )
      }.onFailure {
        _bannerMessage.value = it.localizedMessage ?: "Matchmaking failed"
      }
      _isBusy.value = false
    }
  }

  fun createSquadRoom(profile: UserProfile) {
    val mode = BattleMode.fromRaw(profile.preferredMode)
    val skin = OperativeSkin.fromRaw(profile.selectedSkin)
    val tier = GraphicsTier.fromRaw(profile.graphicsTier)
    viewModelScope.launch {
      _isBusy.value = true
      repository.createMatchRoom(currentUserId, profile.callsign, skin, mode)
        .onSuccess { room ->
          _activeRoom.value = room
          attachRoomListeners(room.id, profile, tier)
          _bannerMessage.value = "Squad Room ${room.joinCode} ready — share code or Launch Airdrop!"
        }
        .onFailure {
          _bannerMessage.value = it.localizedMessage ?: "Failed to create room"
        }
      _isBusy.value = false
    }
  }

  fun joinByCode(profile: UserProfile, code: String) {
    val normalized = code.trim().uppercase()
    if (normalized.length !in 4..12) {
      _bannerMessage.value = "Enter a 4–12 character squad code."
      return
    }
    val mode = BattleMode.fromRaw(profile.preferredMode)
    val skin = OperativeSkin.fromRaw(profile.selectedSkin)
    val tier = GraphicsTier.fromRaw(profile.graphicsTier)
    viewModelScope.launch {
      _isBusy.value = true
      repository.joinRoomByIdOrCode(
        userId = currentUserId,
        callsign = profile.callsign,
        skin = skin,
        targetRoom = null,
        joinCodeInput = normalized,
        mode = mode
      ).onSuccess { room ->
        _activeRoom.value = room
        attachRoomListeners(room.id, profile, tier)
        _bannerMessage.value = "Joined Squad ${room.joinCode}!"
      }.onFailure {
        _bannerMessage.value = it.localizedMessage ?: "Room code not found"
      }
      _isBusy.value = false
    }
  }

  fun joinWaitingRoom(profile: UserProfile, room: MatchRoom) {
    val mode = BattleMode.fromRaw(room.mode)
    val skin = OperativeSkin.fromRaw(profile.selectedSkin)
    val tier = GraphicsTier.fromRaw(profile.graphicsTier)
    viewModelScope.launch {
      _isBusy.value = true
      repository.joinRoomByIdOrCode(
        userId = currentUserId,
        callsign = profile.callsign,
        skin = skin,
        targetRoom = room,
        joinCodeInput = null,
        mode = mode
      ).onSuccess { joined ->
        _activeRoom.value = joined
        attachRoomListeners(joined.id, profile, tier)
      }.onFailure {
        _bannerMessage.value = it.localizedMessage ?: "Unable to join squad"
      }
      _isBusy.value = false
    }
  }

  fun leaveActiveRoom() {
    val room = _activeRoom.value ?: return
    viewModelScope.launch {
      detachRoomListeners()
      _activeRoom.value = null
      _roomCombatants.value = emptyList()
      repository.leaveRoom(currentUserId, room)
    }
  }

  fun launchAirdropFromWaitingRoom(profile: UserProfile) {
    val room = _activeRoom.value ?: return
    val skin = OperativeSkin.fromRaw(profile.selectedSkin)
    val tier = GraphicsTier.fromRaw(profile.graphicsTier)
    viewModelScope.launch {
      _isBusy.value = true
      if (room.hostId == currentUserId) {
        repository.startMatchRoom(room.id)
      }
      _activeMatch.value = ActiveMatchSession(
        roomId = room.id,
        isHost = room.hostId == currentUserId,
        mode = BattleMode.fromRaw(room.mode),
        callsign = profile.callsign,
        skin = skin,
        graphicsTier = tier,
        humanMembersCount = room.memberUids.size.coerceAtLeast(1)
      )
      _isBusy.value = false
    }
  }

  fun finishMatchAndRecord(
    profile: UserProfile,
    session: ActiveMatchSession,
    placement: Int,
    kills: Int,
    damageDealt: Int,
    survivalSeconds: Int
  ) {
    viewModelScope.launch {
      _activeMatch.value = null
      detachRoomListeners()
      _activeRoom.value = null
      _roomCombatants.value = emptyList()

      if (session.isHost) {
        repository.updateRoomZoneAndStatus(
          roomId = session.roomId,
          status = RoomStatus.FINISHED,
          zonePhase = 5,
          zoneRadius = 15f,
          winnerUid = if (placement == 1) currentUserId else null
        )
      }

      repository.recordMatchResult(
        userId = currentUserId,
        profile = profile,
        mode = session.mode,
        placement = placement,
        kills = kills,
        damageDealt = damageDealt,
        survivalSeconds = survivalSeconds,
        skinUsed = session.skin
      ).onSuccess { record ->
        _lastMatchRecord.value = record
      }.onFailure {
        _bannerMessage.value = "Match ended (#$placement), offline sync pending."
      }
    }
  }

  fun abortMatchWithoutRecording() {
    val room = _activeRoom.value
    _activeMatch.value = null
    detachRoomListeners()
    _activeRoom.value = null
    _roomCombatants.value = emptyList()
    if (room != null) {
      viewModelScope.launch {
        repository.leaveRoom(currentUserId, room)
      }
    }
  }

  private fun attachRoomListeners(
    roomId: String,
    profile: UserProfile,
    tier: GraphicsTier
  ) {
    detachRoomListeners()
    roomListenerJob = viewModelScope.launch {
      repository.observeRoom(roomId)
        .catch { error ->
          val firestoreError = unwrapFirestoreErrorOrRethrow(error)
          Log.w(TAG, "Room listener error", firestoreError)
        }
        .collect { room ->
          _activeRoom.value = room
          if (room != null &&
            (room.status == RoomStatus.AIRDROP.name || room.status == RoomStatus.ACTIVE.name) &&
            _activeMatch.value == null
          ) {
            _activeMatch.value = ActiveMatchSession(
              roomId = room.id,
              isHost = room.hostId == currentUserId,
              mode = BattleMode.fromRaw(room.mode),
              callsign = profile.callsign,
              skin = OperativeSkin.fromRaw(profile.selectedSkin),
              graphicsTier = tier,
              humanMembersCount = room.memberUids.size.coerceAtLeast(1)
            )
          }
        }
    }
    combatantsListenerJob = viewModelScope.launch {
      repository.observeRoomCombatants(roomId)
        .catch { error ->
          val firestoreError = unwrapFirestoreErrorOrRethrow(error)
          Log.w(TAG, "Combatants listener error", firestoreError)
        }
        .collect { list ->
          _roomCombatants.value = list
        }
    }
  }

  private fun detachRoomListeners() {
    roomListenerJob?.cancel()
    roomListenerJob = null
    combatantsListenerJob?.cancel()
    combatantsListenerJob = null
  }

  override fun onCleared() {
    super.onCleared()
    detachRoomListeners()
  }

  private fun unwrapFirestoreErrorOrRethrow(error: Throwable): Throwable {
    val firestoreError = generateSequence(error) { it.cause }
      .filterIsInstance<FirebaseFirestoreException>()
      .firstOrNull()
    if (firestoreError == null && error is CancellationException) throw error
    return firestoreError ?: error
  }

  private companion object {
    const val TAG = "LobbyVM"
    const val STOP_TIMEOUT_MS = 5000L
  }
}
