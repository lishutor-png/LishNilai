package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// === OFFICIAL LISHNILAI V2 DESIGN TOKENS ===
val LishBackgroundLight = Color(0xFFF8FAFF)     // Soft bright white background
val LishPrimaryBlue = Color(0xFF0656D6)         // Primary button / aksi utama
val LishAppBarBlue = Color(0xFF06328F)          // Brand royal blue accent
val LishNavyInk = Color(0xFF000D37)             // Heading dan teks utama (high contrast on white)
val LishCardLight = Color(0xFFFFFFFF)           // Card putih bersih
val LishSecondarySteel = Color(0xFF97ADDE)      // Secondary / garis
val LishGoldAccent = Color(0xFFFDC919)          // Aksen prestasi
val LishAlertRed = Color(0xFFF81829)            // Indikator nilai tertentu

// Refined Light Mode Supporting Tokens (Predominantly white, crisp readability)
val LishPrimaryContainerLight = Color(0xFFEBF2FF)
val LishOnPrimaryContainerLight = Color(0xFF052E7F)
val LishSecondaryContainerLight = Color(0xFFF2F5FC)
val LishOnSecondaryContainerLight = Color(0xFF000D37)
val LishSurfaceVariantLight = Color(0xFFF3F6FC)
val LishOnSurfaceVariantLight = Color(0xFF3B496B)
val LishOutlineLight = Color(0xFF97ADDE)
val LishOutlineVariantLight = Color(0xFFDFE6F5)
val LishGoldContainerLight = Color(0xFFFFF7D6)
val LishOnGoldContainerLight = Color(0xFF4D3800)
val LishAlertContainerLight = Color(0xFFFFEEF0)
val LishOnAlertContainerLight = Color(0xFF9E0A16)

// Refined Dark Mode Tokens (Deep Navy preserving LishNilai Blue identity)
val LishBackgroundDark = Color(0xFF071024)
val LishAppBarDark = Color(0xFF06205E)
val LishCardDark = Color(0xFF101D3B)
val LishSurfaceVariantDark = Color(0xFF18284E)
val LishPrimaryDark = Color(0xFF6BA5FF)
val LishOnPrimaryDark = Color(0xFF001A4A)
val LishPrimaryContainerDark = Color(0xFF0E3580)
val LishOnPrimaryContainerDark = Color(0xFFDDE9FF)
val LishSecondaryDark = Color(0xFF97ADDE)
val LishOnSecondaryDark = Color(0xFF07183B)
val LishSecondaryContainerDark = Color(0xFF1E315C)
val LishOnSecondaryContainerDark = Color(0xFFE3ECFC)
val LishOnSurfaceDark = Color(0xFFF0F4FF)
val LishOnSurfaceVariantDark = Color(0xFFB5C4E3)
val LishOutlineDark = Color(0xFF476299)
val LishOutlineVariantDark = Color(0xFF263B66)
val LishGoldContainerDark = Color(0xFF4A3800)
val LishOnGoldContainerDark = Color(0xFFFFE57F)
val LishAlertDark = Color(0xFFFF5C6A)
val LishAlertContainerDark = Color(0xFF4B0C14)
val LishOnAlertContainerDark = Color(0xFFFFD8DC)

// === COMPATIBILITY ALIASES (Mapped strictly to LishNilai V2 palette) ===
val PrimaryLight = LishPrimaryBlue
val PrimaryLightDark = LishAppBarBlue
val PrimaryContainerLight = LishPrimaryContainerLight
val OnPrimaryContainerLight = LishOnPrimaryContainerLight

val PrimaryDark = LishPrimaryDark
val PrimaryContainerDark = LishPrimaryContainerDark
val OnPrimaryContainerDark = LishOnPrimaryContainerDark

val SecondaryLight = Color(0xFF2E4D8A)
val SecondaryContainerLight = LishSecondaryContainerLight
val OnSecondaryContainerLight = LishOnSecondaryContainerLight

val SecondaryDark = LishSecondaryDark
val SecondaryContainerDark = LishSecondaryContainerDark
val OnSecondaryContainerDark = LishOnSecondaryContainerDark

val TertiaryLight = Color(0xFF9A7200)
val TertiaryContainerLight = LishGoldContainerLight
val OnTertiaryContainerLight = LishOnGoldContainerLight

val TertiaryDark = LishGoldAccent
val TertiaryContainerDark = LishGoldContainerDark
val OnTertiaryContainerDark = LishOnGoldContainerDark

val SurfaceLight = LishCardLight
val SurfaceBackground = LishBackgroundLight
val SurfaceCardLight = LishCardLight
val SurfaceCardMuted = Color(0xFFF0F4FC)
val SurfaceElevated = LishSurfaceVariantLight

val SurfaceDark = LishCardDark
val SurfaceBackgroundDark = LishBackgroundDark
val SurfaceCardDark = LishCardDark
val SurfaceCardMutedDark = Color(0xFF0C1630)
val SurfaceElevatedDark = LishSurfaceVariantDark

val OnSurfaceLight = LishNavyInk
val OnSurfaceVariantLight = LishOnSurfaceVariantLight
val TextMuted = Color(0xFF5A6A8E)
val OutlineLight = LishOutlineVariantLight

val OnSurfaceDark = LishOnSurfaceDark
val OnSurfaceVariantDark = LishOnSurfaceVariantDark
val TextMutedDark = Color(0xFF90A4CC)
val OutlineDark = LishOutlineDark

// Status colors (strictly for indicators & badges, NOT overuse on buttons)
val RedError = LishAlertRed
val RedErrorContainer = LishAlertContainerLight
val RedErrorBorder = Color(0xFFF6B4BA)
val OnRedError = Color(0xFFFFFFFF)
val OnRedErrorContainer = LishOnAlertContainerLight

// Replace legacy loud green/purple aliases with calm brand blue/gold tones
val GreenSuccess = LishPrimaryBlue
val GreenSuccessContainer = LishPrimaryContainerLight
val OnGreenSuccessContainer = LishOnPrimaryContainerLight

val YellowWarning = LishGoldAccent
val YellowWarningContainer = LishGoldContainerLight

val PurpleRemedialContainer = LishSecondaryContainerLight
val PurpleRemedialText = LishAppBarBlue
val PurpleRemedialBorder = LishSecondarySteel

// Legacy aliases
val TealPrimary = LishPrimaryBlue
val TealPrimaryDark = LishAppBarBlue
val TealPrimaryContainer = LishPrimaryContainerLight
val OnTealPrimaryContainer = LishOnPrimaryContainerLight

val IndigoSecondary = LishAppBarBlue
val IndigoSecondaryContainer = LishSecondaryContainerLight
val OnIndigoSecondaryContainer = LishOnSecondaryContainerLight

val AmberTertiary = LishGoldAccent
val AmberTertiaryContainer = LishGoldContainerLight
val OnAmberTertiaryContainer = LishOnGoldContainerLight

val TealPrimaryDarkTheme = LishPrimaryDark
val IndigoSecondaryDarkTheme = LishSecondaryDark
