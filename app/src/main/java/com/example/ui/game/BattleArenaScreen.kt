package com.example.ui.game

import android.Manifest
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Paragliding
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.audio.TacticalAudioEngine
import com.example.data.model.GraphicsTier
import com.example.data.model.MatchCombatant
import com.example.data.model.RoomStatus
import com.example.data.remote.BattleRepository
import com.example.engine.BattleGlRenderer
import com.example.engine.BattleSimulation
import com.example.engine.BattleSoundCallbacks
import com.example.engine.DropStage
import com.example.engine.HudSnapshot
import com.example.engine.ISLAND_RADIUS
import com.example.ui.lobby.ActiveMatchSession
import com.example.ui.theme.BlazeAmber
import com.example.ui.theme.BlazeOrange
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GoldRank
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.TacticalLime
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun BattleArenaScreen(
  currentUserId: String,
  session: ActiveMatchSession,
  remoteCombatants: List<MatchCombatant>,
  repository: BattleRepository,
  onMatchFinished: (placement: Int, kills: Int, damage: Int, survivalSeconds: Int) -> Unit,
  onAbortMatch: () -> Unit
) {
  val context = LocalContext.current
  val view = LocalView.current

  val audioEngine = remember { TacticalAudioEngine() }
  val simulation = remember(session.roomId) {
    BattleSimulation(
      localUid = currentUserId,
      localCallsign = session.callsign,
      localSkin = session.skin,
      mode = session.mode,
      graphicsTier = session.graphicsTier,
      soundCallbacks = object : BattleSoundCallbacks {
        override fun onGunshot(weapon: com.example.data.model.WeaponType) = audioEngine.playGunshot(weapon)
        override fun onHitMarker(killed: Boolean) = audioEngine.playHitmarker(killed)
        override fun onLootPickup() = audioEngine.playLootPickup()
        override fun onZoneWarning() = audioEngine.playZoneWarning()
        override fun onMatchEnd(victory: Boolean) = audioEngine.playMatchEnd(victory)
      }
    )
  }

  var hud by remember { mutableStateOf(simulation.snapshotHud(System.currentTimeMillis())) }
  var showExitConfirm by remember { mutableStateOf(false) }
  var micEnabled by remember { mutableStateOf(false) }
  var micLevel by remember { mutableFloatStateOf(0f) }
  var micPermissionDeniedMsg by remember { mutableStateOf(false) }

  val micPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) {
      micEnabled = true
      audioEngine.startVoiceMic()
      micPermissionDeniedMsg = false
    } else {
      micEnabled = false
      micPermissionDeniedMsg = true
    }
  }

  BackHandler {
    if (hud.stage == DropStage.ENDED) {
      onMatchFinished(hud.placement, hud.kills, hud.damageDealt, simulation.matchElapsedSec.toInt())
    } else {
      showExitConfirm = true
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      audioEngine.release()
    }
  }

  LaunchedEffect(remoteCombatants) {
    simulation.mergeRemoteOnlinePlayers(remoteCombatants)
  }

  // Sync local operative state & safe zone to Firestore every 950ms + sample mic level
  LaunchedEffect(session.roomId) {
    while (true) {
      delay(950L)
      micLevel = audioEngine.micLevel
      val p = simulation.localPlayer
      repository.syncCombatantState(
        roomId = session.roomId,
        callsign = session.callsign,
        skin = session.skin,
        posX = p.x,
        posY = p.y,
        posZ = p.z,
        yawDeg = p.yawDeg,
        health = p.health,
        kills = p.kills,
        weapon = p.weapon,
        alive = p.alive,
        micActive = micEnabled && micLevel > 0.08f
      )
      if (session.isHost && p.stage != DropStage.ENDED) {
        val status = if (p.stage == DropStage.COMBAT) RoomStatus.ACTIVE else RoomStatus.AIRDROP
        repository.updateRoomZoneAndStatus(
          roomId = session.roomId,
          status = status,
          zonePhase = simulation.zonePhase,
          zoneRadius = simulation.zoneRadius
        )
      }
    }
  }

  Box(modifier = Modifier.fillMaxSize().background(ObsidianBg)) {
    // Real 3D OpenGL ES Surface
    AndroidView(
      factory = { ctx ->
        GLSurfaceView(ctx).apply {
          setEGLContextClientVersion(2)
          preserveEGLContextOnPause = true
          val renderer = BattleGlRenderer(simulation) { snap ->
            hud = snap
          }
          setRenderer(renderer)
          renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
      },
      modifier = Modifier.fillMaxSize()
    )

    // Storm Red Vignette Border when outside Safe Zone
    if (hud.outsideSafeZone) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .border(4.dp, CrimsonAlert.copy(alpha = 0.72f))
      )
    }

    // Center Crosshair & Hitmarker (during combat)
    if (hud.stage == DropStage.COMBAT) {
      CrosshairOverlay(
        isAds = hud.isAdsAiming,
        hitMarkerAlpha = hud.hitMarkerAlpha,
        modifier = Modifier.align(Alignment.Center)
      )
    }

    // Right-Half Touch-Drag Camera Look Overlay (behind HUD buttons)
    Box(
      modifier = Modifier
        .fillMaxHeight()
        .fillMaxWidth(0.58f)
        .align(Alignment.CenterEnd)
        .pointerInput(Unit) {
          detectDragGestures { change, dragAmount ->
            change.consume()
            simulation.lookDelta(dragAmount.x, dragAmount.y)
          }
        }
    )

    // Top HUD Bar: Minimap + Alive/Kills/Zone + Kill Feed & Voice Mic
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(horizontal = 12.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top
    ) {
      // Left: Minimap + 4GB RAM Telemetry
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TacticalMinimap(hud = hud, modifier = Modifier.size(104.dp))
        Surface(
          color = ObsidianBg.copy(alpha = 0.72f),
          shape = MaterialTheme.shapes.small
        ) {
          Text(
            text = "${hud.fpsEstimate} FPS • ${hud.ramUsedMb}MB • ${hud.activeGfxTier.name}",
            style = MaterialTheme.typography.labelSmall,
            color = TacticalLime,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
          )
        }
      }

      // Center: Alive / Kills / Safe Zone Status
      Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
          color = ObsidianBg.copy(alpha = 0.78f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text("ALIVE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text("${hud.aliveCount}", style = MaterialTheme.typography.titleLarge, color = ElectricCyan)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text("KILLS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text("${hud.kills}", style = MaterialTheme.typography.titleLarge, color = BlazeOrange)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text("ZONE P${hud.zonePhase}", style = MaterialTheme.typography.labelSmall, color = if (hud.outsideSafeZone) CrimsonAlert else TacticalLime)
              Text("${hud.zoneTimerSec}s", style = MaterialTheme.typography.titleLarge, color = if (hud.outsideSafeZone) CrimsonAlert else MaterialTheme.colorScheme.onSurface)
            }
          }
        }

        if (hud.stage == DropStage.BOARDING_PLANE) {
          Surface(color = BlazeOrange.copy(alpha = 0.88f), shape = MaterialTheme.shapes.small) {
            Text(
              "TRANSPORT OVER KAIROS — TAP EJECT TO DROP",
              style = MaterialTheme.typography.labelMedium,
              color = ObsidianBg,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
          }
        } else if (hud.outsideSafeZone) {
          Surface(color = CrimsonAlert.copy(alpha = 0.85f), shape = MaterialTheme.shapes.small) {
            Text(
              "OUTSIDE SAFE ZONE — MOVE INSIDE CYAN RING!",
              style = MaterialTheme.typography.labelSmall,
              color = Color.White,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
          }
        }
      }

      // Right: Mic Voice Chat + Exit + Kill Feed
      Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          Surface(
            color = ObsidianBg.copy(alpha = 0.78f),
            shape = CircleShape,
            border = BorderStroke(1.dp, if (micEnabled) TacticalLime else MaterialTheme.colorScheme.outline)
          ) {
            IconButton(
              onClick = {
                if (micEnabled) {
                  micEnabled = false
                  audioEngine.stopVoiceMic()
                } else {
                  val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                  ) == PackageManager.PERMISSION_GRANTED
                  if (granted) {
                    micEnabled = true
                    audioEngine.startVoiceMic()
                  } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                  }
                }
              },
              modifier = Modifier.size(48.dp).testTag("voice_mic_toggle")
            ) {
              Icon(
                imageVector = if (micEnabled) Icons.Filled.Mic else Icons.Filled.MicOff,
                contentDescription = "Squad Voice Chat Mic",
                tint = if (micEnabled) TacticalLime else MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Surface(
            color = ObsidianBg.copy(alpha = 0.78f),
            shape = CircleShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
          ) {
            IconButton(
              onClick = { showExitConfirm = true },
              modifier = Modifier.size(48.dp).testTag("exit_match_button")
            ) {
              Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "Exit Match")
            }
          }
        }

        if (micPermissionDeniedMsg) {
          Surface(color = ObsidianCard.copy(alpha = 0.9f), shape = MaterialTheme.shapes.small) {
            Text(
              "Mic permission denied — voice muted",
              style = MaterialTheme.typography.labelSmall,
              color = BlazeAmber,
              modifier = Modifier.padding(6.dp)
            )
          }
        }

        hud.killFeed.forEach { kf ->
          Surface(color = ObsidianBg.copy(alpha = 0.72f), shape = MaterialTheme.shapes.small) {
            Text(
              "${kf.killer} [${kf.weaponTag}] ${kf.victim}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
          }
        }
      }
    }

    // Bottom HUD Controls Layer
    Box(
      modifier = Modifier
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.navigationBars)
        .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
      // Bottom-Left: Virtual Joystick + Medkit
      Column(
        modifier = Modifier.align(Alignment.BottomStart),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.Start
      ) {
        if (hud.stage == DropStage.COMBAT) {
          Surface(
            color = ObsidianBg.copy(alpha = 0.78f),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, TacticalLime.copy(alpha = 0.5f)),
            modifier = Modifier
              .clickable { simulation.useMedkit() }
              .testTag("medkit_button")
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Icon(Icons.Filled.LocalHospital, contentDescription = "Use Medkit", tint = TacticalLime, modifier = Modifier.size(18.dp))
              Text("MED x${hud.medkits}", style = MaterialTheme.typography.labelMedium, color = TacticalLime)
            }
          }
        }

        VirtualJoystick(
          onMove = { dx, dy, sprint ->
            simulation.moveInputX = dx
            simulation.moveInputY = dy
            simulation.isSprinting = sprint
          },
          modifier = Modifier.size(134.dp).testTag("virtual_joystick")
        )
      }

      // Bottom-Center: Health, Armor & Active Weapon Card
      Column(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        if (hud.nearbyLootLabel != null || hud.nearbyVehicleId != null || hud.inVehicle) {
          Button(
            onClick = { simulation.interactNearby(System.currentTimeMillis()) },
            colors = ButtonDefaults.buttonColors(containerColor = GoldRank, contentColor = ObsidianBg),
            modifier = Modifier.height(48.dp).testTag("interact_button")
          ) {
            Icon(Icons.Filled.DirectionsCar, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
              when {
                hud.inVehicle -> "EXIT BUGGY"
                hud.nearbyVehicleId != null -> "DRIVE BUGGY"
                else -> "EQUIP ${hud.nearbyLootLabel}"
              },
              style = MaterialTheme.typography.labelMedium
            )
          }
        }

        Surface(
          color = ObsidianBg.copy(alpha = 0.84f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          modifier = Modifier.width(230.dp)
        ) {
          Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("HP ${hud.health}", style = MaterialTheme.typography.labelMedium, color = if (hud.health > 35) TacticalLime else CrimsonAlert)
              Text("ARMOR ${hud.armor}", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
            }
            LinearProgressIndicator(
              progress = { hud.health / 100f },
              color = if (hud.health > 35) TacticalLime else CrimsonAlert,
              trackColor = ObsidianCard,
              modifier = Modifier.fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.small)
            )
            if (hud.stage == DropStage.COMBAT) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { simulation.switchWeapon() }
                  .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                  Icon(Icons.Filled.SwapHoriz, contentDescription = "Switch Weapon", tint = BlazeAmber, modifier = Modifier.size(16.dp))
                  Text(hud.weapon.displayName, style = MaterialTheme.typography.labelSmall, color = Color(hud.weapon.colorHex))
                }
                Text(
                  if (hud.isReloading) "RELOADING" else "${hud.ammoInMag}/${hud.reserveAmmo}",
                  style = MaterialTheme.typography.labelMedium
                )
              }
            }
          }
        }
      }

      // Bottom-Right: Camera TPS/FPS Switch, ADS, Jump/Eject, Crouch, Reload & Fire Button
      Column(
        modifier = Modifier.align(Alignment.BottomEnd),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          // TPS / FPS Switch Button
          Surface(
            color = if (hud.isFpsCamera) ElectricCyan else ObsidianBg.copy(alpha = 0.82f),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.5.dp, ElectricCyan),
            modifier = Modifier
              .height(48.dp)
              .clickable { simulation.toggleCamera() }
              .testTag("camera_switch_button")
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Icon(
                Icons.Filled.Visibility,
                contentDescription = "Switch TPS/FPS Camera",
                tint = if (hud.isFpsCamera) ObsidianBg else ElectricCyan,
                modifier = Modifier.size(18.dp)
              )
              Text(
                text = if (hud.isFpsCamera) "FPS" else "TPS",
                style = MaterialTheme.typography.labelLarge,
                color = if (hud.isFpsCamera) ObsidianBg else ElectricCyan
              )
            }
          }

          if (hud.stage == DropStage.COMBAT) {
            TacticalRoundActionButton(
              icon = Icons.Filled.GpsFixed,
              label = "ADS",
              active = hud.isAdsAiming,
              accent = BlazeAmber,
              onClick = { simulation.isAdsAiming = !simulation.isAdsAiming },
              testTag = "ads_button"
            )
            TacticalRoundActionButton(
              icon = Icons.Filled.Refresh,
              label = "RLD",
              active = hud.isReloading,
              accent = ElectricCyan,
              onClick = { simulation.reload(System.currentTimeMillis()) },
              testTag = "reload_button"
            )
          }
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.Bottom
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
            if (hud.stage == DropStage.COMBAT) {
              TacticalRoundActionButton(
                icon = Icons.Filled.AirlineSeatReclineNormal,
                label = "CRCH",
                active = hud.isCrouched,
                accent = ElectricCyan,
                onClick = { simulation.toggleCrouch() },
                testTag = "crouch_button"
              )
            }

            // Context-sensitive Jump / Eject / Chute button
            val jumpIcon = when (hud.stage) {
              DropStage.BOARDING_PLANE -> Icons.Filled.Flight
              DropStage.SKYDIVING -> Icons.Filled.Paragliding
              else -> Icons.Filled.ArrowUpward
            }
            val jumpLabel = when (hud.stage) {
              DropStage.BOARDING_PLANE -> "EJECT"
              DropStage.SKYDIVING -> "CHUTE"
              else -> "JUMP"
            }
            TacticalRoundActionButton(
              icon = jumpIcon,
              label = jumpLabel,
              active = false,
              accent = TacticalLime,
              onClick = {
                when (hud.stage) {
                  DropStage.BOARDING_PLANE -> simulation.ejectFromPlane()
                  DropStage.SKYDIVING -> simulation.deployParachuteEarly()
                  else -> simulation.jump()
                }
              },
              testTag = "jump_eject_button"
            )
          }

          // Primary Hold-to-Fire Trigger Button
          Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
              .size(84.dp)
              .clip(CircleShape)
              .background(BlazeOrange.copy(alpha = 0.88f))
              .border(3.dp, Color.White.copy(alpha = 0.85f), CircleShape)
              .pointerInput(Unit) {
                awaitEachGesture {
                  awaitFirstDown()
                  view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                  simulation.isFiringHeld = true
                  simulation.fireLocalWeapon(System.currentTimeMillis())
                  try {
                    while (true) {
                      val event = awaitPointerEvent()
                      if (event.changes.none { it.pressed }) break
                    }
                  } finally {
                    simulation.isFiringHeld = false
                  }
                }
              }
              .testTag("fire_button")
          ) {
            Text(
              text = "FIRE",
              style = MaterialTheme.typography.titleMedium,
              color = ObsidianBg,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }
    }

    // Match Ended Overlay (BOOYAH or ELIMINATED)
    if (hud.stage == DropStage.ENDED) {
      val won = hud.placement == 1
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBg.copy(alpha = 0.82f)),
        contentAlignment = Alignment.Center
      ) {
        Card(
          colors = CardDefaults.cardColors(containerColor = ObsidianCard),
          border = BorderStroke(2.dp, if (won) GoldRank else CrimsonAlert),
          modifier = Modifier.padding(24.dp)
        ) {
          Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Text(
              text = if (won) "BOOYAH! #1 VICTORY" else "ELIMINATED // #${hud.placement}",
              style = MaterialTheme.typography.headlineLarge,
              color = if (won) GoldRank else CrimsonAlert
            )
            Text(
              "Kills: ${hud.kills} • Damage: ${hud.damageDealt} • Survived: ${simulation.matchElapsedSec.toInt()}s",
              style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(6.dp))
            Button(
              onClick = {
                onMatchFinished(
                  hud.placement,
                  hud.kills,
                  hud.damageDealt,
                  simulation.matchElapsedSec.toInt()
                )
              },
              colors = ButtonDefaults.buttonColors(containerColor = if (won) GoldRank else BlazeOrange, contentColor = ObsidianBg),
              modifier = Modifier.fillMaxWidth().height(52.dp).testTag("claim_rewards_button")
            ) {
              Text("CLAIM REWARDS & RETURN TO LOBBY", style = MaterialTheme.typography.labelLarge)
            }
          }
        }
      }
    }

    if (showExitConfirm) {
      AlertDialog(
        onDismissRequest = { showExitConfirm = false },
        containerColor = ObsidianCard,
        title = { Text("Leave Match?") },
        text = { Text("Retreating before elimination forfeits placement rewards.") },
        confirmButton = {
          Button(
            onClick = {
              showExitConfirm = false
              onAbortMatch()
            },
            colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert)
          ) { Text("LEAVE") }
        },
        dismissButton = {
          OutlinedButton(onClick = { showExitConfirm = false }) { Text("STAY") }
        }
      )
    }
  }
}

