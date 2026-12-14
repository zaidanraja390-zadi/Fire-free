package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.model.BattleMode
import com.example.data.model.GraphicsTier
import com.example.data.model.LeaderboardEntry
import com.example.data.model.MatchCombatant
import com.example.data.model.MatchRecord
import com.example.data.model.MatchRoom
import com.example.data.model.OperativeSkin
import com.example.data.model.RoomStatus
import com.example.data.model.UserProfile
import com.example.data.model.WeaponType
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

class BattleRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth = Firebase.auth
) {
  constructor(context: Context) : this(
    FirebaseFirestore.getInstance(
      context.applicationContext.getString(R.string.firestore_database_id)
    )
  )

  private fun requireUserId(): String =
    auth.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

  private fun sanitizeCallsign(raw: String): String {
    val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9_\\- ]"), "")
    return when {
      cleaned.length < 3 -> "Operative_${Random.nextInt(100, 999)}"
      cleaned.length > 24 -> cleaned.take(24)
      else -> cleaned
    }
  }

  suspend fun ensureUserProfile(displayNameHint: String?): Result<UserProfile> {
    var path = "users"
    return try {
      val uid = requireUserId()
      path = "users/$uid"
      val userRef = db.collection("users").document(uid)
      val snap = userRef.get().await()
      if (snap.exists()) {
        val existing = snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          ?: UserProfile(userId = uid)
        Result.success(existing)
      } else {
        val callsign = sanitizeCallsign(displayNameHint ?: "Operative")
        val userMap = mapOf(
          "userId" to uid,
          "callsign" to callsign,
          "selectedSkin" to OperativeSkin.VANGUARD.name,
          "unlockedSkins" to listOf(OperativeSkin.VANGUARD.name),
          "preferredMode" to BattleMode.SQUAD.name,
          "graphicsTier" to GraphicsTier.ULTRA.name,
          "rankPoints" to 1000L,
          "coins" to 500L,
          "wins" to 0L,
          "kills" to 0L,
          "matchesPlayed" to 0L,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
        userRef.set(userMap).await()

        val lbMap = mapOf(
          "userId" to uid,
          "callsign" to callsign,
          "selectedSkin" to OperativeSkin.VANGUARD.name,
          "season" to "S1",
          "rankPoints" to 1000L,
          "wins" to 0L,
          "kills" to 0L,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection("leaderboard").document(uid).set(lbMap).await()

        val created = userRef.get().await()
          .toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          ?: UserProfile(userId = uid, callsign = callsign)
        Result.success(created)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
    require(userId.isNotBlank()) { "userId must not be blank" }
    val path = "users/$userId"
    emitAll(
      db.collection("users").document(userId)
        .snapshots()
        .map { snap ->
          snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          logStreamErrorIfActive(error, OperationType.GET, path, userId)
          throw error
        }
    )
  }

  fun observeMatchHistory(userId: String): Flow<List<MatchRecord>> = flow {
    require(userId.isNotBlank()) { "userId must not be blank" }
    val path = "users/$userId/match_history"
    emitAll(
      db.collection("users").document(userId).collection("match_history")
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(MatchRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
            .take(20)
        }
        .catch { error ->
          logStreamErrorIfActive(error, OperationType.LIST, path, userId)
          throw error
        }
    )
  }

  fun observeLeaderboard(userId: String): Flow<List<LeaderboardEntry>> = flow {
    require(userId.isNotBlank()) { "userId must not be blank" }
    val path = "leaderboard"
    emitAll(
      db.collection("leaderboard")
        .whereEqualTo("season", "S1")
        .limit(50)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(LeaderboardEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.rankPoints }
        }
        .catch { error ->
          logStreamErrorIfActive(error, OperationType.LIST, path, userId)
          throw error
        }
    )
  }

  fun observeWaitingRooms(userId: String): Flow<List<MatchRoom>> = flow {
    require(userId.isNotBlank()) { "userId must not be blank" }
    val path = "match_rooms"
    emitAll(
      db.collection("match_rooms")
        .whereEqualTo("status", RoomStatus.WAITING.name)
        .limit(20)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(MatchRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
        .catch { error ->
          logStreamErrorIfActive(error, OperationType.LIST, path, userId)
          throw error
        }
    )
  }

  fun observeRoom(roomId: String): Flow<MatchRoom?> = flow {
    require(roomId.isNotBlank()) { "roomId must not be blank" }
    val uid = requireUserId()
    val path = "match_rooms/$roomId"
    emitAll(
      db.collection("match_rooms").document(roomId)
        .snapshots()
        .map { snap ->
          snap.toObject(MatchRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          logStreamErrorIfActive(error, OperationType.GET, path, uid)
          throw error
        }
    )
  }

  fun observeRoomCombatants(roomId: String): Flow<List<MatchCombatant>> = flow {
    require(roomId.isNotBlank()) { "roomId must not be blank" }
    val uid = requireUserId()
    val path = "match_rooms/$roomId/combatants"
    emitAll(
      db.collection("match_rooms").document(roomId).collection("combatants")
        .whereEqualTo("roomId", roomId)
        .snapshots()
        .map { snap ->
          snap.toObjects(MatchCombatant::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          logStreamErrorIfActive(error, OperationType.LIST, path, uid)
          throw error
        }
    )
  }

  suspend fun updateLoadout(
    userId: String,
    callsign: String,
    selectedSkin: OperativeSkin,
    preferredMode: BattleMode,
    graphicsTier: GraphicsTier
  ): Result<Unit> {
    val path = "users/$userId"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user mismatch" }
      val trimmed = callsign.trim()
      require(trimmed.length in 3..24) { "Callsign must be 3 to 24 characters." }
      db.collection("users").document(uid).update(
        mapOf(
          "callsign" to trimmed,
          "selectedSkin" to selectedSkin.name,
          "preferredMode" to preferredMode.name,
          "graphicsTier" to graphicsTier.name,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()

      // Keep public leaderboard callsign in sync if entry exists
      val lbRef = db.collection("leaderboard").document(uid)
      if (lbRef.get().await().exists()) {
        lbRef.update(
          mapOf(
            "callsign" to trimmed,
            "updatedAt" to FieldValue.serverTimestamp()
          )
        ).await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun unlockAndEquipSkin(userId: String, profile: UserProfile, skin: OperativeSkin): Result<Unit> {
    val path = "users/$userId"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user mismatch" }
      val alreadyUnlocked = profile.unlockedSkins.contains(skin.name)
      val newCoins = if (alreadyUnlocked) profile.coins else (profile.coins - skin.costCoins)
      require(newCoins >= 0L) { "Not enough coins to unlock ${skin.displayName}." }
      val updatedUnlocked = (profile.unlockedSkins + skin.name).distinct().take(10)

      db.collection("users").document(uid).update(
        mapOf(
          "selectedSkin" to skin.name,
          "unlockedSkins" to updatedUnlocked,
          "coins" to newCoins,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun createMatchRoom(
    userId: String,
    callsign: String,
    skin: OperativeSkin,
    mode: BattleMode
  ): Result<MatchRoom> {
    var path = "match_rooms"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user mismatch" }
      val docRef = db.collection("match_rooms").document()
      path = docRef.path
      val code = generateJoinCode()
      val payload = mapOf(
        "hostId" to uid,
        "mode" to mode.name,
        "mapName" to "KAIROS_ISLAND",
        "status" to RoomStatus.WAITING.name,
        "joinCode" to code,
        "maxPlayers" to 50L,
        "humanCount" to 1L,
        "memberUids" to listOf(uid),
        "zonePhase" to 0L,
        "zoneRadius" to 240.0,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
      docRef.set(payload).await()
      upsertCombatant(docRef.id, uid, callsign, skin, squadSlot = 1L)
      val created = docRef.get().await()
        .toObject(MatchRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        ?: MatchRoom(
          id = docRef.id,
          hostId = uid,
          mode = mode.name,
          joinCode = code,
          memberUids = listOf(uid)
        )
      Result.success(created)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun joinRoomByIdOrCode(
    userId: String,
    callsign: String,
    skin: OperativeSkin,
    targetRoom: MatchRoom?,
    joinCodeInput: String?,
    mode: BattleMode
  ): Result<MatchRoom> {
    var path = "match_rooms"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user mismatch" }

      val candidate: MatchRoom? = when {
        targetRoom != null -> targetRoom
        !joinCodeInput.isNullOrBlank() -> {
          val normalized = joinCodeInput.trim().uppercase()
          require(normalized.length in 4..12) { "Room code must be 4-12 characters." }
          db.collection("match_rooms")
            .whereEqualTo("status", RoomStatus.WAITING.name)
            .limit(20)
            .get()
            .await()
            .toObjects(MatchRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .firstOrNull { it.joinCode.equals(normalized, ignoreCase = true) }
        }
        else -> {
          db.collection("match_rooms")
            .whereEqualTo("status", RoomStatus.WAITING.name)
            .limit(20)
            .get()
            .await()
            .toObjects(MatchRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .firstOrNull { it.mode == mode.name && it.memberUids.size < 50 }
        }
      }

      if (candidate == null) {
        if (!joinCodeInput.isNullOrBlank()) {
          error("No waiting squad room found with code ${joinCodeInput.trim().uppercase()}.")
        }
        return createMatchRoom(uid, callsign, skin, mode)
      }

      path = "match_rooms/${candidate.id}"
      val updatedMembers = (candidate.memberUids + uid).distinct().take(50)
      db.collection("match_rooms").document(candidate.id).update(
        mapOf(
          "memberUids" to updatedMembers,
          "humanCount" to updatedMembers.size.toLong(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()
      upsertCombatant(
        roomId = candidate.id,
        uid = uid,
        callsign = callsign,
        skin = skin,
        squadSlot = updatedMembers.indexOf(uid).coerceAtLeast(0).plus(1).toLong()
      )
      val refreshed = db.collection("match_rooms").document(candidate.id).get().await()
        .toObject(MatchRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        ?: candidate.copy(memberUids = updatedMembers, humanCount = updatedMembers.size.toLong())
      Result.success(refreshed)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun leaveRoom(userId: String, room: MatchRoom): Result<Unit> {
    val path = "match_rooms/${room.id}"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user mismatch" }
      val remaining = room.memberUids.filterNot { it == uid }
      if (room.hostId == uid || remaining.isEmpty()) {
        db.collection("match_rooms").document(room.id).collection("combatants").document(uid).delete().await()
        db.collection("match_rooms").document(room.id).delete().await()
      } else {
        db.collection("match_rooms").document(room.id).update(
          mapOf(
            "memberUids" to remaining,
            "humanCount" to remaining.size.toLong(),
            "updatedAt" to FieldValue.serverTimestamp()
          )
        ).await()
        db.collection("match_rooms").document(room.id).collection("combatants").document(uid).delete().await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun startMatchRoom(roomId: String): Result<Unit> {
    val path = "match_rooms/$roomId"
    return try {
      requireUserId()
      db.collection("match_rooms").document(roomId).update(
        mapOf(
          "status" to RoomStatus.AIRDROP.name,
          "zonePhase" to 1L,
          "zoneRadius" to 220.0,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun updateRoomZoneAndStatus(
    roomId: String,
    status: RoomStatus,
    zonePhase: Int,
    zoneRadius: Float,
    winnerUid: String? = null
  ): Result<Unit> {
    val path = "match_rooms/$roomId"
    return try {
      requireUserId()
      val payload = mutableMapOf<String, Any>(
        "status" to status.name,
        "zonePhase" to zonePhase.coerceIn(0, 6).toLong(),
        "zoneRadius" to zoneRadius.coerceIn(0f, 500f).toDouble(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
      if (!winnerUid.isNullOrBlank()) {
        payload["winnerUid"] = winnerUid.take(128)
      }
      db.collection("match_rooms").document(roomId).update(payload).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun syncCombatantState(
    roomId: String,
    callsign: String,
    skin: OperativeSkin,
    posX: Float,
    posY: Float,
    posZ: Float,
    yawDeg: Float,
    health: Int,
    kills: Int,
    weapon: WeaponType,
    alive: Boolean,
    micActive: Boolean
  ): Result<Unit> {
    var path = "match_rooms/$roomId/combatants"
    return try {
      val uid = requireUserId()
      path = "match_rooms/$roomId/combatants/$uid"
      val docRef = db.collection("match_rooms").document(roomId).collection("combatants").document(uid)
      docRef.update(
        mapOf(
          "callsign" to sanitizeCallsign(callsign),
          "skin" to skin.name,
          "posX" to posX.coerceIn(-999f, 999f).toDouble(),
          "posY" to posY.coerceIn(-99f, 499f).toDouble(),
          "posZ" to posZ.coerceIn(-999f, 999f).toDouble(),
          "yawDeg" to yawDeg.coerceIn(-3599f, 3599f).toDouble(),
          "health" to health.coerceIn(0, 100).toLong(),
          "kills" to kills.coerceIn(0, 50).toLong(),
          "weaponId" to weapon.name,
          "alive" to alive,
          "micActive" to micActive,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun recordMatchResult(
    userId: String,
    profile: UserProfile,
    mode: BattleMode,
    placement: Int,
    kills: Int,
    damageDealt: Int,
    survivalSeconds: Int,
    skinUsed: OperativeSkin
  ): Result<MatchRecord> {
    var path = "users/$userId/match_history"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user mismatch" }

      val clampedPlacement = placement.coerceIn(1, 50)
      val clampedKills = kills.coerceIn(0, 50)
      val clampedDamage = damageDealt.coerceIn(0, 50000)
      val clampedSurvival = survivalSeconds.coerceIn(0, 3600)
      val coinsEarned = ((51 - clampedPlacement) * 5 + clampedKills * 25 + if (clampedPlacement == 1) 150 else 0)
        .coerceIn(10, 5000)
      val rpDelta = ((26 - clampedPlacement) * 2 + clampedKills * 6).coerceIn(-40, 200)

      val historyRef = db.collection("users").document(uid).collection("match_history").document()
      path = historyRef.path
      historyRef.set(
        mapOf(
          "mode" to mode.name,
          "placement" to clampedPlacement.toLong(),
          "kills" to clampedKills.toLong(),
          "damageDealt" to clampedDamage.toLong(),
          "survivalSeconds" to clampedSurvival.toLong(),
          "coinsEarned" to coinsEarned.toLong(),
          "rpDelta" to rpDelta.toLong(),
          "skinUsed" to skinUsed.name,
          "createdAt" to FieldValue.serverTimestamp()
        )
      ).await()

      val newRp = (profile.rankPoints + rpDelta).coerceIn(0L, 999999L)
      val newCoins = (profile.coins + coinsEarned).coerceIn(0L, 9999999L)
      val newWins = (profile.wins + if (clampedPlacement == 1) 1L else 0L).coerceAtMost(100000L)
      val newKills = (profile.kills + clampedKills).coerceAtMost(500000L)
      val newMatches = (profile.matchesPlayed + 1L).coerceAtMost(200000L)

      db.collection("users").document(uid).update(
        mapOf(
          "rankPoints" to newRp,
          "coins" to newCoins,
          "wins" to newWins,
          "kills" to newKills,
          "matchesPlayed" to newMatches,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()

      val lbRef = db.collection("leaderboard").document(uid)
      if (lbRef.get().await().exists()) {
        lbRef.update(
          mapOf(
            "callsign" to sanitizeCallsign(profile.callsign),
            "rankPoints" to newRp,
            "wins" to newWins,
            "kills" to newKills,
            "updatedAt" to FieldValue.serverTimestamp()
          )
        ).await()
      }

      Result.success(
        MatchRecord(
          id = historyRef.id,
          mode = mode.name,
          placement = clampedPlacement.toLong(),
          kills = clampedKills.toLong(),
          damageDealt = clampedDamage.toLong(),
          survivalSeconds = clampedSurvival.toLong(),
          coinsEarned = coinsEarned.toLong(),
          rpDelta = rpDelta.toLong(),
          skinUsed = skinUsed.name
        )
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  private suspend fun upsertCombatant(
    roomId: String,
    uid: String,
    callsign: String,
    skin: OperativeSkin,
    squadSlot: Long
  ) {
    val docRef = db.collection("match_rooms").document(roomId).collection("combatants").document(uid)
    docRef.set(
      mapOf(
        "playerId" to uid,
        "roomId" to roomId,
        "callsign" to sanitizeCallsign(callsign),
        "skin" to skin.name,
        "squadSlot" to squadSlot.coerceIn(1L, 50L),
        "posX" to 0.0,
        "posY" to 140.0,
        "posZ" to 0.0,
        "yawDeg" to 0.0,
        "health" to 100L,
        "kills" to 0L,
        "weaponId" to WeaponType.AR_APEX.name,
        "alive" to true,
        "micActive" to false,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
    ).await()
  }

  private fun logStreamErrorIfActive(
    error: Throwable,
    op: OperationType,
    path: String,
    uid: String
  ) {
    val firestoreError = generateSequence(error) { it.cause }
      .filterIsInstance<FirebaseFirestoreException>()
      .firstOrNull()
    if (firestoreError == null && error is CancellationException) return
    val exceptionToLog = firestoreError ?: (error as? Exception)
    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
      handleFirestoreError(exceptionToLog, op, path)
    }
  }

  private fun generateJoinCode(): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    return buildString {
      append("BR")
      repeat(4) { append(chars[Random.nextInt(chars.length)]) }
    }
  }
}
