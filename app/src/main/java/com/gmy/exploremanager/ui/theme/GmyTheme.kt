package com.gmy.exploremanager.ui.theme

import android.app.Activity
import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class GmyThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("白天模式"),
    DARK("黑夜模式")
}

object GmyAppSettings {
    private const val PREFS_NAME = "gmy_app_settings"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_FILTER_SMALL_IMAGES = "filter_small_images"
    private const val KEY_SHOW_HIDDEN_FILES = "show_hidden_files"
    private const val KEY_HIDDEN_DEFAULT_TRUE_MIGRATED = "hidden_default_true_v2"
    private const val KEY_SHOW_SEARCH_HISTORY = "show_search_history"
    private const val KEY_SHOW_RECENT_SEARCHED = "show_recent_searched"
    private const val KEY_SHOW_SMB_NAS_HOME = "show_smb_nas_home"
    private const val KEY_SHOW_FTP_SERVICE_HOME = "show_ftp_service_home"
    private const val KEY_FILE_ICON_SIZE_DP = "file_icon_size_dp"
    private const val KEY_HOME_ICON_SIZE_DP = "home_icon_size_dp"
    const val DEFAULT_FILE_ICON_SIZE_DP = 36f
    const val DEFAULT_HOME_ICON_SIZE_DP = 36f
    const val MIN_FILE_ICON_SIZE_DP = 24f
    const val MAX_FILE_ICON_SIZE_DP = 52f

    private var appContext: Context? = null

    var themeMode by mutableStateOf(GmyThemeMode.SYSTEM)
        private set
    var filterSmallImages by mutableStateOf(false)
        private set
    var showHiddenFiles by mutableStateOf(true)
        private set
    var showSearchHistory by mutableStateOf(true)
        private set
    var showRecentSearchedFiles by mutableStateOf(true)
        private set
    var showSmbNasOnHome by mutableStateOf(true)
        private set
    var showFtpServiceOnHome by mutableStateOf(true)
        private set
    var fileIconSizeDp by mutableFloatStateOf(DEFAULT_FILE_ICON_SIZE_DP)
        private set
    var homeIconSizeDp by mutableFloatStateOf(DEFAULT_HOME_ICON_SIZE_DP)
        private set
    var isImmersiveDarkOverride by mutableStateOf(false)

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val modeName = prefs.getString(KEY_THEME_MODE, GmyThemeMode.SYSTEM.name) ?: GmyThemeMode.SYSTEM.name
        themeMode = runCatching { GmyThemeMode.valueOf(modeName) }.getOrDefault(GmyThemeMode.SYSTEM)
        filterSmallImages = prefs.getBoolean(KEY_FILTER_SMALL_IMAGES, false)
        if (!prefs.getBoolean(KEY_HIDDEN_DEFAULT_TRUE_MIGRATED, false)) {
            prefs.edit()
                .putBoolean(KEY_SHOW_HIDDEN_FILES, true)
                .putBoolean(KEY_HIDDEN_DEFAULT_TRUE_MIGRATED, true)
                .apply()
        }
        showHiddenFiles = prefs.getBoolean(KEY_SHOW_HIDDEN_FILES, true)
        showSearchHistory = prefs.getBoolean(KEY_SHOW_SEARCH_HISTORY, true)
        showRecentSearchedFiles = prefs.getBoolean(KEY_SHOW_RECENT_SEARCHED, true)
        showSmbNasOnHome = prefs.getBoolean(KEY_SHOW_SMB_NAS_HOME, true)
        showFtpServiceOnHome = prefs.getBoolean(KEY_SHOW_FTP_SERVICE_HOME, true)
        fileIconSizeDp = prefs.getFloat(KEY_FILE_ICON_SIZE_DP, DEFAULT_FILE_ICON_SIZE_DP)
            .coerceIn(MIN_FILE_ICON_SIZE_DP, MAX_FILE_ICON_SIZE_DP)
        homeIconSizeDp = prefs.getFloat(KEY_HOME_ICON_SIZE_DP, DEFAULT_HOME_ICON_SIZE_DP)
            .coerceIn(MIN_FILE_ICON_SIZE_DP, MAX_FILE_ICON_SIZE_DP)
    }

    fun updateThemeMode(mode: GmyThemeMode) {
        themeMode = mode
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putString(KEY_THEME_MODE, mode.name)?.apply()
    }

    fun updateFilterSmallImages(enabled: Boolean) {
        filterSmallImages = enabled
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_FILTER_SMALL_IMAGES, enabled)?.apply()
    }

    fun updateShowHiddenFiles(enabled: Boolean) {
        showHiddenFiles = enabled
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_SHOW_HIDDEN_FILES, enabled)?.apply()
    }

    fun updateShowSearchHistory(enabled: Boolean) {
        showSearchHistory = enabled
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_SHOW_SEARCH_HISTORY, enabled)?.apply()
    }

    fun updateShowRecentSearchedFiles(enabled: Boolean) {
        showRecentSearchedFiles = enabled
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_SHOW_RECENT_SEARCHED, enabled)?.apply()
    }

    fun updateShowSmbNasOnHome(enabled: Boolean) {
        showSmbNasOnHome = enabled
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_SHOW_SMB_NAS_HOME, enabled)?.apply()
    }

    fun updateShowFtpServiceOnHome(enabled: Boolean) {
        showFtpServiceOnHome = enabled
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_SHOW_FTP_SERVICE_HOME, enabled)?.apply()
    }

    fun updateFileIconSizeDp(sizeDp: Float) {
        val clamped = sizeDp.coerceIn(MIN_FILE_ICON_SIZE_DP, MAX_FILE_ICON_SIZE_DP)
        fileIconSizeDp = clamped
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putFloat(KEY_FILE_ICON_SIZE_DP, clamped)?.apply()
    }

    fun updateHomeIconSizeDp(sizeDp: Float) {
        val clamped = sizeDp.coerceIn(MIN_FILE_ICON_SIZE_DP, MAX_FILE_ICON_SIZE_DP)
        homeIconSizeDp = clamped
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putFloat(KEY_HOME_ICON_SIZE_DP, clamped)?.apply()
    }
}

