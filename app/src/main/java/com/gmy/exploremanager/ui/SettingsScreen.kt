package com.gmy.exploremanager.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.R
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.GmyMotion
import com.gmy.exploremanager.ui.theme.GmyThemeMode
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlin.math.roundToInt

/**
 * 设置页（1:1 复刻截图样式，顶部增加「跟随系统 / 白天模式 / 黑夜模式」三态切换）
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit
) {
    val palette = LocalGmyPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
    ) {
        // 顶部栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = GmyColors.TextPrimary
                )
            }
            Text(
                text = "设置",
                color = GmyColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            // 1. 顶部主题模式切换（跟随系统 / 白天模式 / 黑夜模式）
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "外观模式",
                        color = GmyColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "支持白天模式、黑夜模式以及自动跟随系统切换。",
                        color = GmyColors.TextSecondary,
                        fontSize = 13.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(GmyColors.SurfaceElevated)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        GmyThemeMode.entries.forEach { mode ->
                            val selected = GmyAppSettings.themeMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) GmyColors.AmberGold else Color.Transparent)
                                    .clickable { GmyAppSettings.updateThemeMode(mode) }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (selected) Color.Black else GmyColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // 1.5a 首页图标尺寸调节（独立控制首页八宫格与快捷访问，与文件夹/列表互不影响）
            item {
                val homeIconSizeDp = GmyAppSettings.homeIconSizeDp
                val homeTileScale = (homeIconSizeDp / GmyAppSettings.DEFAULT_HOME_ICON_SIZE_DP)
                    .coerceIn(0.67f, 1.30f)
                val homeTileBoxDp = (46f * homeTileScale).dp
                IconSizeSettingSection(
                    title = "首页图标尺寸",
                    subtitle = "单独调控「首页」八宫格分类、快捷访问与存储服务图标大小。",
                    valueDp = homeIconSizeDp,
                    defaultDp = GmyAppSettings.DEFAULT_HOME_ICON_SIZE_DP,
                    onValueChange = { GmyAppSettings.updateHomeIconSizeDp(it) },
                    onReset = { GmyAppSettings.updateHomeIconSizeDp(GmyAppSettings.DEFAULT_HOME_ICON_SIZE_DP) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(homeTileBoxDp)
                                .clip(RoundedCornerShape((13f * homeTileScale).dp))
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_cat_image),
                                contentDescription = "图片分类",
                                tint = Color.Unspecified,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(homeTileBoxDp)
                                .clip(RoundedCornerShape((13f * homeTileScale).dp))
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_cat_document),
                                contentDescription = "文档分类",
                                tint = Color.Unspecified,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "首页分类图标（8 宫格同步缩放）",
                                color = GmyColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "图片 / 视频 / 文档等首页入口独立缩放",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // 1.5b 文件夹与文件列表图标尺寸调节（独立控制手机存储、分类列表、视频预览缩略图等）
            item {
                val fileIconSizeDp = GmyAppSettings.fileIconSizeDp
                val previewBoxDp = fileIconSizeDp.dp
                IconSizeSettingSection(
                    title = "文件夹与列表图标尺寸",
                    subtitle = "单独调控「手机存储」文件夹、文档/图片/视频列表与快捷访问页图标尺寸。",
                    valueDp = fileIconSizeDp,
                    defaultDp = GmyAppSettings.DEFAULT_FILE_ICON_SIZE_DP,
                    onValueChange = { GmyAppSettings.updateFileIconSizeDp(it) },
                    onReset = { GmyAppSettings.updateFileIconSizeDp(GmyAppSettings.DEFAULT_FILE_ICON_SIZE_DP) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(previewBoxDp)
                                .clip(RoundedCornerShape((fileIconSizeDp * 0.24f).dp))
                                .background(GmyColors.AmberGold.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = GmyColors.AmberGold,
                                modifier = Modifier.size((fileIconSizeDp * 0.64f).dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Download（示例文件夹）",
                                color = GmyColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "128 项 · 手机存储列表样式",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DocumentFormatBadge(
                            extension = "pdf",
                            modifier = Modifier.size(previewBoxDp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "实验指导手册2026.pdf",
                                color = GmyColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "730 KB · 文档/文件缩略图",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(previewBoxDp)
                                .clip(RoundedCornerShape((fileIconSizeDp * 0.22f).dp))
                                .background(GmyColors.ElectricBlue.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = null,
                                tint = GmyColors.ElectricBlue,
                                modifier = Modifier.size((fileIconSizeDp * 0.56f).dp)
                            )
                        }
                    }
                }
            }

            // 2. 过滤小图片
            item {
                SettingToggleRow(
                    title = "过滤小图片",
                    subtitle = "开启后，可隐藏小于30KB的图片。",
                    checked = GmyAppSettings.filterSmallImages,
                    isDark = palette.isDark,
                    onCheckedChange = { GmyAppSettings.updateFilterSmallImages(it) }
                )
            }

            // 3. 显示隐藏文件夹和文件
            item {
                SettingToggleRow(
                    title = "显示隐藏文件夹和文件",
                    subtitle = "默认开启；关闭后将隐藏以“.”开头的隐藏文件夹和文件。",
                    checked = GmyAppSettings.showHiddenFiles,
                    isDark = palette.isDark,
                    onCheckedChange = { GmyAppSettings.updateShowHiddenFiles(it) }
                )
            }

            // 4. 显示搜索历史记录
            item {
                SettingToggleRow(
                    title = "显示搜索历史记录",
                    subtitle = null,
                    checked = GmyAppSettings.showSearchHistory,
                    isDark = palette.isDark,
                    onCheckedChange = { GmyAppSettings.updateShowSearchHistory(it) }
                )
            }

            // 5. 显示最近搜索文件
            item {
                SettingToggleRow(
                    title = "显示最近搜索文件",
                    subtitle = null,
                    checked = GmyAppSettings.showRecentSearchedFiles,
                    isDark = palette.isDark,
                    onCheckedChange = { GmyAppSettings.updateShowRecentSearchedFiles(it) }
                )
            }

            // 6. 主页「存储与服务」服务项开关
            item {
                SettingToggleRow(
                    title = "显示局域网 SMB/NAS 共享盘",
                    subtitle = "关闭后，主页面中将不再显示局域网 SMB/NAS 共享盘入口。",
                    checked = GmyAppSettings.showSmbNasOnHome,
                    isDark = palette.isDark,
                    onCheckedChange = { GmyAppSettings.updateShowSmbNasOnHome(it) }
                )
            }

            item {
                SettingToggleRow(
                    title = "显示本机 FTP 服务",
                    subtitle = "关闭后，主页面中将不再显示本机 FTP 服务开关。",
                    checked = GmyAppSettings.showFtpServiceOnHome,
                    isDark = palette.isDark,
                    onCheckedChange = { GmyAppSettings.updateShowFtpServiceOnHome(it) }
                )
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    isDark: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                color = GmyColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = GmyColors.TextSecondary,
                    fontSize = 13.sp
                )
            }
        }
        GmyPillRingSwitch(
            checked = checked,
            isDark = isDark,
            onCheckedChange = onCheckedChange
        )
    }
}

/**
 * 1:1 复刻截图中的琥珀金圆环胶囊开关
 */
