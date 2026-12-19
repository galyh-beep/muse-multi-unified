package com.museai.container.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.museai.container.AccountStatsLogic
import com.museai.container.OpsDiagnosticsLogic
import com.museai.container.QuotaLogic
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MonitorPage(
    accounts: List<MuseAccount>,
    activeAccountId: String? = null,
    warmAccountIds: Set<String> = emptySet(),
    telemetry: HomeTelemetry,
    dailyActivity: List<DailyActivityPoint>,
    onRefreshTelemetry: () -> Unit,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeSelected: (ThemeMode) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val activeCount = remember(accounts) { accounts.count { it.status == AccountStatus.ACTIVE } }
    val newCount = remember(accounts) { accounts.count { it.status == AccountStatus.NEW } }
    val totalOpens = remember(accounts) { accounts.sumOf { it.openCount } }
    val totalDurationSeconds = remember(accounts) { accounts.sumOf { it.totalSessionSeconds } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "monitor_header", contentType = "header") {
            MonitorHeaderBlock(
                eyebrow = "MUSE MULTI • TELEMETRY",
                title = "System Monitor",
                subtitle = "Statistik sesi, RAM, storage & probe",
                telemetry = telemetry,
                onRefresh = onRefreshTelemetry,
                themeMode = themeMode,
                onThemeModeSelected = onThemeModeSelected
            )
        }

        item(key = "meta_strip", contentType = "meta_strip") {
            MonitorMetaStrip(
                accountsCount = accounts.size,
                telemetry = telemetry
            )
        }

        item(key = "hero_summary", contentType = "hero_summary") {
            HeroSessionSummaryCard(
                totalAccounts = accounts.size,
                activeCount = activeCount,
                newCount = newCount,
                totalOpens = totalOpens,
                totalDurationSeconds = totalDurationSeconds,
                cookieCount = telemetry.cookieProfileCount
            )
        }

        item(key = "agent_ops", contentType = "agent_ops") {
            AccountOpsSummaryCard(
                accounts = accounts,
                activeAccountId = activeAccountId,
                warmAccountIds = warmAccountIds
            )
        }

        item(key = "hero_activity", contentType = "hero_activity") {
            HeroActivityAndDistributionCard(
                accounts = accounts,
                dailyActivity = dailyActivity
            )
        }

        item(key = "telemetry_grid", contentType = "telemetry_grid") {
            TelemetryKpiGrid(
                telemetry = telemetry,
                onProbeClick = onRefreshTelemetry
            )
        }

        item(key = "account_quotas", contentType = "account_quotas") {
            AccountQuotaSummaryCard(accounts = accounts)
        }
    }
}

@Composable
private fun MonitorMetaStrip(
    accountsCount: Int,
    telemetry: HomeTelemetry
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HeaderMetaPill(
                label = "Profil",
                value = "$accountsCount Akun",
                valueBg = MuseColors.SurfaceSand,
                valueColor = MuseColors.Ink,
                modifier = Modifier.weight(1f)
            )
            HeaderMetaPill(
                label = "Cookie",
                value = "${telemetry.cookieProfileCount}/$accountsCount Login",
                valueBg = MuseColors.LavenderSoft,
                valueColor = MuseColors.LavenderDeep,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HeaderMetaPill(
                label = "Tab RAM",
                value = "${telemetry.warmWebViewCount}/" +
                    "${telemetry.warmWebViewCapacity} Warm",
                valueBg = MuseColors.TealBg,
                valueColor = MuseColors.TealInk,
                modifier = Modifier.weight(1f)
            )
            val probePillValue = when {
                telemetry.isProbing -> "Sync..."
                telemetry.museOnline == true -> "${telemetry.museLatencyMs ?: 0} ms"
                telemetry.museOnline == false -> "Offline"
                else -> "-- ms"
            }
            val probePillBg = if (telemetry.museOnline == false) MuseColors.PinkSoft else MuseColors.YellowBg
            val probePillText = if (telemetry.museOnline == false) MuseColors.PinkDeep else MuseColors.YellowInk
            HeaderMetaPill(
                label = "muse.ai",
                value = probePillValue,
                valueBg = probePillBg,
                valueColor = probePillText,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun HeaderMetaPill(
    label: String,
    value: String,
    valueBg: Color,
    valueColor: Color,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MuseColors.SurfaceWhite,
        border = BorderStroke(2.dp, MuseColors.Ink)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (compact) 8.dp else 12.dp,
                    end = 5.dp, top = 6.dp, bottom = 6.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = if (compact) {
                    MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = MuseColors.TextMuted,
                maxLines = 1,
                softWrap = false
            )
            Surface(
                shape = CircleShape,
                color = valueBg
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelMedium,
                    color = valueColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(
                        horizontal = if (compact) 6.dp else 9.dp,
                        vertical = 3.dp
                    )
                )
            }
        }
    }
}