data class GmyPalette(
    val isDark: Boolean,
    val background: Color,
    val surfaceDark: Color,
    val surfaceElevated: Color,
    val surfaceCard: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val dividerSubtle: Color,
    val amberGold: Color,
    val amberGoldDim: Color
)

private val DarkGmyPalette = GmyPalette(
    isDark = true,
    background = Color(0xFF000000),
    surfaceDark = Color(0xFF141416),
    surfaceElevated = Color(0xFF1E1E22),
    surfaceCard = Color(0xFF242429),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFF8E8E93),
    dividerSubtle = Color(0xFF26262A),
    amberGold = Color(0xFFF5B400),
    amberGoldDim = Color(0x33F5B400)
)

private val LightGmyPalette = GmyPalette(
    isDark = false,
    background = Color(0xFFF7F8FA),
    surfaceDark = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEEEEF2),
    surfaceCard = Color(0xFFE5E6EC),
    textPrimary = Color(0xFF111113),
    textSecondary = Color(0xFF6E6E73),
    dividerSubtle = Color(0xFFE2E2E8),
    amberGold = Color(0xFFE5A400),
    amberGoldDim = Color(0x28E5A400)
)

val LocalGmyPalette = staticCompositionLocalOf { DarkGmyPalette }

object GmyColors {
    val AmoledBlack: Color
        @Composable @ReadOnlyComposable get() = LocalGmyPalette.current.background
    val SurfaceDark: Color
        @Composable @ReadOnlyComposable get() = LocalGmyPalette.current.surfaceDark
    val SurfaceElevated: Color
        @Composable @ReadOnlyComposable get() = LocalGmyPalette.current.surfaceElevated
    val SurfaceCard: Color
        @Composable @ReadOnlyComposable get() = LocalGmyPalette.current.surfaceCard
    val TextPrimary: Color
        @Composable @ReadOnlyComposable get() = LocalGmyPalette.current.textPrimary
    val TextSecondary: Color
        @Composable @ReadOnlyComposable get() = LocalGmyPalette.current.textSecondary
    val DividerSubtle: Color
        @Composable @ReadOnlyComposable get() = LocalGmyPalette.current.dividerSubtle
    val AmberGoldDim: Color
        @Composable @ReadOnlyComposable get() = LocalGmyPalette.current.amberGoldDim

    val AmberGold = Color(0xFFF5B400)
    val ElectricBlue = Color(0xFF3186FF)
    val EmeraldGreen = Color(0xFF34C759)
    val CoralRed = Color(0xFFE85D5D)
    val DangerRed = Color(0xFFEF4444)
    val PurpleAccent = Color(0xFF8B5CF6)
    val CyanTeal = Color(0xFF14B8A6)
}

