package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val BattleColorScheme = darkColorScheme(
  primary = BlazeOrange,
  onPrimary = ObsidianBg,
  primaryContainer = Color(0xFF3E180B),
  onPrimaryContainer = BlazeAmber,
  secondary = ElectricCyan,
  onSecondary = ObsidianBg,
  secondaryContainer = Color(0xFF0A2C38),
  onSecondaryContainer = ElectricCyan,
  tertiary = TacticalLime,
  onTertiary = ObsidianBg,
  background = ObsidianBg,
  onBackground = TextPrimary,
  surface = ObsidianSurface,
  onSurface = TextPrimary,
  surfaceVariant = ObsidianCard,
  onSurfaceVariant = TextSecondary,
  surfaceContainerLow = ObsidianSurface,
  surfaceContainer = ObsidianCard,
  surfaceContainerHigh = ObsidianElevated,
  outline = BorderSubtle,
  error = CrimsonAlert,
  onError = TextPrimary
)

private val BattleShapes = Shapes(
  small = RoundedCornerShape(8.dp),
  medium = RoundedCornerShape(12.dp),
  large = RoundedCornerShape(16.dp),
  extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun BattleRoyale50Theme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = BattleColorScheme,
    typography = BattleTypography,
    shapes = BattleShapes,
    content = content
  )
}