@Composable
private fun HeroSessionSummaryCard(
    totalAccounts: Int,
    activeCount: Int,
    newCount: Int,
    totalOpens: Int,
    totalDurationSeconds: Long,
    cookieCount: Int
) {
    val activeRatio = if (totalAccounts > 0) activeCount.toFloat() / totalAccounts else 0f
    val animatedRatio by animateFloatAsState(
        targetValue = activeRatio,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "active_ratio_anim"
    )
    val activePercent = (activeRatio * 100f).toInt()

    MuseCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = MuseColors.SurfaceWhite,
        borderColor = MuseColors.Ink,
        borderWidth = 2.dp,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Ringkasan Sesi Profil",
                        style = MaterialTheme.typography.titleSmall,
                        color = MuseColors.Ink
                    )
                    Surface(
                        shape = CircleShape,
                        color = MuseColors.Ink
                    ) {
                        Text(
                            text = "$activeCount Aktif • $newCount Baru",
                            style = MaterialTheme.typography.labelMedium,
                            color = MuseColors.CanvasBg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier.size(90.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeWidth = 10.dp.toPx()
                            val diameter = size.minDimension - strokeWidth
                            val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
                            val arcSize = Size(diameter, diameter)

                            drawArc(
                                color = MuseColors.SurfaceSand,
                                startAngle = 135f,
                                sweepAngle = 270f,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )

                            if (animatedRatio > 0f) {
                                drawArc(
                                    color = MuseColors.Teal,
                                    startAngle = 135f,
                                    sweepAngle = 270f * animatedRatio,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "$activePercent%",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 20.sp
                                ),
                                color = MuseColors.Ink
                            )
                            Text(
                                text = "AKTIF",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 9.sp),
                                color = MuseColors.TextSecondary
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "TOTAL PROFIL TERISOLASI",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.5.sp
                            ),
                            color = MuseColors.YellowInk
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "$totalAccounts",
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
                                color = MuseColors.Ink
                            )
                            Text(
                                text = "Akun Muse",
                                style = MaterialTheme.typography.titleSmall,
                                color = MuseColors.TextSecondary,
                                modifier = Modifier.padding(bottom = 5.dp)
                            )
                        }
                        Text(
                            text = "Isolasi penuh cookie, storage & cache per profil",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary,
                            maxLines = 2
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroMiniPillCard(
                        label = "Dibuka",
                        value = "${totalOpens}x",
                        containerColor = MuseColors.SurfaceWhite,
                        borderColor = MuseColors.PinkSoft,
                        valueColor = MuseColors.PinkDeep,
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniPillCard(
                        label = "Durasi",
                        value = formatCompactDuration(totalDurationSeconds),
                        containerColor = MuseColors.SurfaceWhite,
                        borderColor = MuseColors.TealSoft,
                        valueColor = MuseColors.TealInk,
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniPillCard(
                        label = "Login",
                        value = "$cookieCount/$totalAccounts",
                        containerColor = MuseColors.SurfaceWhite,
                        borderColor = MuseColors.LavenderSoft,
                        valueColor = MuseColors.LavenderDeep,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroMiniPillCard(
    label: String,
    value: String,
    containerColor: Color,
    borderColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(2.dp, MuseColors.Ink)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                color = MuseColors.TextSecondary,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroActivityAndDistributionCard(
    accounts: List<MuseAccount>,
    dailyActivity: List<DailyActivityPoint>
) {
    val weekTotal = remember(dailyActivity) { dailyActivity.sumOf { it.count } }

    MuseCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = MuseColors.DarkCard,
        borderColor = MuseColors.TealDeep,
        borderWidth = 2.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Aktivitas Sesi 7 Hari",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = "Distribusi pembukaan profil & tren harian",
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.WorkspaceTextSecondary
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MuseColors.YellowSoft
                ) {
                    Text(
                        text = "$weekTotal sesi",
                        style = MaterialTheme.typography.labelMedium,
                        color = MuseColors.YellowInk,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(MuseColors.TealDeep),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (accounts.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MuseColors.TealSoft.copy(alpha = 0.4f))
                        )
                    } else {
                        accounts.forEach { acc ->
                            val weight = acc.openCount.coerceAtLeast(1).toFloat()
                            val barColor = if (acc.status == AccountStatus.ACTIVE) {
                                acc.accentColor
                            } else {
                                acc.accentColor.copy(alpha = 0.55f)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(weight)
                                    .fillMaxHeight()
                                    .background(barColor)
                            )
                        }
                    }
                }

                if (accounts.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        accounts.take(6).forEach { acc ->
                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.14f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(acc.accentColor)
                                    )
                                    Text(
                                        text = "${acc.label} (${acc.openCount}x)",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ActivitySparklineBars(dailyActivity = dailyActivity)
        }
    }
}

@Composable
private fun ActivitySparklineBars(dailyActivity: List<DailyActivityPoint>) {
    val maxCount = dailyActivity.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    val barPalette = listOf(
        MuseColors.Pink,
        MuseColors.Yellow,
        MuseColors.LavenderDeep,
        MuseColors.Orange,
        MuseColors.Teal,
        MuseColors.Pink,
        MuseColors.TealDeep
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MuseColors.SurfaceWhite,
        border = BorderStroke(2.dp, MuseColors.Ink)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            dailyActivity.forEachIndexed { index, point ->
                val isToday = index == dailyActivity.lastIndex
                val fraction = if (point.count == 0) 0.12f else (point.count.toFloat() / maxCount).coerceIn(0.22f, 1f)
                val animatedHeight by animateFloatAsState(
                    targetValue = fraction,
                    animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
                    label = "bar_height_$index"
                )
                val activeColor = if (isToday) MuseColors.Teal else barPalette[index % barPalette.size]
                val barColor = if (point.count == 0) MuseColors.SurfaceSand else activeColor

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (point.count > 0) "${point.count}" else "·",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                        color = if (point.count > 0) MuseColors.Ink else MuseColors.TextMuted
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.56f)
                                .fillMaxHeight(animatedHeight)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                                .background(barColor)
                        )
                    }
                    Text(
                        text = point.dayLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 10.sp,
                            fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.SemiBold
                        ),
                        color = if (isToday) MuseColors.TealInk else MuseColors.TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryKpiGrid(
    telemetry: HomeTelemetry,
    onProbeClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val heapRatio = (telemetry.appHeapUsedMb.toFloat() / telemetry.appHeapMaxMb.coerceAtLeast(1)).coerceIn(0.06f, 1f)
            TelemetryTile(
                icon = Icons.Rounded.Memory,
                title = "MEMORI & HEAP",
                mainValue = "${telemetry.appHeapUsedMb}/${telemetry.appHeapMaxMb} MB",
                subValue = String.format(
                    Locale.US,
                    "RAM %.1f/%.1f GB (%d%%)",
                    telemetry.deviceRamUsedGb,
                    telemetry.deviceRamTotalGb,
                    telemetry.deviceRamPercent
                ),
                containerColor = MuseColors.SurfaceWhite,
                borderColor = MuseColors.PinkSoft,
                accentColor = MuseColors.PinkDeep,
                barColor = MuseColors.Pink,
                progress = heapRatio,
                modifier = Modifier.weight(1f)
            )

            val storageRatio = (telemetry.profileStorageBytes.toFloat() / (256f * 1024f * 1024f)).coerceIn(0.08f, 1f)
            TelemetryTile(
                icon = Icons.Rounded.Storage,
                title = "DATA PROFIL",
                mainValue = formatBytes(telemetry.profileStorageBytes),
                subValue = String.format(Locale.US, "Bebas %.1f GB", telemetry.deviceFreeGb),
                containerColor = MuseColors.SurfaceWhite,
                borderColor = MuseColors.TealSoft,
                accentColor = MuseColors.TealInk,
                barColor = MuseColors.Teal,
                progress = storageRatio,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val shortVersion = telemetry.webViewVersion.split(".").take(2).joinToString(".")
            TelemetryTile(
                icon = Icons.Rounded.Web,
                title = "ENGINE WEBVIEW",
                mainValue = "v$shortVersion",
                subValue = if (telemetry.multiProfileSupported) {
                    "Multi-Profile • ${telemetry.warmWebViewCount} RAM"
                } else {
                    "Fallback Mode"
                },
                containerColor = MuseColors.SurfaceWhite,
                borderColor = MuseColors.LavenderSoft,
                accentColor = MuseColors.LavenderDeep,
                barColor = MuseColors.LavenderDeep,
                progress = if (telemetry.multiProfileSupported) 1f else 0.4f,
                modifier = Modifier.weight(1f)
            )

            val (probeLabel, probeBg, probeBorder, probeText, probeBar, probeProgress) = when {
                telemetry.isProbing -> ProbeUiState(
                    "Menguji...", MuseColors.YellowBg, MuseColors.YellowSoft, MuseColors.YellowInk, MuseColors.Yellow, 0.5f
                )
                telemetry.museOnline == true -> {
                    val ms = telemetry.museLatencyMs ?: 0L
                    ProbeUiState(
                        "${ms} ms", MuseColors.OrangeBg, MuseColors.OrangeSoft, MuseColors.OrangeInk, MuseColors.Orange, (1f - (ms / 1500f)).coerceIn(0.25f, 1f)
                    )
                }
                telemetry.museOnline == false -> ProbeUiState(
                    "Offline", MuseColors.PinkBg, MuseColors.PinkSoft, MuseColors.DangerInk, MuseColors.DangerRed, 0.18f
                )
                else -> ProbeUiState(
                    "-- ms", MuseColors.SurfaceWhite, MuseColors.BorderSubtle, MuseColors.TextSecondary, MuseColors.Teal, 0.12f
                )
            }

            TelemetryTile(
                icon = Icons.Rounded.Language,
                title = "PROBE MUSE.AI",
                mainValue = probeLabel,
                subValue = when {
                    telemetry.isProbing -> "TLS / HEAD check..."
                    telemetry.museOnline == true -> "HTTPS ${telemetry.museHttpStatus ?: 200} • Ketuk uji"
                    telemetry.museOnline == false -> "Gagal • Ketuk ulang"
                    else -> "Ketuk untuk uji"
                },
                containerColor = probeBg,
                borderColor = probeBorder,
                accentColor = probeText,
                barColor = probeBar,
                progress = probeProgress,
                onClick = onProbeClick,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private data class ProbeUiState(
    val label: String,
    val bg: Color,
    val border: Color,
    val text: Color,
    val bar: Color,
    val progress: Float
)

@Composable
private fun TelemetryTile(
    icon: ImageVector,
    title: String,
    mainValue: String,
    subValue: String,
    containerColor: Color,
    borderColor: Color,
    accentColor: Color,
    barColor: Color,
    progress: Float,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "tile_progress_$title"
    )

    MuseCard(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        containerColor = containerColor,
        borderColor = borderColor,
        borderWidth = 2.dp,
        shadowElevation = 0.dp,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp
                    ),
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Text(
                text = mainValue,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MuseColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.78f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(barColor)
                )
            }

            Text(
                text = subValue,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MuseColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AccountOpsSummaryCard(
    accounts: List<MuseAccount>,
    activeAccountId: String? = null,
    warmAccountIds: Set<String> = emptySet()
) {
    val vmSummary = remember(accounts) {
        AccountStatsLogic.vmSummary(accounts.map { it.vmState })
    }
    val expiredCount = remember(accounts) { accounts.count { it.sessionExpired } }
    val totalUnread = remember(accounts) { accounts.sumOf { it.unreadCount } }
    val approvalSummary = remember(accounts) {
        AccountStatsLogic.approvalSummary(accounts.map { it.pendingApprovalsCount })
    }
    val latestOpsCheckedAt = remember(accounts) {
        accounts.maxOfOrNull { it.opsCheckedAtEpochMs } ?: 0L
    }
    val opsCheckedText = remember(
        latestOpsCheckedAt, approvalSummary, accounts.size
    ) {
        val approvalNote = when {
            approvalSummary.knownCount == 0 -> "approval belum terbaca"
            approvalSummary.knownCount < accounts.size ->
                "approval terbaca ${approvalSummary.knownCount}/${accounts.size} akun"
            else -> null
        }
        if (latestOpsCheckedAt > 0L) {
            val formatted = SimpleDateFormat("dd MMM HH:mm", Locale("id", "ID"))
                .format(Date(latestOpsCheckedAt))
            listOfNotNull(
                "Ops terakhir dicek $formatted",
                "hanya akun yang WebView-nya pernah terbuka yang terbaca",
                approvalNote
            ).joinToString(" • ")
        } else {
            "Ops belum pernah terbaca • buka akun agar status VM & panel approval diprobe"
        }
    }
    val accountsWithTasks = remember(accounts) { accounts.filter { it.scheduledTasks.isNotEmpty() } }
    val latestDiagnostics = remember(accounts) {
        accounts.mapNotNull { it.opsDiagnostics }
            .maxByOrNull { it.checkedAtEpochMs }
    }
    val diagnosticsText = remember(
        latestDiagnostics, accounts, activeAccountId, warmAccountIds
    ) {
        latestDiagnostics?.let { diag ->
            val formatted = SimpleDateFormat(
                "dd MMM yyyy HH:mm", Locale("id", "ID")
            ).format(Date(diag.checkedAtEpochMs))
            val base = OpsDiagnosticsLogic.formatForCopy(diag, formatted)
            // Deteksi balasan per akun, generik tanpa label/nama/
            // email/ID, agar akun lama tetap terlihat saat akun
            // lain sedang aktif.
            val replyLines = accounts.mapIndexedNotNull { index, account ->
                account.opsDiagnostics
                    ?.takeIf {
                        it.replyCheckedAtEpochMs > 0L ||
                            it.replyWarm != null ||
                            it.replyReloadDeferReason.isNotEmpty()
                    }
                    ?.let { d ->
                        // Status warm live dari manager adalah
                        // sumber kebenaran; alasan evicted dipakai
                        // bila akun tidak lagi warm.
                        val isWarm = account.id in warmAccountIds
                        val deferReason = if (isWarm) {
                            d.replyReloadDeferReason
                        } else {
                            d.replyReloadDeferReason.takeIf {
                                it == "evicted" || it == "closed"
                            } ?: "evicted"
                        }
                        "- Akun ${index + 1}: observer " +
                            (if (d.replyObserverInstalled) "ya" else "tidak") +
                            "; node asisten " +
                            (d.replyAssistantNodeCount?.toString() ?: "-") +
                            "; indikator unread " +
                            (d.replyUnreadIndicatorCount?.toString() ?: "-") +
                            "; unread judul " +
                            (d.replyTitleUnreadCount?.toString() ?: "-") +
                            "; route " + d.replyRouteType.ifEmpty { "-" } +
                            "; dicek " + d.replyCheckedAtEpochMs +
                            "; sinyal terakhir " +
                            d.replyLastSignalAtEpochMs +
                            "; event jaringan " +
                            d.replyNetworkEventCount +
                            "; reload background " +
                            d.replyBackgroundReloadAtEpochMs +
                            "; warm " +
                            (if (isWarm) "ya" else "tidak") +
                            "; reload tertunda " +
                            OpsDiagnosticsLogic
                                .reloadDeferReasonLabel(deferReason) +
                            "; " +
                            AccountStatsLogic.replyDiagnosticNativeState(
                                isForegroundAccount =
                                    account.id == activeAccountId,
                                unreadCount = account.unreadCount
                            )
                    }
            }
            if (replyLines.isEmpty()) {
                base
            } else {
                base + "\n\nDeteksi balasan per akun:\n" +
                    replyLines.joinToString("\n")
            }
        }
    }
    val clipboardManager = LocalClipboardManager.current
    var diagnosticsExpanded by remember { mutableStateOf(false) }

    MuseCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = MuseColors.SurfaceWhite,
        borderColor = MuseColors.Ink,
        borderWidth = 2.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "MUSE OPS • STATUS AKUN",
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.6.sp),
                        color = MuseColors.TealInk
                    )
                    Text(
                        text = "VM, balasan baru & approval",
                        style = MaterialTheme.typography.titleMedium,
                        color = MuseColors.Ink
                    )
                }
                if (expiredCount > 0) {
                    Surface(shape = CircleShape, color = MuseColors.DangerRed.copy(alpha = 0.14f)) {
                        Text(
                            text = "$expiredCount expired",
                            style = MaterialTheme.typography.labelMedium,
                            color = MuseColors.DangerInk,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HeaderMetaPill(
                    label = "VM Live",
                    value = AccountStatsLogic.formatVmValue(vmSummary, accounts.size),
                    valueBg = MuseColors.TealBg,
                    valueColor = MuseColors.TealInk,
                    modifier = Modifier.weight(1f),
                    compact = true
                )
                HeaderMetaPill(
                    label = "Balasan",
                    value = "$totalUnread",
                    valueBg = if (totalUnread > 0) MuseColors.PinkSoft else MuseColors.SurfaceSand,
                    valueColor = if (totalUnread > 0) MuseColors.PinkDeep else MuseColors.Ink,
                    modifier = Modifier.weight(1f),
                    compact = true
                )
                HeaderMetaPill(
                    label = "Approval",
                    value = AccountStatsLogic.formatApprovalValue(approvalSummary, accounts.size),
                    valueBg = if (approvalSummary.totalCount > 0) MuseColors.YellowBg else MuseColors.SurfaceSand,
                    valueColor = if (approvalSummary.totalCount > 0) MuseColors.YellowInk else MuseColors.Ink,
                    modifier = Modifier.weight(1f),
                    compact = true
                )
            }

            Text(
                text = opsCheckedText,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MuseColors.TextMuted
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DIAGNOSTIK OPS (AMAN DIBAGIKAN)",
                    style = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = 0.5.sp, fontSize = 10.sp
                    ),
                    color = MuseColors.TextMuted
                )
                if (diagnosticsText != null) {
                    Surface(
                        shape = CircleShape,
                        color = MuseColors.SurfaceSand,
                        border = BorderStroke(1.5.dp, MuseColors.Ink),
                        modifier = Modifier.clickable {
                            diagnosticsExpanded = !diagnosticsExpanded
                        }
                    ) {
                        Text(
                            text = if (diagnosticsExpanded) "Tutup" else "Lihat",
                            style = MaterialTheme.typography.labelMedium,
                            color = MuseColors.Ink,
                            modifier = Modifier.padding(
                                horizontal = 12.dp, vertical = 6.dp
                            )
                        )
                    }
                }
            }
            if (diagnosticsText == null || latestDiagnostics == null) {
                Text(
                    text = "Belum ada diagnostik. Buka satu akun dulu, " +
                        "lalu kembali ke Monitor.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp
                    ),
                    color = MuseColors.TextSecondary
                )
            } else {
                if (!diagnosticsExpanded) {
                    Text(
                        text = "HTTP /api/session " +
                            (latestDiagnostics.sessionHttpStatus?.toString()
                                ?: "—") +
                            " • ${latestDiagnostics.sessionTopKeys.size} key" +
                            " • ${latestDiagnostics.endpointPaths.size} endpoint" +
                            " • observer balasan " +
                            (if (latestDiagnostics.replyObserverInstalled) {
                                "ya"
                            } else {
                                "tidak"
                            }) +
                            " • node asisten " +
                            (latestDiagnostics.replyAssistantNodeCount
                                ?.toString() ?: "-") +
                            if (latestDiagnostics.lastErrorCode.isNotEmpty()) {
                                " • error ${latestDiagnostics.lastErrorCode}"
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp
                        ),
                        color = MuseColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.CanvasBg.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = diagnosticsText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MuseColors.TextSecondary,
                            modifier = Modifier.padding(
                                horizontal = 10.dp, vertical = 8.dp
                            )
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = MuseColors.YellowBg,
                    border = BorderStroke(1.5.dp, MuseColors.Ink),
                    modifier = Modifier.clickable {
                        clipboardManager.setText(AnnotatedString(diagnosticsText))
                    }
                ) {
                    Text(
                        text = "Salin diagnostik",
                        style = MaterialTheme.typography.labelMedium,
                        color = MuseColors.Ink,
                        modifier = Modifier.padding(
                            horizontal = 12.dp, vertical = 6.dp
                        )
                    )
                }
            }

            Text(
                text = "JADWAL TUGAS TERKIRIM",
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.5.sp, fontSize = 10.sp),
                color = MuseColors.TextMuted
            )

            if (accountsWithTasks.isEmpty()) {
                Text(
                    text = when {
                        approvalSummary.knownCount == 0 ->
                            "Jadwal tugas belum terbaca karena panel status akun belum terbaca."
                        approvalSummary.knownCount < accounts.size ->
                            "Belum ada tugas terjadwal terdeteksi dari " +
                                "${approvalSummary.knownCount}/${accounts.size} akun yang panelnya terbaca."
                        else ->
                            "Belum ada tugas terjadwal terdeteksi dari akun Muse."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MuseColors.TextSecondary
                )
            } else {
                accountsWithTasks.forEach { account ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MuseColors.CanvasBg.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(account.accentColor)
                                )
                                Text(
                                    text = account.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MuseColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(shape = CircleShape, color = MuseColors.TealBg, border = BorderStroke(1.5.dp, MuseColors.Ink)) {
                                    Text(
                                        text = "${account.scheduledTasks.size}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                        color = MuseColors.TealInk,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            account.scheduledTasks.forEach { task ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(MuseColors.TextMuted)
                                    )
                                    Text(
                                        text = task,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                        color = MuseColors.TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountQuotaSummaryCard(
    accounts: List<MuseAccount>
) {
    // Tick menit agar penanda kuota basi muncul saat reset terlewati.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val syncedAccounts = remember(accounts) { accounts.filter { it.usageQuota != null } }

    MuseCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = MuseColors.SurfaceWhite,
        borderColor = MuseColors.Ink,
        borderWidth = 2.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "KUOTA TOKEN MUSE.AI",
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.6.sp),
                        color = MuseColors.TealInk
                    )
                    Text(
                        text = "Weekly & Additional Tokens",
                        style = MaterialTheme.typography.titleMedium,
                        color = MuseColors.Ink
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MuseColors.TealBg
                ) {
                    Text(
                        text = "${syncedAccounts.size}/${accounts.size} sync",
                        style = MaterialTheme.typography.labelMedium,
                        color = MuseColors.TealInk,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (syncedAccounts.isEmpty()) {
                Text(
                    text = "Belum ada kuota tersinkron. Buka akun yang sudah login di muse.ai — kuota Weekly & Additional tokens akan terbaca otomatis di latar belakang.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MuseColors.TextSecondary
                )
            } else {
                syncedAccounts.forEach { account ->
                    val quota = account.usageQuota ?: return@forEach
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MuseColors.CanvasBg.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = account.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MuseColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = quota.planName.ifEmpty { "Muse" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MuseColors.TealInk
                                )
                            }
                            val quotaStale = QuotaLogic.isStale(
                                quota.weeklyResetAtEpochMs,
                                quota.syncedAtEpochMs,
                                nowMs
                            )
                            val weeklySummary = if (quotaStale) {
                                "Weekly: perlu sync ulang (data lama)"
                            } else {
                                quota.weeklyUsedPercent?.let { pct ->
                                    val reset = if (quota.weeklyResetText.isNotEmpty()) " (reset ${quota.weeklyResetText})" else ""
                                    "Weekly: $pct% used$reset"
                                } ?: "Weekly: -"
                            }
                            val extraSummary = if (quotaStale) {
                                "Extra: perlu sync ulang"
                            } else {
                                buildString {
                                    append("Extra: ")
                                    if (quota.additionalUsedPercent != null) {
                                        append("${quota.additionalUsedPercent}% used")
                                    } else {
                                        append("-")
                                    }
                                    if (quota.additionalLeftText.isNotEmpty()) {
                                        append(" • ${quota.additionalLeftText}")
                                    }
                                }
                            }
                            Text(
                                text = "$weeklySummary  |  $extraSummary",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = MuseColors.TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