object GmyMotion {
    fun <T> bouncySpring() = spring<T>(
        dampingRatio = 0.55f,
        stiffness = 400f
    )

    fun <T> snappySpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 1500f
    )

    fun listPlacementSpring() = spring<IntOffset>(
        dampingRatio = 0.8f,
        stiffness = 600f
    )

    fun screenSlideTransition(forward: Boolean = true): ContentTransform {
        val enterOffset: (Int) -> Int = { fullWidth -> if (forward) fullWidth / 5 else -fullWidth / 6 }
        val exitOffset: (Int) -> Int = { fullWidth -> if (forward) -fullWidth / 6 else fullWidth / 5 }
        return (slideInHorizontally(animationSpec = tween(165), initialOffsetX = enterOffset) +
                fadeIn(animationSpec = tween(130)))
            .togetherWith(
                slideOutHorizontally(animationSpec = tween(145), targetOffsetX = exitOffset) +
                        fadeOut(animationSpec = tween(110))
            )
    }

    fun bottomBarEnter(): EnterTransition =
        slideInVertically(animationSpec = bouncySpring(), initialOffsetY = { it }) +
                fadeIn(animationSpec = tween(180))

    fun bottomBarExit(): ExitTransition =
        slideOutVertically(animationSpec = snappySpring(), targetOffsetY = { it }) +
                fadeOut(animationSpec = tween(150))
}

fun Modifier.gmyBouncyClick(
    pressedScale: Float = 0.92f,
    onClick: () -> Unit
): Modifier = composed {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = GmyMotion.bouncySpring(),
        label = "gmy_bouncy_click"
    )
    this
        .scale(scale)
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    isPressed = true
                    val released = tryAwaitRelease()
                    isPressed = false
                    if (released) onClick()
                }
            )
        }
}

private val GmyDarkColorScheme = darkColorScheme(
    primary = DarkGmyPalette.amberGold,
    onPrimary = Color.Black,
    primaryContainer = DarkGmyPalette.surfaceElevated,
    onPrimaryContainer = DarkGmyPalette.amberGold,
    secondary = Color(0xFF3186FF),
    onSecondary = Color.White,
    background = DarkGmyPalette.background,
    onBackground = DarkGmyPalette.textPrimary,
    surface = DarkGmyPalette.surfaceDark,
    onSurface = DarkGmyPalette.textPrimary,
    surfaceVariant = DarkGmyPalette.surfaceElevated,
    onSurfaceVariant = DarkGmyPalette.textSecondary,
    outline = DarkGmyPalette.dividerSubtle
)

private val GmyLightColorScheme = lightColorScheme(
    primary = LightGmyPalette.amberGold,
    onPrimary = Color.Black,
    primaryContainer = LightGmyPalette.surfaceElevated,
    onPrimaryContainer = LightGmyPalette.amberGold,
    secondary = Color(0xFF3186FF),
    onSecondary = Color.White,
    background = LightGmyPalette.background,
    onBackground = LightGmyPalette.textPrimary,
    surface = LightGmyPalette.surfaceDark,
    onSurface = LightGmyPalette.textPrimary,
    surfaceVariant = LightGmyPalette.surfaceElevated,
    onSurfaceVariant = LightGmyPalette.textSecondary,
    outline = LightGmyPalette.dividerSubtle
)

@Composable
fun GmyExploreTheme(
    themeMode: GmyThemeMode = GmyAppSettings.themeMode,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        GmyThemeMode.SYSTEM -> isSystemInDarkTheme()
        GmyThemeMode.LIGHT -> false
        GmyThemeMode.DARK -> true
    }
    val palette = if (useDark) DarkGmyPalette else LightGmyPalette
    val colorScheme = if (useDark) GmyDarkColorScheme else GmyLightColorScheme

    val typography = remember(palette) {
        Typography(
            headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary),
            titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary),
            titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary),
            bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, color = palette.textPrimary),
            bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = palette.textSecondary),
            labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            if (GmyAppSettings.isImmersiveDarkOverride) {
                window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            } else {
                val bgArgb = palette.background.toArgb()
                window.setBackgroundDrawable(ColorDrawable(bgArgb))
                @Suppress("DEPRECATION")
                window.statusBarColor = bgArgb
                @Suppress("DEPRECATION")
                window.navigationBarColor = bgArgb
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !useDark
                    isAppearanceLightNavigationBars = !useDark
                }
            }
        }
    }

    CompositionLocalProvider(LocalGmyPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
