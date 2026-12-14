package com.example.data.model

import androidx.annotation.Keep
import com.example.R
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
  data object Loading : UiState<Nothing>
  data class Success<T>(val data: T) : UiState<T>
  data class Error(val message: String) : UiState<Nothing>
}

enum class BattleMode(val label: String, val squadSize: Int) {
  SOLO("SOLO", 1),
  DUO("DUO", 2),
  SQUAD("SQUAD", 4);

  companion object {
    fun fromRaw(raw: String?): BattleMode =
      entries.firstOrNull { it.name == raw } ?: SQUAD
  }
}

enum class OperativeSkin(
  val displayName: String,
  val roleTitle: String,
  val perkSummary: String,
  val costCoins: Long,
  val primaryHex: Long,
  val accentHex: Long,
  val drawableRes: Int
) {
  VANGUARD(
    displayName = "Vanguard",
    roleTitle = "Assault Breacher",
    perkSummary = "Reinforced exo-vest & blazing orange optics",
    costCoins = 0L,
    primaryHex = 0xFFFF5722,
    accentHex = 0xFFFF9800,
    drawableRes = R.drawable.img_skin_vanguard_1797245780364
  ),
  SPECTRE(
    displayName = "Spectre",
    roleTitle = "Cyber Recon",
    perkSummary = "Stealth obsidian weave & cyan tactical HUD visor",
    costCoins = 400L,
    primaryHex = 0xFF00E5FF,
    accentHex = 0xFF1E88E5,
    drawableRes = R.drawable.img_skin_spectre_1797245780748
  ),
  VALKYRIE(
    displayName = "Valkyrie",
    roleTitle = "Airdrop Commander",
    perkSummary = "Crimson titanium flight rig & rapid chute control",
    costCoins = 750L,
    primaryHex = 0xFFFF3B5C,
    accentHex = 0xFFFFD166,
    drawableRes = R.drawable.img_skin_valkyrie_1797245779962
  );

  companion object {
    fun fromRaw(raw: String?): OperativeSkin =
      entries.firstOrNull { it.name == raw } ?: VANGUARD
  }
}

enum class GraphicsTier(
  val title: String,
  val resolutionScale: Float,
  val viewDistance: Float,
  val detailBudget: Int,
  val subtitle: String
) {
  ULTRA("ULTRA (AUTO 4GB)", 1.0f, 240f, 100, "Full shaders, dynamic fog & 60 FPS auto-scaler"),
  HIGH("HIGH PERFORMANCE", 0.88f, 195f, 75, "Crisp 3D lighting tuned for mid-tier 4GB RAM"),
  BALANCED("BATTERY / 4GB SAFE", 0.75f, 155f, 50, "Thermal-cool rendering for sustained squad matches");

  companion object {
    fun fromRaw(raw: String?): GraphicsTier =
      entries.firstOrNull { it.name == raw } ?: ULTRA
  }
}

enum class RoomStatus {
  WAITING,
  AIRDROP,
  ACTIVE,
  FINISHED;

  companion object {
    fun fromRaw(raw: String?): RoomStatus =
      entries.firstOrNull { it.name == raw } ?: WAITING
  }
}

enum class WeaponType(
  val displayName: String,
  val shortTag: String,
  val damage: Int,
  val fireCooldownMs: Long,
  val magSize: Int,
  val reloadMs: Long,
  val range: Float,
  val spreadDeg: Float,
  val pellets: Int,
  val colorHex: Long
) {
  AR_APEX("Apex-47 AR", "AR", 24, 125L, 30, 1450L, 145f, 1.6f, 1, 0xFFFF8A00),
  SMG_VIPER("Viper-9 SMG", "SMG", 17, 82L, 36, 1200L, 95f, 2.4f, 1, 0xFF00E5FF),
  SNIPER_FALCON("Falcon-X Marksman", "DMR", 68, 760L, 8, 1900L, 240f, 0.25f, 1, 0xFFFFD166),
  SHOTGUN_TITAN("Titan-12 Breacher", "SG", 18, 620L, 6, 1700L, 42f, 6.5f, 6, 0xFFFF3B5C);

  companion object {
    fun fromRaw(raw: String?): WeaponType =
      entries.firstOrNull { it.name == raw } ?: AR_APEX
  }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
  val userId: String = "",
  val callsign: String = "Striker",
  val selectedSkin: String = OperativeSkin.VANGUARD.name,
  val unlockedSkins: List<String> = listOf(OperativeSkin.VANGUARD.name),
  val preferredMode: String = BattleMode.SQUAD.name,
  val graphicsTier: String = GraphicsTier.ULTRA.name,
  val rankPoints: Long = 1000L,
  val coins: Long = 500L,
  val wins: Long = 0L,
  val kills: Long = 0L,
  val matchesPlayed: Long = 0L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LeaderboardEntry(
  val userId: String = "",
  val callsign: String = "Striker",
  val selectedSkin: String = OperativeSkin.VANGUARD.name,
  val season: String = "S1",
  val rankPoints: Long = 1000L,
  val wins: Long = 0L,
  val kills: Long = 0L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MatchRoom(
  @DocumentId val id: String = "",
  val hostId: String = "",
  val mode: String = BattleMode.SQUAD.name,
  val mapName: String = "KAIROS_ISLAND",
  val status: String = RoomStatus.WAITING.name,
  val joinCode: String = "",
  val maxPlayers: Long = 50L,
  val humanCount: Long = 1L,
  val memberUids: List<String> = emptyList(),
  val zonePhase: Long = 0L,
  val zoneRadius: Double = 240.0,
  val winnerUid: String? = null,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MatchCombatant(
  @DocumentId val id: String = "",
  val playerId: String = "",
  val roomId: String = "",
  val callsign: String = "",
  val skin: String = OperativeSkin.VANGUARD.name,
  val squadSlot: Long = 1L,
  val posX: Double = 0.0,
  val posY: Double = 140.0,
  val posZ: Double = 0.0,
  val yawDeg: Double = 0.0,
  val health: Long = 100L,
  val kills: Long = 0L,
  val weaponId: String = WeaponType.AR_APEX.name,
  val alive: Boolean = true,
  val micActive: Boolean = false,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MatchRecord(
  @DocumentId val id: String = "",
  val mode: String = BattleMode.SQUAD.name,
  val placement: Long = 50L,
  val kills: Long = 0L,
  val damageDealt: Long = 0L,
  val survivalSeconds: Long = 0L,
  val coinsEarned: Long = 0L,
  val rpDelta: Long = 0L,
  val skinUsed: String = OperativeSkin.VANGUARD.name,
  @ServerTimestamp val createdAt: Timestamp? = null
)
