package com.example.ui.lobby

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.auth.signOut
import com.example.data.model.BattleMode
import com.example.data.model.GraphicsTier
import com.example.data.model.LeaderboardEntry
import com.example.data.model.MatchCombatant
import com.example.data.model.MatchRecord
import com.example.data.model.MatchRoom
import com.example.data.model.OperativeSkin
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.WeaponType
import com.example.ui.theme.BlazeAmber
import com.example.ui.theme.BlazeOrange
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GoldRank
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TacticalLime

@Composable
fun LobbyScreen(
  viewModel: LobbyViewModel,
  currentUserId: String,
  onSignedOut: () -> Unit
) {
  val profileState by viewModel.profileState.collectAsStateWithLifecycle()
  val leaderboardState by viewModel.leaderboardState.collectAsStateWithLifecycle()
  val historyState by viewModel.matchHistoryState.collectAsStateWithLifecycle()
  val waitingRoomsState by viewModel.waitingRoomsState.collectAsStateWithLifecycle()
  val activeRoom by viewModel.activeRoom.collectAsStateWithLifecycle()
  val roomCombatants by viewModel.roomCombatants.collectAsStateWithLifecycle()
  val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
  val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
  val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
  val lastMatchRecord by viewModel.lastMatchRecord.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  LaunchedEffect(bannerMessage) {
    val msg = bannerMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearBanner()
    }
  }

  lastMatchRecord?.let { record ->
    MatchSummaryDialog(
      record = record,
      onDismiss = { viewModel.clearLastMatchRecord() }
    )
  }

  Scaffold(
    containerColor = ObsidianBg,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(snackbarHostState) },
    bottomBar = {
      NavigationBar(
        containerColor = ObsidianSurface,
        windowInsets = WindowInsets.navigationBars
      ) {
        LobbyTab.entries.forEach { tab ->
          val selected = selectedTab == tab
          val icon = when (tab) {
            LobbyTab.DROP -> if (selected) Icons.Filled.FlightTakeoff else Icons.Outlined.FlightTakeoff
            LobbyTab.ARMORY -> if (selected) Icons.Filled.SportsEsports else Icons.Outlined.SportsEsports
            LobbyTab.RANKS -> if (selected) Icons.Filled.Leaderboard else Icons.Outlined.Leaderboard
            LobbyTab.PROFILE -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
          }
          NavigationBarItem(
            selected = selected,
            onClick = { viewModel.selectTab(tab) },
            icon = { Icon(icon, contentDescription = tab.label) },
            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
            modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
          )
        }
      }
    }
  ) { innerPadding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars)
    ) {
      when (val pState = profileState) {
        is UiState.Loading -> {
          Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              CircularProgressIndicator(color = BlazeOrange)
              Spacer(Modifier.height(12.dp))
              Text("Syncing operative telemetry...", style = MaterialTheme.typography.bodyMedium)
            }
          }
        }
        is UiState.Error -> {
          Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Card(colors = CardDefaults.cardColors(containerColor = ObsidianCard)) {
              Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Cloud Sync Error", style = MaterialTheme.typography.titleLarge, color = CrimsonAlert)
                Spacer(Modifier.height(8.dp))
                Text(pState.message, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                  signOut(credentialManager, scope, onSignedOut)
                }) {
                  Text("Return to Sign-In")
                }
              }
            }
          }
        }
        is UiState.Success -> {
          val profile = pState.data
          Column(
            modifier = Modifier
              .fillMaxSize()
              .widthIn(max = 720.dp)
              .align(Alignment.TopCenter)
          ) {
            LobbyTopStatusHeader(profile = profile)
            when (selectedTab) {
              LobbyTab.DROP -> DropTabContent(
                profile = profile,
                waitingRoomsState = waitingRoomsState,
                activeRoom = activeRoom,
                roomCombatants = roomCombatants,
                isBusy = isBusy,
                currentUserId = currentUserId,
                onModeSelected = { viewModel.updateMode(profile, it) },
                onQuickDeploy = { viewModel.quickMatchAndDeploy(profile) },
                onCreateRoom = { viewModel.createSquadRoom(profile) },
                onJoinByCode = { code -> viewModel.joinByCode(profile, code) },
                onJoinRoom = { room -> viewModel.joinWaitingRoom(profile, room) },
                onLeaveRoom = { viewModel.leaveActiveRoom() },
                onLaunchRoom = { viewModel.launchAirdropFromWaitingRoom(profile) }
              )
              LobbyTab.ARMORY -> ArmoryTabContent(
                profile = profile,
                isBusy = isBusy,
                onSkinAction = { skin -> viewModel.unlockOrEquipSkin(profile, skin) },
                onTierSelected = { tier -> viewModel.updateGraphicsTier(profile, tier) }
              )
              LobbyTab.RANKS -> RanksTabContent(
                leaderboardState = leaderboardState,
                historyState = historyState,
                currentUserId = currentUserId
              )
              LobbyTab.PROFILE -> ProfileTabContent(
                profile = profile,
                isBusy = isBusy,
                onSaveCallsign = { viewModel.updateCallsign(profile, it) },
                onSignOut = {
                  signOut(credentialManager, scope, onSignedOut)
                }
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun LobbyTopStatusHeader(profile: UserProfile) {
  val rankTier = rankLabelForRp(profile.rankPoints)
  Surface(
    color = ObsidianSurface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    modifier = Modifier.fillMaxWidth()
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        val skin = OperativeSkin.fromRaw(profile.selectedSkin)
        Image(
          painter = painterResource(id = skin.drawableRes),
          contentDescription = skin.displayName,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Column {
          Text(
            text = profile.callsign,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "$rankTier • ${profile.rankPoints} RP",
            style = MaterialTheme.typography.labelSmall,
            color = GoldRank
          )
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(
          color = GoldRank.copy(alpha = 0.14f),
          shape = MaterialTheme.shapes.small,
          border = BorderStroke(1.dp, GoldRank.copy(alpha = 0.4f))
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(
              Icons.Filled.MonetizationOn,
              contentDescription = "Battle Coins",
              tint = GoldRank,
              modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text("${profile.coins}", style = MaterialTheme.typography.labelMedium, color = GoldRank)
          }
        }

        Surface(
          color = TacticalLime.copy(alpha = 0.12f),
          shape = MaterialTheme.shapes.small,
          border = BorderStroke(1.dp, TacticalLime.copy(alpha = 0.4f))
        ) {
          Text(
            text = GraphicsTier.fromRaw(profile.graphicsTier).name,
            style = MaterialTheme.typography.labelSmall,
            color = TacticalLime,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
          )
        }
      }
    }
  }
}

@Composable
private fun DropTabContent(
  profile: UserProfile,
  waitingRoomsState: UiState<List<MatchRoom>>,
  activeRoom: MatchRoom?,
  roomCombatants: List<MatchCombatant>,
  isBusy: Boolean,
  currentUserId: String,
  onModeSelected: (BattleMode) -> Unit,
  onQuickDeploy: () -> Unit,
  onCreateRoom: () -> Unit,
  onJoinByCode: (String) -> Unit,
  onJoinRoom: (MatchRoom) -> Unit,
  onLeaveRoom: () -> Unit,
  onLaunchRoom: () -> Unit
) {
  val selectedSkin = OperativeSkin.fromRaw(profile.selectedSkin)
  val selectedMode = BattleMode.fromRaw(profile.preferredMode)
  var joinCodeInput by remember { mutableStateOf("") }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item {
      Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, Color(selectedSkin.primaryHex).copy(alpha = 0.6f)),
        colors = CardDefaults.cardColors(containerColor = ObsidianCard)
      ) {
        Box(modifier = Modifier.fillMaxWidth().height(210.dp)) {
          Image(
            painter = painterResource(id = R.drawable.img_lobby_hero_1797245779861),
            contentDescription = "Kairos Island Map",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
          )
          Box(
            modifier = Modifier
              .fillMaxSize()
              .background(
                Brush.horizontalGradient(
                  listOf(ObsidianBg.copy(alpha = 0.92f), ObsidianBg.copy(alpha = 0.45f))
                )
              )
          )
          Row(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("KAIROS ISLAND // 50 PLAYERS", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
              Spacer(Modifier.height(4.dp))
              Text(selectedSkin.displayName.uppercase(), style = MaterialTheme.typography.headlineLarge)
              Text(selectedSkin.roleTitle, style = MaterialTheme.typography.bodyMedium, color = BlazeAmber)
              Spacer(Modifier.height(10.dp))
              Text(
                "Wins: ${profile.wins}  •  Kills: ${profile.kills}  •  4GB RAM Auto",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Image(
              painter = painterResource(id = selectedSkin.drawableRes),
              contentDescription = selectedSkin.displayName,
              contentScale = ContentScale.Crop,
              modifier = Modifier
                .size(132.dp)
                .clip(MaterialTheme.shapes.large)
            )
          }
        }
      }
    }

    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        BattleMode.entries.forEach { mode ->
          val isSelected = selectedMode == mode
          FilterChip(
            selected = isSelected,
            onClick = { onModeSelected(mode) },
            label = {
              Text("${mode.label} (${mode.squadSize}P)", style = MaterialTheme.typography.labelMedium)
            },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = BlazeOrange,
              selectedLabelColor = ObsidianBg
            ),
            modifier = Modifier.weight(1f).testTag("mode_chip_${mode.name.lowercase()}")
          )
        }
      }
    }

    if (activeRoom != null) {
      item {
        ActiveSquadRoomCard(
          room = activeRoom,
          combatants = roomCombatants,
          isHost = activeRoom.hostId == currentUserId,
          isBusy = isBusy,
          onLaunch = onLaunchRoom,
          onLeave = onLeaveRoom
        )
      }
    }

    item {
      Button(
        onClick = onQuickDeploy,
        enabled = !isBusy,
        colors = ButtonDefaults.buttonColors(containerColor = BlazeOrange, contentColor = ObsidianBg),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
          .fillMaxWidth()
          .height(58.dp)
          .testTag("quick_match_deploy_button")
      ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
          text = if (isBusy) "MATCHMAKING..." else stringResource(R.string.quick_matchmake),
          style = MaterialTheme.typography.titleLarge
        )
      }
    }

    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = ObsidianCard),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
      ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("ONLINE SQUAD LOBBY", style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            OutlinedTextField(
              value = joinCodeInput,
              onValueChange = { joinCodeInput = it.uppercase().take(12) },
              label = { Text("Squad Code (e.g. BR7K2P)") },
              singleLine = true,
              modifier = Modifier.weight(1f).testTag("room_code_input")
            )
            Button(
              onClick = { onJoinByCode(joinCodeInput) },
              enabled = !isBusy && joinCodeInput.length >= 4,
              modifier = Modifier.height(52.dp).testTag("join_code_button")
            ) {
              Text("JOIN")
            }
          }
          OutlinedButton(
            onClick = onCreateRoom,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("create_room_button")
          ) {
            Icon(Icons.Filled.Groups, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.create_squad_room))
          }
        }
      }
    }

    item {
      Text("OPEN MATCHMAKING ROOMS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    when (waitingRoomsState) {
      is UiState.Loading -> {
        item {
          Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), color = ElectricCyan)
          }
        }
      }
      is UiState.Error -> {
        item {
          Text(waitingRoomsState.message, color = CrimsonAlert, style = MaterialTheme.typography.bodyMedium)
        }
      }
      is UiState.Success -> {
        val rooms = waitingRoomsState.data
        if (rooms.isEmpty()) {
          item {
            Card(colors = CardDefaults.cardColors(containerColor = ObsidianSurface)) {
              Text(
                text = "No open rooms yet — tap QUICK MATCH (50P) or CREATE ROOM to start a live drop!",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
              )
            }
          }
        } else {
          items(rooms, key = { it.id }) { room ->
            Card(
              colors = CardDefaults.cardColors(containerColor = ObsidianCard),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
              modifier = Modifier.fillMaxWidth()
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Column {
                  Text("ROOM ${room.joinCode} • ${room.mode}", style = MaterialTheme.typography.titleMedium)
                  Text(
                    "${room.humanCount}/50 Humans (+AI Fill) • ${room.mapName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan
                  )
                }
                Button(
                  onClick = { onJoinRoom(room) },
                  enabled = !isBusy,
                  modifier = Modifier.testTag("join_room_${room.id}")
                ) {
                  Text("JOIN")
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ActiveSquadRoomCard(
  room: MatchRoom,
  combatants: List<MatchCombatant>,
  isHost: Boolean,
  isBusy: Boolean,
  onLaunch: () -> Unit,
  onLeave: () -> Unit
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = Color(0xFF0E2333)),
    border = BorderStroke(1.5.dp, ElectricCyan)
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column {
          Text("SQUAD STAGING: ${room.joinCode}", style = MaterialTheme.typography.titleLarge, color = ElectricCyan)
          Text(
            "${room.mode} • ${room.humanCount} Online + ${50 - room.humanCount} Tactical AI Bots = 50 Combatants",
            style = MaterialTheme.typography.bodyMedium
          )
        }
      }

      combatants.forEach { member ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Filled.Shield, contentDescription = null, tint = TacticalLime, modifier = Modifier.size(16.dp))
          Text(
            "${member.callsign} (${OperativeSkin.fromRaw(member.skin).displayName})",
            style = MaterialTheme.typography.labelMedium
          )
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
          onClick = onLeave,
          modifier = Modifier.weight(1f).height(48.dp).testTag("leave_room_button")
        ) {
          Text(stringResource(R.string.leave_room))
        }
        if (isHost) {
          Button(
            onClick = onLaunch,
            enabled = !isBusy,
            colors = ButtonDefaults.buttonColors(containerColor = TacticalLime, contentColor = ObsidianBg),
            modifier = Modifier.weight(1.4f).height(48.dp).testTag("launch_airdrop_button")
          ) {
            Text(stringResource(R.string.start_airdrop))
          }
        } else {
          Surface(
            color = ObsidianSurface,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.weight(1.4f).height(48.dp)
          ) {
            Box(contentAlignment = Alignment.Center) {
              Text("WAITING FOR HOST...", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ArmoryTabContent(
  profile: UserProfile,
  isBusy: Boolean,
  onSkinAction: (OperativeSkin) -> Unit,
  onTierSelected: (GraphicsTier) -> Unit
) {
  val selectedSkin = OperativeSkin.fromRaw(profile.selectedSkin)
  val selectedTier = GraphicsTier.fromRaw(profile.graphicsTier)

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item {
      Text("OPERATIVE SKINS", style = MaterialTheme.typography.headlineMedium)
    }

    items(OperativeSkin.entries) { skin ->
      val unlocked = profile.unlockedSkins.contains(skin.name)
      val equipped = selectedSkin == skin
      Card(
        colors = CardDefaults.cardColors(containerColor = ObsidianCard),
        border = BorderStroke(
          width = if (equipped) 2.dp else 1.dp,
          color = if (equipped) Color(skin.primaryHex) else MaterialTheme.colorScheme.outline
        )
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
          Image(
            painter = painterResource(id = skin.drawableRes),
            contentDescription = skin.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(84.dp).clip(MaterialTheme.shapes.medium)
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(skin.displayName, style = MaterialTheme.typography.titleLarge, color = Color(skin.primaryHex))
            Text(skin.roleTitle, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            Text(skin.perkSummary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Button(
            onClick = { onSkinAction(skin) },
            enabled = !isBusy && !equipped && (unlocked || profile.coins >= skin.costCoins),
            colors = ButtonDefaults.buttonColors(
              containerColor = if (equipped) TacticalLime else Color(skin.primaryHex),
              contentColor = ObsidianBg
            ),
            modifier = Modifier.testTag("skin_btn_${skin.name.lowercase()}")
          ) {
            Text(
              when {
                equipped -> "EQUIPPED"
                unlocked -> "EQUIP"
                else -> "${skin.costCoins} C"
              },
              style = MaterialTheme.typography.labelMedium
            )
          }
        }
      }
    }

    item {
      Spacer(Modifier.height(4.dp))
      Text("ARSENAL LOADOUT SPECS", style = MaterialTheme.typography.headlineMedium)
    }

    items(WeaponType.entries) { weapon ->
      Card(
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(Modifier.weight(1f)) {
            Text(weapon.displayName, style = MaterialTheme.typography.titleMedium, color = Color(weapon.colorHex))
            Text(
              "DMG ${weapon.damage * weapon.pellets} • MAG ${weapon.magSize} • RANGE ${weapon.range.toInt()}m",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          Surface(
            color = Color(weapon.colorHex).copy(alpha = 0.18f),
            shape = MaterialTheme.shapes.small
          ) {
            Text(
              weapon.shortTag,
              style = MaterialTheme.typography.labelMedium,
              color = Color(weapon.colorHex),
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
          }
        }
      }
    }

    item {
      Spacer(Modifier.height(4.dp))
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.Memory, contentDescription = null, tint = TacticalLime)
        Text("GRAPHICS OPTIMIZER (4GB RAM)", style = MaterialTheme.typography.headlineMedium)
      }
    }

    items(GraphicsTier.entries) { tier ->
      val active = selectedTier == tier
      Card(
        colors = CardDefaults.cardColors(containerColor = if (active) Color(0xFF0E2922) else ObsidianCard),
        border = BorderStroke(1.dp, if (active) TacticalLime else MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth().clickable { onTierSelected(tier) }.testTag("gfx_${tier.name.lowercase()}")
      ) {
        Column(Modifier.padding(14.dp)) {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tier.title, style = MaterialTheme.typography.titleMedium, color = if (active) TacticalLime else MaterialTheme.colorScheme.onSurface)
            Text("${(tier.resolutionScale * 100).toInt()}% RES • ${tier.viewDistance.toInt()}m", style = MaterialTheme.typography.labelSmall)
          }
          Spacer(Modifier.height(4.dp))
          Text(tier.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
  }
}

@Composable
private fun RanksTabContent(
  leaderboardState: UiState<List<LeaderboardEntry>>,
  historyState: UiState<List<MatchRecord>>,
  currentUserId: String
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = GoldRank)
        Text("SEASON 1 LEADERBOARD", style = MaterialTheme.typography.headlineMedium)
      }
    }

    when (leaderboardState) {
      is UiState.Loading -> item { CircularProgressIndicator(color = GoldRank) }
      is UiState.Error -> item { Text(leaderboardState.message, color = CrimsonAlert) }
      is UiState.Success -> {
        itemsIndexed(leaderboardState.data, key = { _, item -> item.userId }) { index, entry ->
          val isSelf = entry.userId == currentUserId
          Card(
            colors = CardDefaults.cardColors(
              containerColor = if (isSelf) Color(0xFF281B12) else ObsidianCard
            ),
            border = BorderStroke(1.dp, if (isSelf) BlazeOrange else MaterialTheme.colorScheme.outline)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("#${index + 1}", style = MaterialTheme.typography.titleLarge, color = if (index < 3) GoldRank else MaterialTheme.colorScheme.onSurfaceVariant)
                Column {
                  Text(entry.callsign, style = MaterialTheme.typography.titleMedium)
                  Text(
                    "${rankLabelForRp(entry.rankPoints)} • ${entry.wins}W / ${entry.kills}K",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
              Text("${entry.rankPoints} RP", style = MaterialTheme.typography.titleMedium, color = GoldRank)
            }
          }
        }
      }
    }

    item {
      Spacer(Modifier.height(6.dp))
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.MilitaryTech, contentDescription = null, tint = ElectricCyan)
        Text("RECENT MATCH REWARDS", style = MaterialTheme.typography.headlineMedium)
      }
    }

    when (historyState) {
      is UiState.Loading -> item { CircularProgressIndicator(color = ElectricCyan) }
      is UiState.Error -> item { Text(historyState.message, color = CrimsonAlert) }
      is UiState.Success -> {
        if (historyState.data.isEmpty()) {
          item {
            Card(colors = CardDefaults.cardColors(containerColor = ObsidianSurface)) {
              Text(
                "Drop into Kairos Island to log your first match placement, kills, and coin rewards!",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
              )
            }
          }
        } else {
          items(historyState.data, key = { it.id }) { match ->
            Card(
              colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column {
                  val title = if (match.placement == 1L) "BOOYAH! #1 VICTORY" else "RANK #${match.placement} / 50"
                  Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (match.placement == 1L) GoldRank else MaterialTheme.colorScheme.onSurface
                  )
                  Text(
                    "${match.mode} • ${match.kills} Kills • ${match.damageDealt} DMG • ${match.survivalSeconds}s",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Column(horizontalAlignment = Alignment.End) {
                  Text("+${match.coinsEarned} C", style = MaterialTheme.typography.labelMedium, color = GoldRank)
                  val sign = if (match.rpDelta >= 0) "+" else ""
                  Text(
                    "$sign${match.rpDelta} RP",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (match.rpDelta >= 0) TacticalLime else CrimsonAlert
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ProfileTabContent(
  profile: UserProfile,
  isBusy: Boolean,
  onSaveCallsign: (String) -> Unit,
  onSignOut: () -> Unit
) {
  var callsignText by remember(profile.callsign) { mutableStateOf(profile.callsign) }
  val kdRatio = if (profile.matchesPlayed > 0) {
    String.format("%.2f", profile.kills.toDouble() / profile.matchesPlayed.toDouble())
  } else "0.00"

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item {
      Text("OPERATIVE PROFILE", style = MaterialTheme.typography.headlineMedium)
    }

    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = ObsidianCard),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
      ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          OutlinedTextField(
            value = callsignText,
            onValueChange = { callsignText = it.take(24) },
            label = { Text("Tactical Callsign") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("callsign_input")
          )
          Button(
            onClick = { onSaveCallsign(callsignText) },
            enabled = !isBusy && callsignText.trim().length in 3..24,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_callsign_button")
          ) {
            Text("UPDATE CALLSIGN")
          }
        }
      }
    }

    item {
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        StatBox("MATCHES", "${profile.matchesPlayed}", ElectricCyan, Modifier.weight(1f))
        StatBox("WINS", "${profile.wins}", GoldRank, Modifier.weight(1f))
        StatBox("KILLS", "${profile.kills}", BlazeOrange, Modifier.weight(1f))
        StatBox("K/M", kdRatio, TacticalLime, Modifier.weight(1f))
      }
    }

    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
      ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Icon(Icons.Filled.Security, contentDescription = null, tint = TacticalLime)
          Column {
            Text("SERVER-AUTHORITATIVE ANTI-CHEAT ACTIVE", style = MaterialTheme.typography.labelMedium, color = TacticalLime)
            Text(
              "Speed bounds, fire-rate cooldowns, ammo verification, and Firestore zero-trust rules protect every match.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }

    item {
      OutlinedButton(
        onClick = onSignOut,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert),
        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("sign_out_button")
      ) {
        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.sign_out))
      }
    }
  }
}

@Composable
private fun StatBox(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
  Card(
    modifier = modifier,
    colors = CardDefaults.cardColors(containerColor = ObsidianCard),
    border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
  ) {
    Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(value, style = MaterialTheme.typography.titleLarge, color = color)
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun MatchSummaryDialog(record: MatchRecord, onDismiss: () -> Unit) {
  val won = record.placement == 1L
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = ObsidianCard,
    title = {
      Text(
        text = if (won) "BOOYAH! #1 VICTORY" else "MATCH COMPLETE // #${record.placement}",
        style = MaterialTheme.typography.headlineMedium,
        color = if (won) GoldRank else BlazeOrange
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Placement: #${record.placement} of 50", style = MaterialTheme.typography.bodyLarge)
        Text("Eliminations: ${record.kills}", style = MaterialTheme.typography.bodyLarge)
        Text("Damage Dealt: ${record.damageDealt}", style = MaterialTheme.typography.bodyLarge)
        Text("Survival Time: ${record.survivalSeconds}s", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(4.dp))
        Text("Rewards: +${record.coinsEarned} Coins  •  ${if (record.rpDelta >= 0) "+" else ""}${record.rpDelta} RP", style = MaterialTheme.typography.titleMedium, color = GoldRank)
      }
    },
    confirmButton = {
      Button(onClick = onDismiss) {
        Text("CONTINUE")
      }
    }
  )
}

fun rankLabelForRp(rp: Long): String = when {
  rp >= 2500 -> "GRANDMASTER"
  rp >= 1800 -> "HEROIC"
  rp >= 1400 -> "DIAMOND"
  rp >= 1150 -> "PLATINUM"
  rp >= 1000 -> "GOLD"
  else -> "SILVER"
}
