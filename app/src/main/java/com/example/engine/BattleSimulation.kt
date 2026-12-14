package com.example.engine

import com.example.data.model.BattleMode
import com.example.data.model.GraphicsTier
import com.example.data.model.MatchCombatant
import com.example.data.model.OperativeSkin
import com.example.data.model.WeaponType
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class DropStage {
  BOARDING_PLANE,
  SKYDIVING,
  PARACHUTE,
  COMBAT,
  ENDED
}

data class BulletTracer(
  val start: Vec3,
  val end: Vec3,
  val colorHex: Long,
  var lifeSec: Float = 0.14f
)

data class KillFeedItem(
  val id: Long,
  val killer: String,
  val victim: String,
  val weaponTag: String,
  var ttlSec: Float = 4.5f
)

data class CombatantEntity(
  val id: String,
  val callsign: String,
  val skin: OperativeSkin,
  val isHumanLocal: Boolean,
  val isRemoteOnline: Boolean,
  val squadId: Int,
  var x: Float,
  var y: Float,
  var z: Float,
  var yawDeg: Float,
  var pitchDeg: Float = 0f,
  var vy: Float = 0f,
  var health: Int = 100,
  var armor: Int = 25,
  var alive: Boolean = true,
  var kills: Int = 0,
  var damageDealt: Int = 0,
  var weapon: WeaponType = WeaponType.AR_APEX,
  var secondaryWeapon: WeaponType? = WeaponType.SMG_VIPER,
  var ammoInMag: Int = 30,
  var reserveAmmo: Int = 90,
  var medkits: Int = 2,
  var reloadingUntilMs: Long = 0L,
  var lastShotAtMs: Long = 0L,
  var stage: DropStage = DropStage.BOARDING_PLANE,
  var stridePhase: Float = 0f,
  var crouched: Boolean = false,
  var vehicleId: Int? = null,
  var aiDecisionTimer: Float = 0f,
  var aiTargetX: Float = 0f,
  var aiTargetZ: Float = 0f,
  var micActive: Boolean = false
)

data class HudSnapshot(
  val stage: DropStage,
  val aliveCount: Int,
  val totalPlayers: Int,
  val health: Int,
  val armor: Int,
  val kills: Int,
  val damageDealt: Int,
  val placement: Int,
  val weapon: WeaponType,
  val secondaryWeapon: WeaponType?,
  val ammoInMag: Int,
  val reserveAmmo: Int,
  val isReloading: Boolean,
  val medkits: Int,
  val isFpsCamera: Boolean,
  val isAdsAiming: Boolean,
  val isCrouched: Boolean,
  val inVehicle: Boolean,
  val nearbyVehicleId: Int?,
  val nearbyLootLabel: String?,
  val zonePhase: Int,
  val zoneRadius: Float,
  val nextZoneRadius: Float,
  val zoneCenterX: Float,
  val zoneCenterZ: Float,
  val nextZoneCenterX: Float,
  val nextZoneCenterZ: Float,
  val zoneTimerSec: Int,
  val outsideSafeZone: Boolean,
  val playerX: Float,
  val playerY: Float,
  val playerZ: Float,
  val playerYawDeg: Float,
  val planeX: Float,
  val planeZ: Float,
  val killFeed: List<KillFeedItem>,
  val hitMarkerAlpha: Float,
  val antiCheatFlags: Int,
  val fpsEstimate: Int,
  val ramUsedMb: Int,
  val activeGfxTier: GraphicsTier,
  val botDots: List<Triple<Float, Float, Boolean>>, // x, z, isSquadmate
  val vehicleDots: List<Pair<Float, Float>>
)

interface BattleSoundCallbacks {
  fun onGunshot(weapon: WeaponType)
  fun onHitMarker(killed: Boolean)
  fun onLootPickup()
  fun onZoneWarning()
  fun onMatchEnd(victory: Boolean)
}

