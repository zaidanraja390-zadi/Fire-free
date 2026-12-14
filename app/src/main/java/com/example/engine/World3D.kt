package com.example.engine

import com.example.data.model.WeaponType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

const val ISLAND_HALF_SIZE = 220f
const val ISLAND_RADIUS = 205f

data class Vec3(val x: Float, val y: Float, val z: Float) {
  operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
  operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
  operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
  fun length(): Float = sqrt(x * x + y * y + z * z)
  fun normalized(): Vec3 {
    val len = length()
    return if (len > 1e-5f) Vec3(x / len, y / len, z / len) else Vec3(0f, 0f, -1f)
  }
}

data class BuildingBox(
  val cx: Float,
  val cz: Float,
  val halfW: Float,
  val halfD: Float,
  val baseY: Float,
  val height: Float,
  val r: Float,
  val g: Float,
  val b: Float,
  val kind: String
)

data class PropTree(
  val x: Float,
  val y: Float,
  val z: Float,
  val scale: Float
)

data class VehicleState(
  val id: Int,
  var x: Float,
  var y: Float,
  var z: Float,
  var yawDeg: Float,
  var speed: Float = 0f,
  var driverId: String? = null,
  var health: Int = 250,
  val r: Float = 0.85f,
  val g: Float = 0.55f,
  val b: Float = 0.12f
)

enum class LootKind { WEAPON, MEDKIT, ARMOR, AMMO }

data class LootItem(
  val id: Int,
  val x: Float,
  val y: Float,
  val z: Float,
  val kind: LootKind,
  val weaponType: WeaponType? = null,
  var collected: Boolean = false
)

object KairosIslandWorld {
  val buildings: List<BuildingBox>
  val trees: List<PropTree>

  init {
    val rng = Random(5050)
    val bList = mutableListOf<BuildingBox>()

    // Central Fortress Compound
    bList += createBuilding(0f, 0f, 7f, 5f, 6.5f, 0.36f, 0.40f, 0.46f, "Command Bunker")
    bList += createBuilding(-16f, 10f, 4.5f, 4.5f, 9.0f, 0.48f, 0.36f, 0.28f, "Watchtower")
    bList += createBuilding(18f, -12f, 5.5f, 3.2f, 4.2f, 0.72f, 0.30f, 0.20f, "Supply Hangar")

    // Airfield Strip & Hangars (East)
    bList += createBuilding(95f, -20f, 9f, 5.5f, 6.0f, 0.34f, 0.42f, 0.48f, "Airfield Hangar")
    bList += createBuilding(95f, 18f, 9f, 5.5f, 6.0f, 0.34f, 0.42f, 0.48f, "Airfield Hangar")
    bList += createBuilding(120f, 0f, 4f, 4f, 10.5f, 0.65f, 0.65f, 0.68f, "ATC Tower")

    // Harbor Containers (South-West)
    bList += createBuilding(-90f, 70f, 5f, 2.2f, 3.2f, 0.85f, 0.34f, 0.14f, "Cargo Orange")
    bList += createBuilding(-76f, 75f, 5f, 2.2f, 3.2f, 0.12f, 0.58f, 0.78f, "Cargo Cyan")
    bList += createBuilding(-84f, 88f, 2.4f, 5f, 3.2f, 0.25f, 0.62f, 0.36f, "Cargo Green")

    // Northern Outpost & Ruins
    bList += createBuilding(-25f, -105f, 6.5f, 5.5f, 5.5f, 0.45f, 0.43f, 0.40f, "North Outpost")
    bList += createBuilding(12f, -112f, 4.5f, 4.5f, 4.8f, 0.52f, 0.44f, 0.36f, "Ruins")

    // Scattered tactical cover crates & huts across the island
    repeat(28) { idx ->
      val angle = rng.nextFloat() * 2f * PI.toFloat()
      val dist = 28f + rng.nextFloat() * 135f
      val x = cos(angle) * dist
      val z = sin(angle) * dist
      if (terrainHeight(x, z) > 1.2f) {
        val w = 2.0f + rng.nextFloat() * 3.0f
        val d = 2.0f + rng.nextFloat() * 3.0f
        val h = 2.4f + rng.nextFloat() * 3.2f
        val palette = when (idx % 3) {
          0 -> Triple(0.55f, 0.42f, 0.30f)
          1 -> Triple(0.32f, 0.44f, 0.52f)
          else -> Triple(0.68f, 0.35f, 0.22f)
        }
        bList += createBuilding(x, z, w, d, h, palette.first, palette.second, palette.third, "Tactical Cover")
      }
    }
    buildings = bList

    val tList = mutableListOf<PropTree>()
    repeat(85) {
      val angle = rng.nextFloat() * 2f * PI.toFloat()
      val dist = 16f + rng.nextFloat() * 172f
      val x = cos(angle) * dist
      val z = sin(angle) * dist
      val y = terrainHeight(x, z)
      if (y > 1.5f && y < 17f && !isInsideAnyBuilding(x, z, 3.0f)) {
        tList += PropTree(x, y, z, 0.8f + rng.nextFloat() * 0.7f)
      }
    }
    trees = tList
  }

  private fun createBuilding(
    cx: Float,
    cz: Float,
    halfW: Float,
    halfD: Float,
    height: Float,
    r: Float,
    g: Float,
    b: Float,
    kind: String
  ): BuildingBox {
    val baseY = terrainHeight(cx, cz) - 0.5f
    return BuildingBox(cx, cz, halfW, halfD, baseY, height, r, g, b, kind)
  }