@Composable
private fun TacticalRoundActionButton(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  active: Boolean,
  accent: Color,
  onClick: () -> Unit,
  testTag: String
) {
  Surface(
    color = if (active) accent else ObsidianBg.copy(alpha = 0.80f),
    shape = CircleShape,
    border = BorderStroke(1.5.dp, accent),
    modifier = Modifier
      .size(52.dp)
      .clickable(onClick = onClick)
      .testTag(testTag)
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = if (active) ObsidianBg else accent,
        modifier = Modifier.size(20.dp)
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = if (active) ObsidianBg else accent
      )
    }
  }
}

@Composable
private fun VirtualJoystick(
  onMove: (dx: Float, dy: Float, sprinting: Boolean) -> Unit,
  modifier: Modifier = Modifier
) {
  var knobX by remember { mutableFloatStateOf(0f) }
  var knobY by remember { mutableFloatStateOf(0f) }

  Box(
    contentAlignment = Alignment.Center,
    modifier = modifier
      .clip(CircleShape)
      .background(ObsidianBg.copy(alpha = 0.45f))
      .border(2.dp, ElectricCyan.copy(alpha = 0.55f), CircleShape)
      .pointerInput(Unit) {
        val maxRadius = size.width * 0.36f
        awaitEachGesture {
          val down = awaitFirstDown()
          val center = Offset(size.width / 2f, size.height / 2f)
          fun updateFrom(pos: Offset) {
            val dx = pos.x - center.x
            val dy = pos.y - center.y
            val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val clamped = dist.coerceAtMost(maxRadius)
            knobX = (dx / dist) * clamped
            knobY = (dy / dist) * clamped
            val nx = knobX / maxRadius
            val ny = knobY / maxRadius
            onMove(nx, ny, (clamped / maxRadius) > 0.78f)
          }
          updateFrom(down.position)
          try {
            while (true) {
              val event = awaitPointerEvent()
              val active = event.changes.firstOrNull { it.id == down.id }
              if (active == null || !active.pressed) break
              active.consume()
              updateFrom(active.position)
            }
          } finally {
            knobX = 0f
            knobY = 0f
            onMove(0f, 0f, false)
          }
        }
      }
  ) {
    Box(
      modifier = Modifier
        .offset { IntOffset(knobX.roundToInt(), knobY.roundToInt()) }
        .size(48.dp)
        .clip(CircleShape)
        .background(ElectricCyan.copy(alpha = 0.80f))
        .border(2.dp, Color.White, CircleShape)
    )
  }
}