class BattleSimulation(
  val localUid: String,
  val localCallsign: String,
  val localSkin: OperativeSkin,
  val mode: BattleMode,
  var graphicsTier: GraphicsTier,
  private val soundCallbacks: BattleSoundCallbacks
) {
  private val rng = Random(System.currentTimeMillis())

  val combatants = mutableListOf<CombatantEntity>()
  val vehicles = KairosIslandWorld.spawnVehicles().toMutableList()
  val lootItems = KairosIslandWorld.spawnLoot().toMutableList()
  val tracers = mutableListOf<BulletTracer>()
  private val killFeed = mutableListOf<KillFeedItem>()
  private var killFeedIdSeq = 1L

  // Airplane flight path across island
  var planeX = -210f
  var planeY = 128f
  var planeZ = -95f
  val planeDirX = 0.89f
  val planeDirZ = 0.45f
  var planeProgress = 0f

  // Shrinking Safe Zone
  var zonePhase = 1
  var zoneCenterX = 0f
  var zoneCenterZ = 0f
  var zoneRadius = 215f
  var nextZoneCenterX = (rng.nextFloat() - 0.5f) * 65f
  var nextZoneCenterZ = (rng.nextFloat() - 0.5f) * 65f
  var nextZoneRadius = 150f
  var zoneCountdownSec = 22f
  var isZoneShrinking = false

  // Camera & Input State
  @Volatile var moveInputX = 0f
  @Volatile var moveInputY = 0f
  @Volatile var isSprinting = false
  @Volatile var isFpsCamera = false
  @Volatile var isAdsAiming = false
  @Volatile var isFiringHeld = false

  var hitMarkerAlpha = 0f
  var muzzleFlashAlpha = 0f
  var matchElapsedSec = 0f
  var antiCheatFlags = 0
  private var stormTickAccum = 0f
  private var zoneWarningCooldown = 0f

  // Performance & 4GB RAM Telemetry
  var currentFps = 60
  var dynamicResolutionScale = graphicsTier.resolutionScale
  private var slowFrameStreak = 0

  val localPlayer: CombatantEntity
    get() = combatants.first()

  init {
    val botNames = listOf(
      "Kestrel", "NovaStrike", "BlazeUnit", "Raptor7", "GhostPulse", "Zenith", "IronClad",
      "Vortex", "EchoWolf", "Cobalt", "ApexFang", "Mirage", "TitanZero", "Sirocco",
      "Tempest", "Onyx", "Vector", "PulseNine", "Drifter", "Sabre", "Pyro", "Volt",
      "RangerX", "Shadow", "Aegis", "Nomad", "Helios", "Cinder", "Strider", "Kodiak",
      "Zephyr", "Lynx", "Corsair", "Atlas", "Wraith", "Phoenix", "Reaper", "Orion",
      "Maverick", "Banshee", "Sentinel", "Falcon", "Scorpion", "Viper", "Delta", "Omega",
      "Hyperion", "Spartan", "Krait"
    )

    // Slot 0: Local Human Operative
    combatants += CombatantEntity(
      id = localUid,
      callsign = localCallsign,
      skin = localSkin,
      isHumanLocal = true,
      isRemoteOnline = false,
      squadId = 1,
      x = planeX,
      y = planeY,
      z = planeZ,
      yawDeg = 60f,
      weapon = WeaponType.AR_APEX,
      secondaryWeapon = WeaponType.SMG_VIPER,
      ammoInMag = WeaponType.AR_APEX.magSize,
      reserveAmmo = 90,
      stage = DropStage.BOARDING_PLANE
    )

    // Slots 1..49: 49 AI Combatants (squadmates assigned when DUO/SQUAD)
    val squadmatesCount = mode.squadSize - 1
    for (i in 1..49) {
      val isAlly = i <= squadmatesCount
      val skin = OperativeSkin.entries[i % OperativeSkin.entries.size]
      val weapon = WeaponType.entries[i % WeaponType.entries.size]
      combatants += CombatantEntity(
        id = "bot_$i",
        callsign = if (isAlly) "SQ-${botNames[i - 1]}" else botNames[i - 1],
        skin = skin,
        isHumanLocal = false,
        isRemoteOnline = false,
        squadId = if (isAlly) 1 else (i / mode.squadSize) + 2,
        x = planeX,
        y = planeY,
        z = planeZ,
        yawDeg = rng.nextFloat() * 360f,
        weapon = weapon,
        secondaryWeapon = null,
        ammoInMag = weapon.magSize,
        reserveAmmo = 180,
        stage = DropStage.BOARDING_PLANE,
        aiDecisionTimer = 1.5f + rng.nextFloat() * 4.5f,
        aiTargetX = nextZoneCenterX + (rng.nextFloat() - 0.5f) * 90f,
        aiTargetZ = nextZoneCenterZ + (rng.nextFloat() - 0.5f) * 90f
      )
    }
  }

  fun mergeRemoteOnlinePlayers(remotePlayers: List<MatchCombatant>) {
    var slotIndex = 49
    for (remote in remotePlayers) {
      if (remote.playerId == localUid) continue
      val existing = combatants.firstOrNull { it.id == remote.playerId }
      if (existing != null) {
        existing.x = remote.posX.toFloat()
        existing.y = remote.posY.toFloat()
        existing.z = remote.posZ.toFloat()
        existing.yawDeg = remote.yawDeg.toFloat()
        existing.health = remote.health.toInt()
        existing.alive = remote.alive
        existing.kills = remote.kills.toInt()
        existing.weapon = WeaponType.fromRaw(remote.weaponId)
        existing.micActive = remote.micActive
        if (existing.stage == DropStage.BOARDING_PLANE && remote.posY < 115.0) {
          existing.stage = DropStage.COMBAT
        }
      } else if (slotIndex > mode.squadSize) {
        // Replace a bot slot with the real online human player!
        val squadId = if (mode != BattleMode.SOLO && remote.squadSlot <= mode.squadSize) 1 else 99
        combatants[slotIndex] = CombatantEntity(
          id = remote.playerId,
          callsign = remote.callsign,
          skin = OperativeSkin.fromRaw(remote.skin),
          isHumanLocal = false,
          isRemoteOnline = true,
          squadId = squadId,
          x = remote.posX.toFloat(),
          y = remote.posY.toFloat(),
          z = remote.posZ.toFloat(),
          yawDeg = remote.yawDeg.toFloat(),
          health = remote.health.toInt(),
          alive = remote.alive,
          kills = remote.kills.toInt(),
          weapon = WeaponType.fromRaw(remote.weaponId),
          stage = if (remote.posY < 110.0) DropStage.COMBAT else DropStage.BOARDING_PLANE,
          micActive = remote.micActive
        )
        slotIndex--
      }
    }
  }

  fun step(dtRaw: Float, nowMs: Long) {
    val dt = dtRaw.coerceIn(0.001f, 0.05f)
    matchElapsedSec += dt

    // Adaptive 4GB RAM optimization auto-scaler
    if (dtRaw > 0.028f) {
      slowFrameStreak++
      if (slowFrameStreak > 25 && graphicsTier == GraphicsTier.ULTRA) {
        graphicsTier = GraphicsTier.HIGH
        dynamicResolutionScale = graphicsTier.resolutionScale
        slowFrameStreak = 0
      }
    } else {
      slowFrameStreak = 0
    }

    hitMarkerAlpha = max(0f, hitMarkerAlpha - dt * 2.8f)
    muzzleFlashAlpha = max(0f, muzzleFlashAlpha - dt * 8.5f)
    zoneWarningCooldown = max(0f, zoneWarningCooldown - dt)

    // Update tracers & kill feed
    tracers.removeAll {
      it.lifeSec -= dt
      it.lifeSec <= 0f
    }
    killFeed.removeAll {
      it.ttlSec -= dt
      it.ttlSec <= 0f
    }

    // Move transport plane across Kairos Island
    if (planeProgress < 1f) {
      planeProgress += dt / 11.5f
      planeX = -210f + planeDirX * planeProgress * 440f
      planeZ = -95f + planeDirZ * planeProgress * 440f
    }

    // Update shrinking safe zone
    updateSafeZone(dt)

    val p = localPlayer

    // Update Local Player physics & drop
    if (p.alive && p.stage != DropStage.ENDED) {
      updateLocalPlayer(p, dt, nowMs)
    }

    // Update AI bots & squadmates
    for (i in 1 until combatants.size) {
      val bot = combatants[i]
      if (!bot.alive || bot.isRemoteOnline) continue
      updateBot(bot, dt, nowMs)
    }

    // Storm damage every 1 second
    stormTickAccum += dt
    if (stormTickAccum >= 1.0f) {
      stormTickAccum = 0f
      applyStormDamage()
    }

    // Check Victory / Elimination end state
    val aliveList = combatants.filter { it.alive }
    if (p.stage != DropStage.ENDED) {
      if (!p.alive) {
        p.stage = DropStage.ENDED
        soundCallbacks.onMatchEnd(false)
      } else if (aliveList.size == 1 && aliveList.first().id == p.id) {
        p.stage = DropStage.ENDED
        soundCallbacks.onMatchEnd(true)
      }
    }
  }

  private fun updateSafeZone(dt: Float) {
    if (zonePhase >= 6) return
    zoneCountdownSec -= dt
    if (!isZoneShrinking) {
      if (zoneCountdownSec <= 0f) {
        isZoneShrinking = true
        zoneCountdownSec = 16f
      }
    } else {
      val shrinkStep = dt / 16f
      zoneCenterX += (nextZoneCenterX - zoneCenterX) * shrinkStep * 1.4f
      zoneCenterZ += (nextZoneCenterZ - zoneCenterZ) * shrinkStep * 1.4f
      zoneRadius = max(nextZoneRadius, zoneRadius - (zoneRadius - nextZoneRadius + 4f) * shrinkStep)
      if (zoneCountdownSec <= 0f || zoneRadius <= nextZoneRadius + 0.5f) {
        zoneRadius = nextZoneRadius
        isZoneShrinking = false
        zonePhase++
        zoneCountdownSec = 18f
        nextZoneRadius = when (zonePhase) {
          2 -> 95f
          3 -> 52f
          4 -> 24f
          else -> 8f
        }
        nextZoneCenterX = zoneCenterX + (rng.nextFloat() - 0.5f) * (zoneRadius * 0.35f)
        nextZoneCenterZ = zoneCenterZ + (rng.nextFloat() - 0.5f) * (zoneRadius * 0.35f)
      }
    }
  }

  private fun updateLocalPlayer(p: CombatantEntity, dt: Float, nowMs: Long) {
    val prevX = p.x
    val prevZ = p.z

    when (p.stage) {
      DropStage.BOARDING_PLANE -> {
        p.x = planeX
        p.y = planeY - 2f
        p.z = planeZ
        if (planeProgress >= 0.92f) {
          ejectFromPlane()
        }
      }
      DropStage.SKYDIVING, DropStage.PARACHUTE -> {
        val groundY = max(0.3f, KairosIslandWorld.terrainHeight(p.x, p.z))
        if (p.stage == DropStage.SKYDIVING && p.y - groundY <= 36f) {
          p.stage = DropStage.PARACHUTE
        }
        val descentRate = if (p.stage == DropStage.SKYDIVING) 26f else 10.5f
        val glideSpeed = if (p.stage == DropStage.SKYDIVING) 18f else 14f

        val rad = Math.toRadians(p.yawDeg.toDouble())
        val fwdX = sin(rad).toFloat()
        val fwdZ = -cos(rad).toFloat()
        val rightX = cos(rad).toFloat()
        val rightZ = sin(rad).toFloat()

        p.x += (rightX * moveInputX + fwdX * (-moveInputY)) * glideSpeed * dt
        p.z += (rightZ * moveInputX + fwdZ * (-moveInputY)) * glideSpeed * dt
        p.y -= descentRate * dt
        p.x = p.x.coerceIn(-ISLAND_HALF_SIZE, ISLAND_HALF_SIZE)
        p.z = p.z.coerceIn(-ISLAND_HALF_SIZE, ISLAND_HALF_SIZE)

        if (p.y <= groundY) {
          p.y = groundY
          p.stage = DropStage.COMBAT
        }
      }
      DropStage.COMBAT -> {
        // Reload completion
        if (p.reloadingUntilMs > 0L && nowMs >= p.reloadingUntilMs) {
          val needed = p.weapon.magSize - p.ammoInMag
          val take = min(needed, p.reserveAmmo)
          p.ammoInMag += take
          p.reserveAmmo -= take
          p.reloadingUntilMs = 0L
        }

        val vId = p.vehicleId
        if (vId != null && vId in vehicles.indices) {
          val veh = vehicles[vId]
          val throttle = -moveInputY
          val steer = moveInputX
          veh.speed = (veh.speed + throttle * 22f * dt).coerceIn(-10f, 24f)
          if (kotlin.math.abs(throttle) < 0.08f) {
            veh.speed *= (1f - min(1f, dt * 2.5f))
          }
          veh.yawDeg += steer * 110f * dt * (if (veh.speed >= 0f) 1f else -1f)
          val vRad = Math.toRadians(veh.yawDeg.toDouble())
          val nx = veh.x + sin(vRad).toFloat() * veh.speed * dt
          val nz = veh.z - cos(vRad).toFloat() * veh.speed * dt
          val (rx, rz) = KairosIslandWorld.resolveMovementCollision(nx, nz, 1.6f)
          veh.x = rx
          veh.z = rz
          veh.y = max(0.2f, KairosIslandWorld.terrainHeight(rx, rz))
          p.x = veh.x
          p.y = veh.y + 0.9f
          p.z = veh.z
          p.yawDeg = veh.yawDeg
        } else {
          val baseSpeed = when {
            p.crouched -> 3.6f
            isAdsAiming -> 4.2f
            isSprinting -> 9.2f
            else -> 6.6f
          }
          val rad = Math.toRadians(p.yawDeg.toDouble())
          val fwdX = sin(rad).toFloat()
          val fwdZ = -cos(rad).toFloat()
          val rightX = cos(rad).toFloat()
          val rightZ = sin(rad).toFloat()

          val moveVecX = rightX * moveInputX + fwdX * (-moveInputY)
          val moveVecZ = rightZ * moveInputX + fwdZ * (-moveInputY)
          val mag = sqrt(moveVecX * moveVecX + moveVecZ * moveVecZ)
          val normX = if (mag > 1f) moveVecX / mag else moveVecX
          val normZ = if (mag > 1f) moveVecZ / mag else moveVecZ

          if (mag > 0.05f) {
            p.stridePhase += dt * (if (isSprinting) 13f else 9f)
          }

          val nextX = p.x + normX * baseSpeed * dt
          val nextZ = p.z + normZ * baseSpeed * dt
          val (rx, rz) = KairosIslandWorld.resolveMovementCollision(nextX, nextZ, 0.6f)

          // Server-authoritative Anti-Cheat speed verification
          val stepDist = sqrt((rx - prevX) * (rx - prevX) + (rz - prevZ) * (rz - prevZ))
          val maxAllowedStep = (baseSpeed * 1.35f) * dt + 0.1f
          if (stepDist > maxAllowedStep) {
            antiCheatFlags++
          } else {
            p.x = rx
            p.z = rz
          }

          val groundY = max(0.1f, KairosIslandWorld.terrainHeight(p.x, p.z))
          p.vy -= 18f * dt
          p.y += p.vy * dt
          if (p.y <= groundY) {
            p.y = groundY
            p.vy = 0f
          }

          // Auto-collect nearby ammo / medkits
          autoPickupLoot(p)
        }

        // Continuous firing while fire button held
        if (isFiringHeld && p.vehicleId == null) {
          fireLocalWeapon(nowMs)
        }
      }
      DropStage.ENDED -> Unit
    }
  }

  private fun autoPickupLoot(p: CombatantEntity) {
    for (item in lootItems) {
      if (item.collected) continue
      val dx = item.x - p.x
      val dz = item.z - p.z
      if (dx * dx + dz * dz < 4.5f) {
        when (item.kind) {
          LootKind.MEDKIT -> {
            item.collected = true
            p.medkits = min(6, p.medkits + 1)
            soundCallbacks.onLootPickup()
          }
          LootKind.ARMOR -> if (p.armor < 100) {
            item.collected = true
            p.armor = min(100, p.armor + 50)
            soundCallbacks.onLootPickup()
          }
          LootKind.AMMO -> {
            item.collected = true
            p.reserveAmmo += 45
            soundCallbacks.onLootPickup()
          }
          LootKind.WEAPON -> Unit // Weapons picked up via contextual LOOT button or swap
        }
      }
    }
  }

  fun ejectFromPlane() {
    val p = localPlayer
    if (p.stage == DropStage.BOARDING_PLANE) {
      p.stage = DropStage.SKYDIVING
      p.x = planeX
      p.y = planeY - 4f
      p.z = planeZ
    }
  }

  fun deployParachuteEarly() {
    val p = localPlayer
    if (p.stage == DropStage.SKYDIVING) {
      p.stage = DropStage.PARACHUTE
    }
  }

  fun lookDelta(dx: Float, dy: Float) {
    val p = localPlayer
    val sens = if (isAdsAiming) 0.14f else 0.28f
    p.yawDeg = (p.yawDeg + dx * sens) % 360f
    p.pitchDeg = (p.pitchDeg - dy * sens).coerceIn(-68f, 68f)
  }

  fun jump() {
    val p = localPlayer
    if (p.stage == DropStage.BOARDING_PLANE) {
      ejectFromPlane()
      return
    }
    if (p.stage == DropStage.COMBAT && p.vehicleId == null) {
      val groundY = max(0.1f, KairosIslandWorld.terrainHeight(p.x, p.z))
      if (p.y <= groundY + 0.15f) {
        p.vy = 7.4f
        p.crouched = false
      }
    }
  }

  fun toggleCamera() {
    isFpsCamera = !isFpsCamera
  }

  fun toggleCrouch() {
    val p = localPlayer
    if (p.stage == DropStage.COMBAT && p.vehicleId == null) {
      p.crouched = !p.crouched
    }
  }

  fun reload(nowMs: Long) {
    val p = localPlayer
    if (p.stage == DropStage.COMBAT && p.reloadingUntilMs == 0L && p.ammoInMag < p.weapon.magSize && p.reserveAmmo > 0) {
      p.reloadingUntilMs = nowMs + p.weapon.reloadMs
    }
  }

  fun switchWeapon() {
    val p = localPlayer
    val sec = p.secondaryWeapon ?: return
    val prev = p.weapon
    p.weapon = sec
    p.secondaryWeapon = prev
    p.ammoInMag = min(p.ammoInMag, p.weapon.magSize).coerceAtLeast(p.weapon.magSize / 2)
    p.reloadingUntilMs = 0L
  }

  fun useMedkit() {
    val p = localPlayer
    if (p.stage == DropStage.COMBAT && p.medkits > 0 && p.health < 100) {
      p.medkits--
      p.health = min(100, p.health + 45)
      soundCallbacks.onLootPickup()
    }
  }

  fun interactNearby(nowMs: Long) {
    val p = localPlayer
    if (p.stage != DropStage.COMBAT) return

    // Exit vehicle if currently driving
    val currentVeh = p.vehicleId
    if (currentVeh != null) {
      vehicles.getOrNull(currentVeh)?.driverId = null
      p.vehicleId = null
      p.x += 2.0f
      return
    }

    // Enter nearby vehicle
    val nearbyVeh = vehicles.firstOrNull { v ->
      v.driverId == null && distSq2D(p.x, p.z, v.x, v.z) < 18f
    }
    if (nearbyVeh != null) {
      nearbyVeh.driverId = p.id
      p.vehicleId = nearbyVeh.id
      return
    }

    // Pick up nearby weapon loot
    val nearbyWeapon = lootItems.firstOrNull { item ->
      !item.collected && item.kind == LootKind.WEAPON && distSq2D(p.x, p.z, item.x, item.z) < 10f
    }
    if (nearbyWeapon != null && nearbyWeapon.weaponType != null) {
      nearbyWeapon.collected = true
      p.secondaryWeapon = p.weapon
      p.weapon = nearbyWeapon.weaponType
      p.ammoInMag = nearbyWeapon.weaponType.magSize
      p.reserveAmmo += nearbyWeapon.weaponType.magSize * 2
      p.reloadingUntilMs = 0L
      soundCallbacks.onLootPickup()
    } else if (p.ammoInMag == 0) {
      reload(nowMs)
    }
  }

  fun fireLocalWeapon(nowMs: Long) {
    val p = localPlayer
    if (!p.alive || p.stage != DropStage.COMBAT || p.vehicleId != null) return
    if (p.reloadingUntilMs > 0L) return
    if (nowMs - p.lastShotAtMs < p.weapon.fireCooldownMs) return
    if (p.ammoInMag <= 0) {
      reload(nowMs)
      return
    }

    p.lastShotAtMs = nowMs
    p.ammoInMag--
    muzzleFlashAlpha = 1f
    soundCallbacks.onGunshot(p.weapon)

    val eyeHeight = if (p.crouched) 1.05f else 1.55f
    val origin = Vec3(p.x, p.y + eyeHeight, p.z)
    val yawRad = Math.toRadians(p.yawDeg.toDouble())
    val pitchRad = Math.toRadians(p.pitchDeg.toDouble())
    val cosP = cos(pitchRad).toFloat()
    val baseDir = Vec3(
      (sin(yawRad) * cosP).toFloat(),
      sin(pitchRad).toFloat(),
      (-cos(yawRad) * cosP).toFloat()
    ).normalized()

    val spreadScale = if (isAdsAiming) 0.35f else 1.0f
    var anyHit = false
    var anyKill = false

    repeat(p.weapon.pellets) {
      val spreadRad = Math.toRadians((p.weapon.spreadDeg * spreadScale).toDouble()).toFloat()
      val dir = Vec3(
        baseDir.x + (rng.nextFloat() - 0.5f) * spreadRad,
        baseDir.y + (rng.nextFloat() - 0.5f) * spreadRad,
        baseDir.z + (rng.nextFloat() - 0.5f) * spreadRad
      ).normalized()

      val wallDist = KairosIslandWorld.rayBlockedByBuildings(origin, dir, p.weapon.range)
      var hitTarget: CombatantEntity? = null
      var bestDist = wallDist

      for (target in combatants) {
        if (!target.alive || target.id == p.id || target.squadId == p.squadId) continue
        if (target.stage == DropStage.BOARDING_PLANE) continue
        val tCenter = Vec3(target.x, target.y + 1.0f, target.z)
        val toTarget = tCenter - origin
        val proj = toTarget.x * dir.x + toTarget.y * dir.y + toTarget.z * dir.z
        if (proj <= 0.5f || proj >= bestDist) continue
        val closestPt = origin + dir * proj
        val perpDist = (tCenter - closestPt).length()
        if (perpDist <= 0.85f) {
          bestDist = proj
          hitTarget = target
        }
      }

      val tracerEnd = origin + dir * bestDist
      tracers += BulletTracer(origin + Vec3(0f, -0.15f, 0f), tracerEnd, p.weapon.colorHex)

      if (hitTarget != null) {
        anyHit = true
        val killed = applyDamage(attacker = p, victim = hitTarget, rawDamage = p.weapon.damage)
        if (killed) anyKill = true
      }
    }

    if (anyHit) {
      hitMarkerAlpha = 1f
      soundCallbacks.onHitMarker(anyKill)
    }

    if (p.ammoInMag == 0 && p.reserveAmmo > 0) {
      reload(nowMs)
    }
  }

  private fun updateBot(bot: CombatantEntity, dt: Float, nowMs: Long) {
    when (bot.stage) {
      DropStage.BOARDING_PLANE -> {
        bot.x = planeX
        bot.y = planeY - 2f
        bot.z = planeZ
        bot.aiDecisionTimer -= dt
        if (bot.aiDecisionTimer <= 0f || planeProgress > 0.88f) {
          bot.stage = DropStage.SKYDIVING
          bot.aiTargetX = nextZoneCenterX + (rng.nextFloat() - 0.5f) * 140f
          bot.aiTargetZ = nextZoneCenterZ + (rng.nextFloat() - 0.5f) * 140f
        }
      }
      DropStage.SKYDIVING, DropStage.PARACHUTE -> {
        val groundY = max(0.3f, KairosIslandWorld.terrainHeight(bot.x, bot.z))
        if (bot.y - groundY <= 34f) bot.stage = DropStage.PARACHUTE
        val dx = bot.aiTargetX - bot.x
        val dz = bot.aiTargetZ - bot.z
        val dist = sqrt(dx * dx + dz * dz).coerceAtLeast(1f)
        bot.x += (dx / dist) * 12f * dt
        bot.z += (dz / dist) * 12f * dt
        bot.y -= (if (bot.stage == DropStage.SKYDIVING) 22f else 11f) * dt
        if (bot.y <= groundY) {
          bot.y = groundY
          bot.stage = DropStage.COMBAT
        }
      }
      DropStage.COMBAT -> {
        // Move toward safe zone & tactical waypoints
        val distFromZone = sqrt((bot.x - zoneCenterX) * (bot.x - zoneCenterX) + (bot.z - zoneCenterZ) * (bot.z - zoneCenterZ))
        bot.aiDecisionTimer -= dt
        if (distFromZone > zoneRadius * 0.85f) {
          bot.aiTargetX = zoneCenterX + (rng.nextFloat() - 0.5f) * (zoneRadius * 0.4f)
          bot.aiTargetZ = zoneCenterZ + (rng.nextFloat() - 0.5f) * (zoneRadius * 0.4f)
        } else if (bot.aiDecisionTimer <= 0f) {
          bot.aiDecisionTimer = 3f + rng.nextFloat() * 4f
          bot.aiTargetX = (bot.x + (rng.nextFloat() - 0.5f) * 55f).coerceIn(-180f, 180f)
          bot.aiTargetZ = (bot.z + (rng.nextFloat() - 0.5f) * 55f).coerceIn(-180f, 180f)
        }

        // Find nearest enemy in range
        var nearestEnemy: CombatantEntity? = null
        var bestEnemyDistSq = 68f * 68f
        for (other in combatants) {
          if (!other.alive || other.id == bot.id || other.squadId == bot.squadId) continue
          if (other.stage != DropStage.COMBAT) continue
          val d2 = distSq2D(bot.x, bot.z, other.x, other.z)
          if (d2 < bestEnemyDistSq) {
            bestEnemyDistSq = d2
            nearestEnemy = other
          }
        }

        if (nearestEnemy != null) {
          val dx = nearestEnemy.x - bot.x
          val dz = nearestEnemy.z - bot.z
          bot.yawDeg = Math.toDegrees(atan2(dx.toDouble(), (-dz).toDouble())).toFloat()

          // Strafe / close distance
          if (bestEnemyDistSq > 16f * 16f) {
            val d = sqrt(bestEnemyDistSq)
            val (rx, rz) = KairosIslandWorld.resolveMovementCollision(
              bot.x + (dx / d) * 4.5f * dt,
              bot.z + (dz / d) * 4.5f * dt,
              0.55f
            )
            bot.x = rx; bot.z = rz
            bot.stridePhase += dt * 8f
          }

          // Fire at target if line of sight clear
          if (nowMs - bot.lastShotAtMs > bot.weapon.fireCooldownMs * 3L) {
            bot.lastShotAtMs = nowMs
            val origin = Vec3(bot.x, bot.y + 1.45f, bot.z)
            val targetPos = Vec3(nearestEnemy.x, nearestEnemy.y + 1.1f, nearestEnemy.z)
            val dir = (targetPos - origin).normalized()
            val targetDist = (targetPos - origin).length()
            val wallDist = KairosIslandWorld.rayBlockedByBuildings(origin, dir, targetDist)
            if (wallDist >= targetDist - 0.3f) {
              tracers += BulletTracer(origin, targetPos, bot.weapon.colorHex)
              // Balanced bot accuracy (gives fair mobile gameplay!)
              val hitChance = if (nearestEnemy.isHumanLocal) 0.24f else 0.38f
              if (rng.nextFloat() < hitChance) {
                val dmg = (bot.weapon.damage * if (nearestEnemy.isHumanLocal) 0.45f else 0.75f).toInt().coerceAtLeast(5)
                applyDamage(bot, nearestEnemy, dmg)
              }
            }
          }
        } else {
          val dx = bot.aiTargetX - bot.x
          val dz = bot.aiTargetZ - bot.z
          val d = sqrt(dx * dx + dz * dz)
          if (d > 2f) {
            bot.yawDeg = Math.toDegrees(atan2(dx.toDouble(), (-dz).toDouble())).toFloat()
            val (rx, rz) = KairosIslandWorld.resolveMovementCollision(
              bot.x + (dx / d) * 5.2f * dt,
              bot.z + (dz / d) * 5.2f * dt,
              0.55f
            )
            bot.x = rx; bot.z = rz
            bot.stridePhase += dt * 9f
          }
        }
        bot.y = max(0.1f, KairosIslandWorld.terrainHeight(bot.x, bot.z))
      }
      DropStage.ENDED -> Unit
    }
  }

  private fun applyDamage(attacker: CombatantEntity?, victim: CombatantEntity, rawDamage: Int): Boolean {
    if (!victim.alive) return false
    var remaining = rawDamage
    if (victim.armor > 0) {
      val absorbed = min(victim.armor, (rawDamage * 0.45f).toInt().coerceAtLeast(1))
      victim.armor -= absorbed
      remaining -= absorbed
    }
    victim.health = max(0, victim.health - remaining)
    if (attacker != null) {
      attacker.damageDealt += rawDamage
    }
    if (victim.health == 0) {
      victim.alive = false
      if (attacker != null) {
        attacker.kills++
      }
      killFeed.add(
        0,
        KillFeedItem(
          id = killFeedIdSeq++,
          killer = attacker?.callsign ?: "SAFE ZONE",
          victim = victim.callsign,
          weaponTag = attacker?.weapon?.shortTag ?: "STORM"
        )
      )
      if (killFeed.size > 4) {
        killFeed.removeAt(killFeed.lastIndex)
      }
      return true
    }
    return false
  }

  private fun applyStormDamage() {
    val stormDps = zonePhase * 3 + 2
    for (c in combatants) {
      if (!c.alive || c.stage == DropStage.BOARDING_PLANE) continue
      val dist = sqrt((c.x - zoneCenterX) * (c.x - zoneCenterX) + (c.z - zoneCenterZ) * (c.z - zoneCenterZ))
      if (dist > zoneRadius) {
        if (c.isHumanLocal && zoneWarningCooldown <= 0f) {
          zoneWarningCooldown = 4f
          soundCallbacks.onZoneWarning()
        }
        applyDamage(null, c, stormDps)
      }
    }
  }

  fun snapshotHud(nowMs: Long): HudSnapshot {
    val p = localPlayer
    val aliveCount = combatants.count { it.alive }
    val placement = if (p.alive) aliveCount else (aliveCount + 1).coerceIn(2, 50)
    val nearbyVeh = if (p.vehicleId == null) {
      vehicles.firstOrNull { it.driverId == null && distSq2D(p.x, p.z, it.x, it.z) < 18f }?.id
    } else null

    val nearbyLoot = if (p.vehicleId == null) {
      lootItems.firstOrNull { !it.collected && it.kind == LootKind.WEAPON && distSq2D(p.x, p.z, it.x, it.z) < 10f }
        ?.weaponType?.displayName
    } else null

    val distZone = sqrt((p.x - zoneCenterX) * (p.x - zoneCenterX) + (p.z - zoneCenterZ) * (p.z - zoneCenterZ))
    val runtime = Runtime.getRuntime()
    val ramMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).toInt()

    val dots = combatants.drop(1).filter { it.alive }.map {
      Triple(it.x, it.z, it.squadId == p.squadId)
    }

    return HudSnapshot(
      stage = p.stage,
      aliveCount = aliveCount,
      totalPlayers = combatants.size,
      health = p.health,
      armor = p.armor,
      kills = p.kills,
      damageDealt = p.damageDealt,
      placement = placement,
      weapon = p.weapon,
      secondaryWeapon = p.secondaryWeapon,
      ammoInMag = p.ammoInMag,
      reserveAmmo = p.reserveAmmo,
      isReloading = p.reloadingUntilMs > nowMs,
      medkits = p.medkits,
      isFpsCamera = isFpsCamera,
      isAdsAiming = isAdsAiming,
      isCrouched = p.crouched,
      inVehicle = p.vehicleId != null,
      nearbyVehicleId = nearbyVeh,
      nearbyLootLabel = nearbyLoot,
      zonePhase = zonePhase,
      zoneRadius = zoneRadius,
      nextZoneRadius = nextZoneRadius,
      zoneCenterX = zoneCenterX,
      zoneCenterZ = zoneCenterZ,
      nextZoneCenterX = nextZoneCenterX,
      nextZoneCenterZ = nextZoneCenterZ,
      zoneTimerSec = zoneCountdownSec.toInt().coerceAtLeast(0),
      outsideSafeZone = distZone > zoneRadius && p.stage == DropStage.COMBAT,
      playerX = p.x,
      playerY = p.y,
      playerZ = p.z,
      playerYawDeg = p.yawDeg,
      planeX = planeX,
      planeZ = planeZ,
      killFeed = killFeed.toList(),
      hitMarkerAlpha = hitMarkerAlpha,
      antiCheatFlags = antiCheatFlags,
      fpsEstimate = currentFps,
      ramUsedMb = ramMb,
      activeGfxTier = graphicsTier,
      botDots = dots,
      vehicleDots = vehicles.map { it.x to it.z }
    )
  }

  private fun distSq2D(x1: Float, z1: Float, x2: Float, z2: Float): Float {
    val dx = x1 - x2
    val dz = z1 - z2
    return dx * dx + dz * dz
  }
}