  fun terrainHeight(x: Float, z: Float): Float {
    val dist = sqrt(x * x + z * z)
    val islandFalloff = ((ISLAND_RADIUS - dist) / 48f).coerceIn(-0.4f, 1.0f)
    if (islandFalloff <= 0f) {
      return islandFalloff * 6f
    }
    // Central volcanic ridge + rolling hills + airfield flatten
    val ridge = expApprox(-(dist * dist) / (58f * 58f)) * 16.5f
    val rolling = (sin(x * 0.042f) * cos(z * 0.038f) * 3.8f) +
      (sin((x + z) * 0.022f) * 2.2f)
    val airfieldMask = expApprox(-((x - 95f) * (x - 95f) + z * z) / (38f * 38f))
    val raw = (1.6f + ridge + rolling) * islandFalloff
    return raw * (1f - airfieldMask * 0.75f) + 3.0f * airfieldMask
  }

  private fun expApprox(v: Float): Float = kotlin.math.exp(v.toDouble()).toFloat()

  fun isInsideAnyBuilding(x: Float, z: Float, pad: Float): Boolean {
    for (b in buildings) {
      if (abs(x - b.cx) < b.halfW + pad && abs(z - b.cz) < b.halfD + pad) return true
    }
    return false
  }

  fun resolveMovementCollision(x: Float, z: Float, radius: Float): Pair<Float, Float> {
    var rx = x.coerceIn(-ISLAND_HALF_SIZE, ISLAND_HALF_SIZE)
    var rz = z.coerceIn(-ISLAND_HALF_SIZE, ISLAND_HALF_SIZE)

    for (b in buildings) {
      val minX = b.cx - b.halfW - radius
      val maxX = b.cx + b.halfW + radius
      val minZ = b.cz - b.halfD - radius
      val maxZ = b.cz + b.halfD + radius
      if (rx in minX..maxX && rz in minZ..maxZ) {
        val dLeft = abs(rx - minX)
        val dRight = abs(maxX - rx)
        val dTop = abs(rz - minZ)
        val dBot = abs(maxZ - rz)
        val m = min(min(dLeft, dRight), min(dTop, dBot))
        when (m) {
          dLeft -> rx = minX
          dRight -> rx = maxX
          dTop -> rz = minZ
          else -> rz = maxZ
        }
      }
    }
    return rx to rz
  }

  fun rayBlockedByBuildings(origin: Vec3, dir: Vec3, maxDist: Float): Float {
    var closest = maxDist
    for (b in buildings) {
      val minX = b.cx - b.halfW
      val maxX = b.cx + b.halfW
      val minY = b.baseY
      val maxY = b.baseY + b.height
      val minZ = b.cz - b.halfD
      val maxZ = b.cz + b.halfD

      val t = rayIntersectsAabb(origin, dir, minX, maxX, minY, maxY, minZ, maxZ)
      if (t != null && t < closest) {
        closest = t
      }
    }
    return closest
  }

  private fun rayIntersectsAabb(
    o: Vec3,
    d: Vec3,
    minX: Float,
    maxX: Float,
    minY: Float,
    maxY: Float,
    minZ: Float,
    maxZ: Float
  ): Float? {
    var tMin = 0f
    var tMax = Float.MAX_VALUE

    fun checkAxis(origin: Float, dir: Float, minB: Float, maxB: Float): Boolean {
      if (abs(dir) < 1e-6f) {
        return origin in minB..maxB
      }
      var t1 = (minB - origin) / dir
      var t2 = (maxB - origin) / dir
      if (t1 > t2) {
        val tmp = t1; t1 = t2; t2 = tmp
      }
      tMin = max(tMin, t1)
      tMax = min(tMax, t2)
      return tMin <= tMax
    }

    if (!checkAxis(o.x, d.x, minX, maxX)) return null
    if (!checkAxis(o.y, d.y, minY, maxY)) return null
    if (!checkAxis(o.z, d.z, minZ, maxZ)) return null
    return if (tMin > 0f) tMin else null
  }

  fun spawnVehicles(): List<VehicleState> {
    val coords = listOf(
      Triple(72f, -8f, 180f),
      Triple(-62f, 52f, 45f),
      Triple(-18f, -72f, 90f),
      Triple(28f, 75f, 270f),
      Triple(122f, 38f, 135f),
      Triple(-118f, -25f, 15f)
    )
    return coords.mapIndexed { idx, (vx, vz, yaw) ->
      VehicleState(
        id = idx,
        x = vx,
        y = terrainHeight(vx, vz),
        z = vz,
        yawDeg = yaw,
        r = if (idx % 2 == 0) 0.90f else 0.15f,
        g = if (idx % 2 == 0) 0.45f else 0.72f,
        b = if (idx % 2 == 0) 0.12f else 0.85f
      )
    }
  }

  fun spawnLoot(): List<LootItem> {
    val rng = Random(9191)
    val items = mutableListOf<LootItem>()
    val weapons = WeaponType.entries
    var idCounter = 1
    repeat(95) { i ->
      val angle = rng.nextFloat() * 2f * PI.toFloat()
      val dist = 10f + rng.nextFloat() * 165f
      val lx = cos(angle) * dist
      val lz = sin(angle) * dist
      if (terrainHeight(lx, lz) > 0.8f && !isInsideAnyBuilding(lx, lz, 1.0f)) {
        val ly = terrainHeight(lx, lz)
        val kind = when {
          i % 4 == 0 -> LootKind.MEDKIT
          i % 5 == 0 -> LootKind.ARMOR
          i % 6 == 0 -> LootKind.AMMO
          else -> LootKind.WEAPON
        }
        val weapon = if (kind == LootKind.WEAPON) weapons[i % weapons.size] else null
        items += LootItem(idCounter++, lx, ly, lz, kind, weapon)
      }
    }
    return items
  }
}
