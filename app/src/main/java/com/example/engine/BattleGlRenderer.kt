package com.example.engine

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.data.model.GraphicsTier
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

class BattleGlRenderer(
  private val simulation: BattleSimulation,
  private val onHudTick: (HudSnapshot) -> Unit
) : GLSurfaceView.Renderer {

  private var programId = 0
  private var posHandle = 0
  private var normalHandle = 0
  private var colorHandle = 0
  private var mvpHandle = 0
  private var modelHandle = 0
  private var fogDistHandle = 0
  private var alphaHandle = 0

  private lateinit var terrainBuffer: FloatBuffer
  private var terrainVertexCount = 0

  private lateinit var oceanBuffer: FloatBuffer
  private var oceanVertexCount = 0

  private lateinit var buildingsBuffer: FloatBuffer
  private var buildingsVertexCount = 0

  private lateinit var treesBuffer: FloatBuffer
  private var treesVertexCount = 0

  private lateinit var unitCubeBuffer: FloatBuffer
  private lateinit var zoneCylinderBuffer: FloatBuffer
  private var zoneVertexCount = 0

  private lateinit var dynamicBuffer: FloatBuffer
  private val dynamicFloats = FloatArray(18000)

  private val viewMatrix = FloatArray(16)
  private val projMatrix = FloatArray(16)
  private val vpMatrix = FloatArray(16)
  private val modelMatrix = FloatArray(16)
  private val mvpMatrix = FloatArray(16)

  private var aspectRatio = 16f / 9f
  private var lastFrameNs = System.nanoTime()
  private var hudAccumSec = 0f
  private var fpsCounter = 0
  private var fpsAccumSec = 0f

  override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
    GLES20.glClearColor(0.46f, 0.72f, 0.94f, 1.0f)
    GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    GLES20.glEnable(GLES20.GL_CULL_FACE)
    GLES20.glCullFace(GLES20.GL_BACK)

    programId = buildShaderProgram()
    posHandle = GLES20.glGetAttribLocation(programId, "aPos")
    normalHandle = GLES20.glGetAttribLocation(programId, "aNormal")
    colorHandle = GLES20.glGetAttribLocation(programId, "aColor")
    mvpHandle = GLES20.glGetUniformLocation(programId, "uMvp")
    modelHandle = GLES20.glGetUniformLocation(programId, "uModel")
    fogDistHandle = GLES20.glGetUniformLocation(programId, "uFogDist")
    alphaHandle = GLES20.glGetUniformLocation(programId, "uAlpha")

    buildStaticTerrain()
    buildOcean()
    buildBuildings()
    buildTrees()
    unitCubeBuffer = allocateFloatBuffer(buildCubeVertices())
    buildZoneCylinder()
    dynamicBuffer = allocateFloatBuffer(dynamicFloats)
    lastFrameNs = System.nanoTime()
  }

  override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
    GLES20.glViewport(0, 0, width, height)
    aspectRatio = width.toFloat() / max(1, height).toFloat()
  }

  override fun onDrawFrame(gl: GL10?) {
    val nowNs = System.nanoTime()
    val dt = ((nowNs - lastFrameNs) / 1_000_000_000.0f).coerceIn(0.001f, 0.06f)
    lastFrameNs = nowNs

    fpsCounter++
    fpsAccumSec += dt
    if (fpsAccumSec >= 0.5f) {
      simulation.currentFps = (fpsCounter / fpsAccumSec).toInt().coerceIn(1, 120)
      fpsCounter = 0
      fpsAccumSec = 0f
    }

    val nowMs = System.currentTimeMillis()
    simulation.step(dt, nowMs)

    hudAccumSec += dt
    if (hudAccumSec >= 0.08f) {
      hudAccumSec = 0f
      onHudTick(simulation.snapshotHud(nowMs))
    }

    val tier = simulation.graphicsTier
    val fov = when {
      simulation.isAdsAiming -> 38f
      simulation.isFpsCamera -> 68f
      else -> 62f
    }
    Matrix.perspectiveM(projMatrix, 0, fov, aspectRatio, 0.2f, tier.viewDistance + 90f)
    setupCamera()
    Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
    GLES20.glUseProgram(programId)
    GLES20.glUniform1f(fogDistHandle, tier.viewDistance)

    // 1. Static Island Terrain, Ocean, Buildings, Trees
    Matrix.setIdentityM(modelMatrix, 0)
    GLES20.glUniform1f(alphaHandle, 1.0f)
    drawBuffer(oceanBuffer, oceanVertexCount, modelMatrix)
    drawBuffer(terrainBuffer, terrainVertexCount, modelMatrix)
    drawBuffer(buildingsBuffer, buildingsVertexCount, modelMatrix)
    drawBuffer(treesBuffer, treesVertexCount, modelMatrix)

    // 2. Dynamic Loot Pickups & Vehicles
    drawLootItems(tier)
    drawVehicles()

    // 3. Transport Airplane
    if (simulation.planeProgress < 1f) {
      drawTransportPlane()
    }

    // 4. Operatives (Local TPS body or Enemies/Squadmates)
    drawCombatants(tier)

    // 5. FPS Weapon Viewmodel when in First-Person mode
    val p = simulation.localPlayer
    if (simulation.isFpsCamera && p.alive && p.stage == DropStage.COMBAT && p.vehicleId == null) {
      drawFpsWeaponViewmodel(p)
    }

    // 6. Bullet Tracers
    drawTracers()

    // 7. Translucent Safe Zone Wall
    drawSafeZoneWall()
  }

  private fun setupCamera() {
    val p = simulation.localPlayer
    val yawRad = Math.toRadians(p.yawDeg.toDouble())
    val pitchRad = Math.toRadians(p.pitchDeg.toDouble())
    val fwdX = (sin(yawRad) * cos(pitchRad)).toFloat()
    val fwdY = sin(pitchRad).toFloat()
    val fwdZ = (-cos(yawRad) * cos(pitchRad)).toFloat()

    when (p.stage) {
      DropStage.BOARDING_PLANE -> {
        val eyeX = simulation.planeX - simulation.planeDirX * 16f
        val eyeY = simulation.planeY + 7f
        val eyeZ = simulation.planeZ - simulation.planeDirZ * 16f
        Matrix.setLookAtM(
          viewMatrix, 0,
          eyeX, eyeY, eyeZ,
          simulation.planeX + simulation.planeDirX * 12f,
          simulation.planeY - 4f,
          simulation.planeZ + simulation.planeDirZ * 12f,
          0f, 1f, 0f
        )
      }
      DropStage.SKYDIVING, DropStage.PARACHUTE -> {
        val dist = if (p.stage == DropStage.PARACHUTE) 7.5f else 6.0f
        val eyeX = p.x - fwdX * dist
        val eyeY = p.y + 3.2f - fwdY * 2.5f
        val eyeZ = p.z - fwdZ * dist
        Matrix.setLookAtM(
          viewMatrix, 0,
          eyeX, eyeY, eyeZ,
          p.x + fwdX * 15f, p.y - 4f + fwdY * 10f, p.z + fwdZ * 15f,
          0f, 1f, 0f
        )
      }
      DropStage.COMBAT, DropStage.ENDED -> {
        val eyeHeight = if (p.crouched) 1.05f else 1.58f
        if (simulation.isFpsCamera && p.vehicleId == null) {
          val eyeX = p.x
          val eyeY = p.y + eyeHeight
          val eyeZ = p.z
          Matrix.setLookAtM(
            viewMatrix, 0,
            eyeX, eyeY, eyeZ,
            eyeX + fwdX * 20f, eyeY + fwdY * 20f, eyeZ + fwdZ * 20f,
            0f, 1f, 0f
          )
        } else {
          val chaseDist = when {
            p.vehicleId != null -> 7.2f
            simulation.isAdsAiming -> 2.1f
            else -> 4.3f
          }
          val rightX = cos(yawRad).toFloat()
          val rightZ = sin(yawRad).toFloat()
          val shoulderOffset = if (p.vehicleId != null) 0f else 0.55f
          val targetX = p.x + rightX * shoulderOffset
          val targetY = p.y + eyeHeight
          val targetZ = p.z + rightZ * shoulderOffset

          var eyeX = targetX - fwdX * chaseDist
          var eyeY = targetY + 0.55f - fwdY * chaseDist * 0.75f
          var eyeZ = targetZ - fwdZ * chaseDist
          val minTerrainY = KairosIslandWorld.terrainHeight(eyeX, eyeZ) + 0.6f
          if (eyeY < minTerrainY) eyeY = minTerrainY

          Matrix.setLookAtM(
            viewMatrix, 0,
            eyeX, eyeY, eyeZ,
            targetX + fwdX * 25f, targetY + fwdY * 25f, targetZ + fwdZ * 25f,
            0f, 1f, 0f
          )
        }
      }
    }
  }

  private fun drawLootItems(tier: GraphicsTier) {
    val p = simulation.localPlayer
    val maxDistSq = (tier.viewDistance * 0.55f) * (tier.viewDistance * 0.55f)
    for (item in simulation.lootItems) {
      if (item.collected) continue
      val dx = item.x - p.x
      val dz = item.z - p.z
      if (dx * dx + dz * dz > maxDistSq) continue

      val (r, g, b) = when (item.kind) {
        LootKind.WEAPON -> Triple(1.0f, 0.58f, 0.10f)
        LootKind.MEDKIT -> Triple(0.18f, 0.95f, 0.52f)
        LootKind.ARMOR -> Triple(0.05f, 0.85f, 1.0f)
        LootKind.AMMO -> Triple(0.95f, 0.85f, 0.25f)
      }
      drawBox(item.x, item.y + 0.35f, item.z, 0.45f, 0.35f, 0.45f, 0f, r, g, b)
      // Glowing indicator beacon
      drawBox(item.x, item.y + 1.3f, item.z, 0.08f, 1.4f, 0.08f, 0f, r, g, b)
    }
  }

  private fun drawVehicles() {
    for (v in simulation.vehicles) {
      // Buggy chassis
      drawBox(v.x, v.y + 0.55f, v.z, 1.4f, 0.55f, 2.5f, v.yawDeg, v.r, v.g, v.b)
      // Rollcage / cabin
      drawBox(v.x, v.y + 1.15f, v.z - 0.1f, 1.1f, 0.55f, 1.3f, v.yawDeg, 0.18f, 0.22f, 0.28f)
      // Wheels
      drawBox(v.x - 0.72f, v.y + 0.3f, v.z - 0.8f, 0.25f, 0.32f, 0.45f, v.yawDeg, 0.1f, 0.1f, 0.12f)
      drawBox(v.x + 0.72f, v.y + 0.3f, v.z - 0.8f, 0.25f, 0.32f, 0.45f, v.yawDeg, 0.1f, 0.1f, 0.12f)
      drawBox(v.x - 0.72f, v.y + 0.3f, v.z + 0.8f, 0.25f, 0.32f, 0.45f, v.yawDeg, 0.1f, 0.1f, 0.12f)
      drawBox(v.x + 0.72f, v.y + 0.3f, v.z + 0.8f, 0.25f, 0.32f, 0.45f, v.yawDeg, 0.1f, 0.1f, 0.12f)
    }
  }

  private fun drawTransportPlane() {
    val yaw = Math.toDegrees(atan2Approx(simulation.planeDirX, -simulation.planeDirZ)).toFloat()
    drawBox(simulation.planeX, simulation.planeY, simulation.planeZ, 3.0f, 2.4f, 14.0f, yaw, 0.28f, 0.34f, 0.42f)
    drawBox(simulation.planeX, simulation.planeY + 0.2f, simulation.planeZ, 18.0f, 0.35f, 2.8f, yaw, 0.85f, 0.35f, 0.12f)
    drawBox(simulation.planeX, simulation.planeY + 2.2f, simulation.planeZ - 5.5f, 0.4f, 3.0f, 2.4f, yaw, 0.95f, 0.45f, 0.15f)
  }

  private fun drawCombatants(tier: GraphicsTier) {
    val local = simulation.localPlayer
    val maxDistSq = tier.viewDistance * tier.viewDistance
    for (c in simulation.combatants) {
      if (!c.alive || c.stage == DropStage.BOARDING_PLANE || c.vehicleId != null) continue
      if (c.isHumanLocal && simulation.isFpsCamera && c.stage == DropStage.COMBAT) continue
      val dx = c.x - local.x
      val dz = c.z - local.z
      if (!c.isHumanLocal && dx * dx + dz * dz > maxDistSq) continue

      val colorInt = c.skin.primaryHex
      val cr = ((colorInt shr 16) and 0xFF) / 255f
      val cg = ((colorInt shr 8) and 0xFF) / 255f
      val cb = (colorInt and 0xFF) / 255f

      val bodyScaleY = if (c.crouched) 0.72f else 1.0f
      val swing = sin(c.stridePhase) * 0.22f

      // Legs
      drawBox(c.x - 0.15f, c.y + 0.40f * bodyScaleY, c.z + swing * 0.3f, 0.22f, 0.78f * bodyScaleY, 0.24f, c.yawDeg, 0.15f, 0.18f, 0.24f)
      drawBox(c.x + 0.15f, c.y + 0.40f * bodyScaleY, c.z - swing * 0.3f, 0.22f, 0.78f * bodyScaleY, 0.24f, c.yawDeg, 0.15f, 0.18f, 0.24f)
      // Armored Torso
      drawBox(c.x, c.y + 1.05f * bodyScaleY, c.z, 0.56f, 0.68f * bodyScaleY, 0.32f, c.yawDeg, cr, cg, cb)
      // Helmet / Head
      drawBox(c.x, c.y + 1.56f * bodyScaleY, c.z, 0.36f, 0.36f, 0.36f, c.yawDeg, 0.14f, 0.16f, 0.20f)
      // Glowing Tactical Visor
      val yawRad = Math.toRadians(c.yawDeg.toDouble())
      val vx = c.x + sin(yawRad).toFloat() * 0.19f
      val vz = c.z - cos(yawRad).toFloat() * 0.19f
      val isAlly = c.squadId == local.squadId
      drawBox(
        vx, c.y + 1.58f * bodyScaleY, vz,
        0.28f, 0.12f, 0.08f, c.yawDeg,
        if (isAlly) 0.0f else 1.0f,
        if (isAlly) 0.90f else 0.25f,
        if (isAlly) 1.0f else 0.25f
      )
      // Weapon held
      val wx = c.x + sin(yawRad).toFloat() * 0.38f + cos(yawRad).toFloat() * 0.25f
      val wz = c.z - cos(yawRad).toFloat() * 0.38f + sin(yawRad).toFloat() * 0.25f
      drawBox(wx, c.y + 1.12f * bodyScaleY, wz, 0.11f, 0.14f, 0.65f, c.yawDeg, 0.22f, 0.24f, 0.28f)

      // Parachute canopy if dropping
      if (c.stage == DropStage.PARACHUTE) {
        drawBox(c.x, c.y + 3.4f, c.z, 2.8f, 0.55f, 1.8f, c.yawDeg, cr, cg, cb)
      }
    }
  }

  private fun drawFpsWeaponViewmodel(p: CombatantEntity) {
    val yawRad = Math.toRadians(p.yawDeg.toDouble())
    val pitchRad = Math.toRadians(p.pitchDeg.toDouble())
    val fwdX = (sin(yawRad) * cos(pitchRad)).toFloat()
    val fwdY = sin(pitchRad).toFloat()
    val fwdZ = (-cos(yawRad) * cos(pitchRad)).toFloat()
    val rightX = cos(yawRad).toFloat()
    val rightZ = sin(yawRad).toFloat()

    val offsetRight = if (simulation.isAdsAiming) 0.04f else 0.24f
    val offsetDown = if (simulation.isAdsAiming) -0.14f else -0.22f
    val eyeY = p.y + (if (p.crouched) 1.05f else 1.58f)

    val gx = p.x + fwdX * 0.52f + rightX * offsetRight
    val gy = eyeY + fwdY * 0.52f + offsetDown
    val gz = p.z + fwdZ * 0.52f + rightZ * offsetRight

    val cHex = p.weapon.colorHex
    val r = ((cHex shr 16) and 0xFF) / 255f
    val g = ((cHex shr 8) and 0xFF) / 255f
    val b = (cHex and 0xFF) / 255f
    drawBox(gx, gy, gz, 0.09f, 0.11f, 0.58f, p.yawDeg, 0.16f, 0.18f, 0.22f)
    drawBox(gx, gy + 0.06f, gz, 0.06f, 0.04f, 0.28f, p.yawDeg, r, g, b)
  }

  private fun drawTracers() {
    for (tr in simulation.tracers) {
      val midX = (tr.start.x + tr.end.x) * 0.5f
      val midY = (tr.start.y + tr.end.y) * 0.5f
      val midZ = (tr.start.z + tr.end.z) * 0.5f
      val dx = tr.end.x - tr.start.x
      val dz = tr.end.z - tr.start.z
      val len = kotlin.math.sqrt(dx * dx + (tr.end.y - tr.start.y) * (tr.end.y - tr.start.y) + dz * dz).coerceAtLeast(0.5f)
      val yaw = Math.toDegrees(atan2Approx(dx, -dz)).toFloat()
      val r = ((tr.colorHex shr 16) and 0xFF) / 255f
      val g = ((tr.colorHex shr 8) and 0xFF) / 255f
      val b = (tr.colorHex and 0xFF) / 255f
      drawBox(midX, midY, midZ, 0.05f, 0.05f, len, yaw, r, g, b)
    }
  }

  private fun drawSafeZoneWall() {
    GLES20.glEnable(GLES20.GL_BLEND)
    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    GLES20.glDisable(GLES20.GL_CULL_FACE)
    GLES20.glUniform1f(alphaHandle, 0.28f)

    Matrix.setIdentityM(modelMatrix, 0)
    Matrix.translateM(modelMatrix, 0, simulation.zoneCenterX, 0f, simulation.zoneCenterZ)
    Matrix.scaleM(modelMatrix, 0, simulation.zoneRadius, 65f, simulation.zoneRadius)
    drawBuffer(zoneCylinderBuffer, zoneVertexCount, modelMatrix)

    GLES20.glEnable(GLES20.GL_CULL_FACE)
    GLES20.glDisable(GLES20.GL_BLEND)
    GLES20.glUniform1f(alphaHandle, 1.0f)
  }

  private fun drawBox(
    x: Float,
    y: Float,
    z: Float,
    sx: Float,
    sy: Float,
    sz: Float,
    yawDeg: Float,
    r: Float,
    g: Float,
    b: Float
  ) {
    // Re-color unit cube quickly into dynamicBuffer? Even faster: encode tint by multiplying vertex colors or upload 36 verts!
    // 36 verts * 9 floats = 324 floats -> super fast per-box upload!
    val baseVerts = unitCubeBase
    var idx = 0
    for (v in 0 until 36) {
      val off = v * 9
      dynamicFloats[idx++] = baseVerts[off]
      dynamicFloats[idx++] = baseVerts[off + 1]
      dynamicFloats[idx++] = baseVerts[off + 2]
      dynamicFloats[idx++] = baseVerts[off + 3]
      dynamicFloats[idx++] = baseVerts[off + 4]
      dynamicFloats[idx++] = baseVerts[off + 5]
      dynamicFloats[idx++] = r
      dynamicFloats[idx++] = g
      dynamicFloats[idx++] = b
    }
    dynamicBuffer.position(0)
    dynamicBuffer.put(dynamicFloats, 0, idx)
    dynamicBuffer.position(0)

    Matrix.setIdentityM(modelMatrix, 0)
    Matrix.translateM(modelMatrix, 0, x, y, z)
    Matrix.rotateM(modelMatrix, 0, -yawDeg, 0f, 1f, 0f)
    Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
    drawBuffer(dynamicBuffer, 36, modelMatrix)
  }

  private fun drawBuffer(buffer: FloatBuffer, vertexCount: Int, model: FloatArray) {
    Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, model, 0)
    GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
    GLES20.glUniformMatrix4fv(modelHandle, 1, false, model, 0)

    val strideBytes = 9 * 4
    buffer.position(0)
    GLES20.glEnableVertexAttribArray(posHandle)
    GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, strideBytes, buffer)

    buffer.position(3)
    GLES20.glEnableVertexAttribArray(normalHandle)
    GLES20.glVertexAttribPointer(normalHandle, 3, GLES20.GL_FLOAT, false, strideBytes, buffer)

    buffer.position(6)
    GLES20.glEnableVertexAttribArray(colorHandle)
    GLES20.glVertexAttribPointer(colorHandle, 3, GLES20.GL_FLOAT, false, strideBytes, buffer)

    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
  }

  private fun buildStaticTerrain() {
    val grid = 56
    val step = (ISLAND_HALF_SIZE * 2f) / grid
    val verts = ArrayList<Float>(grid * grid * 6 * 9)

    fun colorForHeight(y: Float): Triple<Float, Float, Float> = when {
      y < 0.7f -> Triple(0.84f, 0.75f, 0.52f) // Beach sand
      y < 5.5f -> Triple(0.24f, 0.58f, 0.26f) // Tropical jungle grass
      y < 12f -> Triple(0.32f, 0.46f, 0.25f) // Highland brush
      else -> Triple(0.45f, 0.42f, 0.40f)    // Volcanic rock
    }

    fun pushTri(
      x1: Float, y1: Float, z1: Float,
      x2: Float, y2: Float, z2: Float,
      x3: Float, y3: Float, z3: Float
    ) {
      val ux = x2 - x1; val uy = y2 - y1; val uz = z2 - z1
      val vx = x3 - x1; val vy = y3 - y1; val vz = z3 - z1
      var nx = uy * vz - uz * vy
      var ny = uz * vx - ux * vz
      var nz = ux * vy - uy * vx
      val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
      nx /= len; ny /= len; nz /= len
      if (ny < 0f) {
        nx = -nx; ny = -ny; nz = -nz
      }
      val avgY = (y1 + y2 + y3) / 3f
      val (r, g, b) = colorForHeight(avgY)

      verts.add(x1); verts.add(y1); verts.add(z1); verts.add(nx); verts.add(ny); verts.add(nz); verts.add(r); verts.add(g); verts.add(b)
      verts.add(x2); verts.add(y2); verts.add(z2); verts.add(nx); verts.add(ny); verts.add(nz); verts.add(r); verts.add(g); verts.add(b)
      verts.add(x3); verts.add(y3); verts.add(z3); verts.add(nx); verts.add(ny); verts.add(nz); verts.add(r); verts.add(g); verts.add(b)
    }

    for (gx in 0 until grid) {
      for (gz in 0 until grid) {
        val x0 = -ISLAND_HALF_SIZE + gx * step
        val z0 = -ISLAND_HALF_SIZE + gz * step
        val x1 = x0 + step
        val z1 = z0 + step

        val y00 = KairosIslandWorld.terrainHeight(x0, z0)
        val y10 = KairosIslandWorld.terrainHeight(x1, z0)
        val y01 = KairosIslandWorld.terrainHeight(x0, z1)
        val y11 = KairosIslandWorld.terrainHeight(x1, z1)

        // Counter-clockwise when viewed from +Y
        pushTri(x0, y00, z0, x0, y01, z1, x1, y10, z0)
        pushTri(x1, y10, z0, x0, y01, z1, x1, y11, z1)
      }
    }

    terrainVertexCount = verts.size / 9
    terrainBuffer = allocateFloatBuffer(verts.toFloatArray())
  }

  private fun buildOcean() {
    val s = 480f
    val y = 0.05f
    val arr = floatArrayOf(
      -s, y, -s, 0f, 1f, 0f, 0.07f, 0.36f, 0.58f,
      -s, y, s, 0f, 1f, 0f, 0.07f, 0.36f, 0.58f,
      s, y, -s, 0f, 1f, 0f, 0.07f, 0.36f, 0.58f,
      s, y, -s, 0f, 1f, 0f, 0.07f, 0.36f, 0.58f,
      -s, y, s, 0f, 1f, 0f, 0.07f, 0.36f, 0.58f,
      s, y, s, 0f, 1f, 0f, 0.07f, 0.36f, 0.58f
    )
    oceanVertexCount = 6
    oceanBuffer = allocateFloatBuffer(arr)
  }

  private fun buildBuildings() {
    val verts = ArrayList<Float>()
    for (b in KairosIslandWorld.buildings) {
      appendBoxToList(
        verts,
        b.cx, b.baseY + b.height * 0.5f, b.cz,
        b.halfW * 2f, b.height, b.halfD * 2f,
        b.r, b.g, b.b
      )
    }
    buildingsVertexCount = verts.size / 9
    buildingsBuffer = allocateFloatBuffer(verts.toFloatArray())
  }

  private fun buildTrees() {
    val verts = ArrayList<Float>()
    for (t in KairosIslandWorld.trees) {
      // Trunk
      appendBoxToList(verts, t.x, t.y + 1.8f * t.scale, t.z, 0.45f * t.scale, 3.8f * t.scale, 0.45f * t.scale, 0.38f, 0.25f, 0.14f)
      // Canopy
      appendBoxToList(verts, t.x, t.y + 4.1f * t.scale, t.z, 2.5f * t.scale, 1.5f * t.scale, 2.5f * t.scale, 0.12f, 0.52f, 0.22f)
    }
    treesVertexCount = verts.size / 9
    treesBuffer = allocateFloatBuffer(verts.toFloatArray())
  }

  private fun buildZoneCylinder() {
    val segments = 48
    val verts = ArrayList<Float>(segments * 6 * 9)
    for (i in 0 until segments) {
      val a0 = (i.toFloat() / segments) * 2f * PI.toFloat()
      val a1 = ((i + 1).toFloat() / segments) * 2f * PI.toFloat()
      val x0 = cos(a0); val z0 = sin(a0)
      val x1 = cos(a1); val z1 = sin(a1)
      val r = 0.0f; val g = 0.88f; val b = 1.0f

      verts.add(x0); verts.add(0f); verts.add(z0); verts.add(x0); verts.add(0f); verts.add(z0); verts.add(r); verts.add(g); verts.add(b)
      verts.add(x1); verts.add(0f); verts.add(z1); verts.add(x1); verts.add(0f); verts.add(z1); verts.add(r); verts.add(g); verts.add(b)
      verts.add(x0); verts.add(1f); verts.add(z0); verts.add(x0); verts.add(0f); verts.add(z0); verts.add(r); verts.add(g); verts.add(b)

      verts.add(x1); verts.add(0f); verts.add(z1); verts.add(x1); verts.add(0f); verts.add(z1); verts.add(r); verts.add(g); verts.add(b)
      verts.add(x1); verts.add(1f); verts.add(z1); verts.add(x1); verts.add(0f); verts.add(z1); verts.add(r); verts.add(g); verts.add(b)
      verts.add(x0); verts.add(1f); verts.add(z0); verts.add(x0); verts.add(0f); verts.add(z0); verts.add(r); verts.add(g); verts.add(b)
    }
    zoneVertexCount = verts.size / 9
    zoneCylinderBuffer = allocateFloatBuffer(verts.toFloatArray())
  }

  private fun appendBoxToList(
    out: MutableList<Float>,
    cx: Float, cy: Float, cz: Float,
    sx: Float, sy: Float, sz: Float,
    r: Float, g: Float, b: Float
  ) {
    val base = unitCubeBase
    for (v in 0 until 36) {
      val off = v * 9
      out.add(base[off] * sx + cx)
      out.add(base[off + 1] * sy + cy)
      out.add(base[off + 2] * sz + cz)
      out.add(base[off + 3])
      out.add(base[off + 4])
      out.add(base[off + 5])
      out.add(r)
      out.add(g)
      out.add(b)
    }
  }

  private fun buildCubeVertices(): FloatArray = unitCubeBase

  private fun allocateFloatBuffer(data: FloatArray): FloatBuffer =
    ByteBuffer.allocateDirect(data.size * 4)
      .order(ByteOrder.nativeOrder())
      .asFloatBuffer()
      .apply {
        put(data)
        position(0)
      }

  private fun atan2Approx(y: Float, x: Float): Double = kotlin.math.atan2(y.toDouble(), x.toDouble())

  private fun buildShaderProgram(): Int {
    val vsSource = """
      uniform mat4 uMvp;
      uniform mat4 uModel;
      attribute vec3 aPos;
      attribute vec3 aNormal;
      attribute vec3 aColor;
      varying vec3 vColor;
      varying vec3 vNormal;
      varying float vDepth;
      void main() {
        vec4 worldPos = uModel * vec4(aPos, 1.0);
        gl_Position = uMvp * vec4(aPos, 1.0);
        vColor = aColor;
        vNormal = normalize(mat3(uModel) * aNormal);
        vDepth = gl_Position.w;
      }
    """.trimIndent()

    val fsSource = """
      precision mediump float;
      uniform float uFogDist;
      uniform float uAlpha;
      varying vec3 vColor;
      varying vec3 vNormal;
      varying float vDepth;
      void main() {
        vec3 sunDir = normalize(vec3(0.55, 0.85, 0.35));
        float diff = max(dot(normalize(vNormal), sunDir), 0.0);
        float hemi = 0.42 + 0.58 * diff;
        vec3 lit = vColor * hemi;
        float fog = clamp(vDepth / max(uFogDist, 40.0), 0.0, 0.82);
        vec3 sky = vec3(0.46, 0.72, 0.94);
        vec3 finalRgb = mix(lit, sky, fog * fog);
        gl_FragColor = vec4(finalRgb, uAlpha);
      }
    """.trimIndent()

    val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSource)
    val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSource)
    val prog = GLES20.glCreateProgram()
    GLES20.glAttachShader(prog, vs)
    GLES20.glAttachShader(prog, fs)
    GLES20.glLinkProgram(prog)
    return prog
  }

  private fun compileShader(type: Int, src: String): Int {
    val s = GLES20.glCreateShader(type)
    GLES20.glShaderSource(s, src)
    GLES20.glCompileShader(s)
    return s
  }

  companion object {
    private val unitCubeBase: FloatArray = floatArrayOf(
      // Front (+Z)
      -0.5f, -0.5f,  0.5f,  0f, 0f, 1f, 1f, 1f, 1f,
       0.5f, -0.5f,  0.5f,  0f, 0f, 1f, 1f, 1f, 1f,
       0.5f,  0.5f,  0.5f,  0f, 0f, 1f, 1f, 1f, 1f,
      -0.5f, -0.5f,  0.5f,  0f, 0f, 1f, 1f, 1f, 1f,
       0.5f,  0.5f,  0.5f,  0f, 0f, 1f, 1f, 1f, 1f,
      -0.5f,  0.5f,  0.5f,  0f, 0f, 1f, 1f, 1f, 1f,
      // Back (-Z)
       0.5f, -0.5f, -0.5f,  0f, 0f, -1f, 1f, 1f, 1f,
      -0.5f, -0.5f, -0.5f,  0f, 0f, -1f, 1f, 1f, 1f,
      -0.5f,  0.5f, -0.5f,  0f, 0f, -1f, 1f, 1f, 1f,
       0.5f, -0.5f, -0.5f,  0f, 0f, -1f, 1f, 1f, 1f,
      -0.5f,  0.5f, -0.5f,  0f, 0f, -1f, 1f, 1f, 1f,
       0.5f,  0.5f, -0.5f,  0f, 0f, -1f, 1f, 1f, 1f,
      // Left (-X)
      -0.5f, -0.5f, -0.5f, -1f, 0f, 0f, 1f, 1f, 1f,
      -0.5f, -0.5f,  0.5f, -1f, 0f, 0f, 1f, 1f, 1f,
      -0.5f,  0.5f,  0.5f, -1f, 0f, 0f, 1f, 1f, 1f,
      -0.5f, -0.5f, -0.5f, -1f, 0f, 0f, 1f, 1f, 1f,
      -0.5f,  0.5f,  0.5f, -1f, 0f, 0f, 1f, 1f, 1f,
      -0.5f,  0.5f, -0.5f, -1f, 0f, 0f, 1f, 1f, 1f,
      // Right (+X)
       0.5f, -0.5f,  0.5f,  1f, 0f, 0f, 1f, 1f, 1f,
       0.5f, -0.5f, -0.5f,  1f, 0f, 0f, 1f, 1f, 1f,
       0.5f,  0.5f, -0.5f,  1f, 0f, 0f, 1f, 1f, 1f,
       0.5f, -0.5f,  0.5f,  1f, 0f, 0f, 1f, 1f, 1f,
       0.5f,  0.5f, -0.5f,  1f, 0f, 0f, 1f, 1f, 1f,
       0.5f,  0.5f,  0.5f,  1f, 0f, 0f, 1f, 1f, 1f,
      // Top (+Y)
      -0.5f,  0.5f,  0.5f,  0f, 1f, 0f, 1f, 1f, 1f,
       0.5f,  0.5f,  0.5f,  0f, 1f, 0f, 1f, 1f, 1f,
       0.5f,  0.5f, -0.5f,  0f, 1f, 0f, 1f, 1f, 1f,
      -0.5f,  0.5f,  0.5f,  0f, 1f, 0f, 1f, 1f, 1f,
       0.5f,  0.5f, -0.5f,  0f, 1f, 0f, 1f, 1f, 1f,
      -0.5f,  0.5f, -0.5f,  0f, 1f, 0f, 1f, 1f, 1f,
      // Bottom (-Y)
      -0.5f, -0.5f, -0.5f,  0f, -1f, 0f, 1f, 1f, 1f,
       0.5f, -0.5f, -0.5f,  0f, -1f, 0f, 1f, 1f, 1f,
       0.5f, -0.5f,  0.5f,  0f, -1f, 0f, 1f, 1f, 1f,
      -0.5f, -0.5f, -0.5f,  0f, -1f, 0f, 1f, 1f, 1f,
       0.5f, -0.5f,  0.5f,  0f, -1f, 0f, 1f, 1f, 1f,
      -0.5f, -0.5f,  0.5f,  0f, -1f, 0f, 1f, 1f, 1f
    )
  }
}