@Composable
private fun GmyPillRingSwitch(
    checked: Boolean,
    isDark: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val trackColor by animateColorAsState(
        targetValue = when {
            checked && isDark -> Color(0xFF5C4305)
            checked && !isDark -> Color(0xFFFDE68A)
            !checked && isDark -> Color(0xFF232326)
            else -> Color(0xFFDCDCE2)
        },
        label = "switch_track"
    )
    val ringBorderColor by animateColorAsState(
        targetValue = if (checked) GmyColors.AmberGold else Color(0xFF6E6E73),
        label = "switch_ring"
    )
    val thumbBgColor = if (isDark) Color(0xFF141416) else Color.White
    val offsetX by animateDpAsState(
        targetValue = if (checked) 24.dp else 2.dp,
        animationSpec = GmyMotion.snappySpring(),
        label = "switch_thumb"
    )

    Box(
        modifier = Modifier
            .width(50.dp)
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(trackColor)
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = offsetX)
                .size(24.dp)
                .clip(CircleShape)
                .background(thumbBgColor)
                .border(width = 3.dp, color = ringBorderColor, shape = CircleShape)
        )
    }
}

@Composable
private fun IconSizeSettingSection(
    title: String,
    subtitle: String,
    valueDp: Float,
    defaultDp: Float,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
    previewContent: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = GmyColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    color = GmyColors.TextSecondary,
                    fontSize = 13.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                color = GmyColors.AmberGoldDim,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "${valueDp.roundToInt()} dp",
                    color = GmyColors.AmberGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        Surface(
            color = GmyColors.SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, GmyColors.DividerSubtle, RoundedCornerShape(16.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "效果演示预览框",
                        color = GmyColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (valueDp.roundToInt() != defaultDp.roundToInt()) {
                        Text(
                            text = "恢复默认 (${defaultDp.roundToInt()}dp)",
                            color = GmyColors.AmberGold,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onReset() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                previewContent()
            }
        }

        Column {
            Slider(
                value = valueDp,
                onValueChange = onValueChange,
                valueRange = GmyAppSettings.MIN_FILE_ICON_SIZE_DP..GmyAppSettings.MAX_FILE_ICON_SIZE_DP,
                steps = 13,
                colors = SliderDefaults.colors(
                    thumbColor = GmyColors.AmberGold,
                    activeTrackColor = GmyColors.AmberGold,
                    inactiveTrackColor = GmyColors.SurfaceElevated
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("紧凑 (24dp)", color = GmyColors.TextSecondary, fontSize = 11.sp)
                Text("默认 (${defaultDp.roundToInt()}dp)", color = GmyColors.TextSecondary, fontSize = 11.sp)
                Text("放大 (52dp)", color = GmyColors.TextSecondary, fontSize = 11.sp)
            }
        }
    }
}