@Composable
private fun CrosshairOverlay(
  isAds: Boolean,
  hitMarkerAlpha: Float,
  modifier: Modifier = Modifier
) {
  Canvas(modifier = modifier.size(44.dp)) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val gap = if (isAds) 4f else 10f
    val len = if (isAds) 8f else 11f
    val color = Color.White.copy(alpha = 0.9f)

    drawLine(color, Offset(c.x - gap - len, c.y), Offset(c.x - gap, c.y), strokeWidth = 2.5f)
    drawLine(color, Offset(c.x + gap, c.y), Offset(c.x + gap + len, c.y), strokeWidth = 2.5f)
    drawLine(color, Offset(c.x, c.y - gap - len), Offset(c.x, c.y - gap), strokeWidth = 2.5f)
    drawLine(color, Offset(c.x, c.y + gap), Offset(c.x, c.y + gap + len), strokeWidth = 2.5f)
    drawCircle(BlazeOrange, radius = 2.2f, center = c)

    if (hitMarkerAlpha > 0.05f) {
      val hc = BlazeOrange.copy(alpha = hitMarkerAlpha)
      drawLine(hc, Offset(c.x - 14f, c.y - 14f), Offset(c.x - 5f, c.y - 5f), strokeWidth = 3f)
      drawLine(hc, Offset(c.x + 5f, c.y - 5f), Offset(c.x + 14f, c.y - 14f), strokeWidth = 3f)
      drawLine(hc, Offset(c.x - 14f, c.y + 14f), Offset(c.x - 5f, c.y + 5f), strokeWidth = 3f)
      drawLine(hc, Offset(c.x + 5f, c.y + 5f), Offset(c.x + 14f, c.y + 14f), strokeWidth = 3f)
    }
  }
}

@Composable
private fun TacticalMinimap(hud: HudSnapshot, modifier: Modifier = Modifier) {
  Surface(
    color = Color(0xFF0A1D2C).copy(alpha = 0.85f),
    shape = MaterialTheme.shapes.medium,
    border = BorderStroke(1.5.dp, ElectricCyan.copy(alpha = 0.65f)),
    modifier = modifier
  ) {
    Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
      val mapScale = size.width / (ISLAND_RADIUS * 2.2f)
      val cx = size.width / 2f
      val cy = size.height / 2f

      fun toMap(wx: Float, wz: Float): Offset = Offset(cx + wx * mapScale, cy + wz * mapScale)

      // Island landmass circle
      drawCircle(
        color = Color(0xFF284F32),
        radius = ISLAND_RADIUS * mapScale,
        center = Offset(cx, cy)
      )

      // Next Safe Zone preview (white dashed/thin circle)
      drawCircle(
        color = Color.White.copy(alpha = 0.55f),
        radius = hud.nextZoneRadius * mapScale,
        center = toMap(hud.nextZoneCenterX, hud.nextZoneCenterZ),
        style = Stroke(width = 1.5f)
      )

      // Active Safe Zone (cyan ring)
      drawCircle(
        color = ElectricCyan,
        radius = hud.zoneRadius * mapScale,
        center = toMap(hud.zoneCenterX, hud.zoneCenterZ),
        style = Stroke(width = 2.5f)
      )

      // Vehicles (amber squares)
      hud.vehicleDots.forEach { (vx, vz) ->
        drawCircle(BlazeAmber, radius = 2.5f, center = toMap(vx, vz))
      }

      // Squadmates & nearby bots
      hud.botDots.forEach { (bx, bz, isAlly) ->
        if (isAlly) {
          drawCircle(TacticalLime, radius = 3.5f, center = toMap(bx, bz))
        }
      }

      // Local player directional chevron
      val pPos = toMap(hud.playerX, hud.playerZ)
      val rad = Math.toRadians(hud.playerYawDeg.toDouble())
      val tip = Offset(pPos.x + sin(rad).toFloat() * 7f, pPos.y - cos(rad).toFloat() * 7f)
      val left = Offset(pPos.x + sin(rad - 2.3).toFloat() * 5f, pPos.y - cos(rad - 2.3).toFloat() * 5f)
      val right = Offset(pPos.x + sin(rad + 2.3).toFloat() * 5f, pPos.y - cos(rad + 2.3).toFloat() * 5f)
      val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(left.x, left.y)
        lineTo(right.x, right.y)
        close()
      }
      drawPath(path, color = BlazeOrange)
    }
  }
}
