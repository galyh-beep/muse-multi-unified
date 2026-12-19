package com.museai.container.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.museai.container.BroadcastLogic

/**
 * Broadcast (v2.5.0): satu pesan ke akun pilihan, dengan pratinjau
 * + konfirmasi eksplisit, progres per akun, dan laporan hasil.
 * Akun warm diproses dulu, cold belakangan dibuka sementara
 * satu per satu di belakang layar lalu ditutup lagi (vc31).
 * Akun gagal/dilewati bisa dikirim ulang dari laporan dengan
 * pesan yang sama; akun terkirim tidak bisa, mencegah dobel.
 * Isi pesan hanya di memori layar ini, tidak dilog/dipersist.
 */
@Composable
fun BroadcastScreen(
    accounts: List<MuseAccount>,
    warmAccountIds: Set<String>,
    cookieAccountIds: Set<String>,
    isSending: Boolean,
    results: List<BroadcastLogic.Result>,
    currentAccountId: String? = null,
    currentStage: BroadcastLogic.Stage = BroadcastLogic.Stage.SENDING,
    totalTargets: Int = 0,
    runDone: Int = 0,
    isRetryRun: Boolean = false,
    onBack: () -> Unit,
    onSend: (message: String, targetIds: List<String>) -> Unit,
    onRetry: (message: String, targetIds: List<String>) -> Unit =
        { _, _ -> },
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var message by remember { mutableStateOf("") }
    // Pesan putaran terakhir yang benar-benar dikirim; kirim
    // ulang memakai ini persis, bukan teks yang mungkin sudah
    // diedit sesudahnya. Hanya di memori layar.
    var lastSentMessage by remember { mutableStateOf("") }
    var retryTargets by remember {
        mutableStateOf<List<MuseAccount>?>(null)
    }
    // Semua akun terpilih default: akun cold kini ikut dikirim
    // (dibuka sementara berurutan), bukan dilewati.
    var selectedIds by remember {
        mutableStateOf(accounts.map { it.id }.toSet())
    }
    var showConfirm by remember { mutableStateOf(false) }
    val canSend = BroadcastLogic.canBroadcast(message, selectedIds) &&
        !isSending
    val summary = BroadcastLogic.summarize(results)
    val resultById = results.associateBy { it.accountId }
    val currentAccount = accounts.firstOrNull { it.id == currentAccountId }
    val retryableIds = BroadcastLogic.retryableIds(results)
    val canRetry = !isSending && lastSentMessage.isNotBlank()

    MonitorCanvasBackground(modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "broadcast_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = onBack,
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(2.dp, MuseColors.Ink),
                        modifier = Modifier.hardShadow(cornerRadius = 24.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector =
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Kembali ke dashboard",
                                tint = MuseColors.Ink,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Broadcast",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MuseColors.Ink
                        )
                        Text(
                            text = "Satu pesan ke akun pilihan, satu per satu",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MuseColors.Yellow)
                            .border(
                                2.dp, MuseColors.Ink,
                                RoundedCornerShape(14.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Campaign,
                            contentDescription = null,
                            tint = MuseColors.OnAccent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            item(key = "broadcast_message") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MuseColors.SurfaceWhite,
                    border = BorderStroke(2.dp, MuseColors.Ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .hardShadow(cornerRadius = 20.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Pesan",
                            style = MaterialTheme.typography.labelLarge,
                            color = MuseColors.Ink
                        )
                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it },
                            enabled = !isSending,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = {
                                Text("Tulis pesan untuk semua tujuan…")
                            },
                            minLines = 3,
                            maxLines = 6,
                            shape = RoundedCornerShape(14.dp),
                            colors = museOutlinedTextFieldColors()
                        )
                        Text(
                            text = "Akun warm dikirim dulu, lalu akun " +
                                "cold dibuka sementara satu per satu " +
                                "di belakang layar lalu ditutup lagi. " +
                                "Akun dengan draft di composer " +
                                "dilewati, draft tidak ditimpa. Akun " +
                                "gagal/dilewati bisa dikirim ulang " +
                                "dari laporan.",
                            style = MaterialTheme.typography.bodySmall
                                .copy(fontSize = 11.sp),
                            color = MuseColors.TextMuted
                        )
                    }
                }
            }

            item(key = "broadcast_targets_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Tujuan (${selectedIds.size}/${accounts.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MuseColors.Ink
                    )
                    Row {
                        TextButton(
                            onClick = {
                                selectedIds = accounts.map { it.id }.toSet()
                            },
                            enabled = !isSending
                        ) {
                            Text(
                                "Pilih semua",
                                color = MuseColors.TealDeep,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        TextButton(
                            onClick = { selectedIds = emptySet() },
                            enabled = !isSending
                        ) {
                            Text(
                                "Bersihkan",
                                color = MuseColors.TextSecondary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            items(accounts, key = { it.id }) { account ->
                val selected = account.id in selectedIds
                val result = resultById[account.id]
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MuseColors.SurfaceWhite,
                    border = BorderStroke(2.dp, MuseColors.Ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isSending) {
                            selectedIds = if (selected) {
                                selectedIds - account.id
                            } else {
                                selectedIds + account.id
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(
                            checked = selected,
                            onCheckedChange = { checked ->
                                selectedIds = if (checked) {
                                    selectedIds + account.id
                                } else {
                                    selectedIds - account.id
                                }
                            },
                            enabled = !isSending,
                            colors = CheckboxDefaults.colors(
                                checkedColor = MuseColors.Blue,
                                checkmarkColor = Color.White,
                                uncheckedColor = MuseColors.Ink
                            )
                        )
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(account.accentColor)
                                .border(1.5.dp, MuseColors.Ink, CircleShape)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = account.detectedName
                                    ?.takeIf { it.isNotBlank() }
                                    ?: account.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MuseColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(
                                        if (account.id in warmAccountIds) {
                                            "Warm"
                                        } else {
                                            "Cold (dibuka sementara)"
                                        }
                                    )
                                    append(" · ")
                                    append(
                                        if (account.id in cookieAccountIds) {
                                            "Login tersimpan"
                                        } else {
                                            "Belum login"
                                        }
                                    )
                                    if (account.pinned) append(" · Pin")
                                },
                                style = MaterialTheme.typography.bodySmall
                                    .copy(fontSize = 11.sp),
                                color = MuseColors.TextMuted,
                                maxLines = 1
                            )
                            if (canRetry && result != null &&
                                BroadcastLogic.canRetry(result)
                            ) {
                                TextButton(
                                    onClick = {
                                        retryTargets = listOf(account)
                                    },
                                    contentPadding = PaddingValues(
                                        horizontal = 4.dp, vertical = 0.dp
                                    )
                                ) {
                                    Text(
                                        "Kirim ulang",
                                        color = MuseColors.TealDeep,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography
                                            .labelMedium
                                            .copy(fontSize = 11.sp)
                                    )
                                }
                            }
                        }
                        if (isSending && account.id == currentAccountId) {
                            Surface(
                                shape = CircleShape,
                                color = MuseColors.Yellow,
                                border = BorderStroke(1.5.dp, MuseColors.Ink)
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        horizontal = 8.dp, vertical = 3.dp
                                    ),
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                    horizontalArrangement =
                                        Arrangement.spacedBy(4.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(11.dp),
                                        color = MuseColors.OnAccent,
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        text = when (currentStage) {
                                            BroadcastLogic.Stage.OPENING ->
                                                "Membuka…"
                                            BroadcastLogic.Stage.LOADING ->
                                                "Memuat…"
                                            BroadcastLogic.Stage.SENDING ->
                                                "Mengirim…"
                                            BroadcastLogic.Stage.VERIFYING ->
                                                "Memverifikasi…"
                                        },
                                        style = MaterialTheme.typography
                                            .labelMedium.copy(fontSize = 10.sp),
                                        color = MuseColors.OnAccent,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (result != null &&
                            !(isSending && account.id == currentAccountId)
                        ) {
                            val (chipColor, icon) = when (result.status) {
                                BroadcastLogic.Status.SENT ->
                                    MuseColors.Teal to Icons.Rounded.Check
                                BroadcastLogic.Status.FAILED ->
                                    MuseColors.Orange to Icons.Rounded.Close
                                BroadcastLogic.Status.SKIPPED ->
                                    MuseColors.Yellow to Icons.Rounded.Close
                            }
                            Surface(
                                shape = CircleShape,
                                color = chipColor,
                                border = BorderStroke(1.5.dp, MuseColors.Ink)
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        horizontal = 8.dp, vertical = 3.dp
                                    ),
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                    horizontalArrangement =
                                        Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (result.status ==
                                            BroadcastLogic.Status.SKIPPED
                                        ) {
                                            MuseColors.OnAccent
                                        } else {
                                            Color.White
                                        },
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = BroadcastLogic
                                            .statusLabel(result),
                                        style = MaterialTheme.typography
                                            .labelMedium.copy(fontSize = 10.sp),
                                        color = if (result.status ==
                                            BroadcastLogic.Status.SKIPPED
                                        ) {
                                            MuseColors.OnAccent
                                        } else {
                                            Color.White
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isSending || results.isNotEmpty()) {
                item(key = "broadcast_progress") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MuseColors.YellowBg,
                        border = BorderStroke(2.dp, MuseColors.Ink),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isSending) {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MuseColors.Ink,
                                        strokeWidth = 2.5.dp
                                    )
                                    Text(
                                        text = (if (isRetryRun) {
                                            "Kirim ulang: "
                                        } else {
                                            ""
                                        }) + BroadcastLogic.stageLabel(
                                            currentStage,
                                            currentAccount?.detectedName
                                                ?.takeIf { it.isNotBlank() }
                                                ?: currentAccount?.label
                                                ?: ""
                                        ) + " • " + BroadcastLogic
                                            .phaseLabel(
                                                currentAccountId in
                                                    warmAccountIds
                                            ),
                                        style = MaterialTheme.typography
                                            .labelLarge,
                                        color = MuseColors.Ink
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = {
                                        if (totalTargets > 0) {
                                            runDone.toFloat() /
                                                totalTargets.toFloat()
                                        } else {
                                            0f
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MuseColors.Blue,
                                    trackColor = MuseColors.SurfaceWhite
                                )
                                Text(
                                    text = BroadcastLogic.runProgressText(
                                        runDone, totalTargets, results
                                    ) + ". Warm dulu, lalu cold, " +
                                        "berurutan satu per satu; " +
                                        "Batal/Kembali selalu berfungsi.",
                                    style = MaterialTheme.typography.bodySmall
                                        .copy(fontSize = 11.sp),
                                    color = MuseColors.TextSecondary
                                )
                            } else {
                                Text(
                                    text = "Selesai: ${summary.sent} terkirim, " +
                                        "${summary.failed} gagal, " +
                                        "${summary.skipped} dilewati",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MuseColors.Ink
                                )
                                if (canRetry && retryableIds.size > 1) {
                                    Surface(
                                        onClick = {
                                            retryTargets = accounts
                                                .filter {
                                                    it.id in retryableIds
                                                }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MuseColors.Blue,
                                        border = BorderStroke(
                                            2.dp, MuseColors.Ink
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(44.dp),
                                            contentAlignment =
                                                Alignment.Center
                                        ) {
                                            Text(
                                                text = "Kirim ulang yang " +
                                                    "gagal " +
                                                    "(${retryableIds.size})",
                                                style = MaterialTheme
                                                    .typography.labelLarge,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "broadcast_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isSending) {
                        Surface(
                            onClick = onCancel,
                            shape = RoundedCornerShape(14.dp),
                            color = MuseColors.Orange,
                            border = BorderStroke(2.dp, MuseColors.Ink),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Batalkan",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                        }
                    } else {
                        Surface(
                            onClick = { if (canSend) showConfirm = true },
                            shape = RoundedCornerShape(14.dp),
                            color = if (canSend) {
                                MuseColors.Blue
                            } else {
                                MuseColors.SurfaceSand
                            },
                            border = BorderStroke(2.dp, MuseColors.Ink),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Campaign,
                                    contentDescription = null,
                                    tint = if (canSend) {
                                        Color.White
                                    } else {
                                        MuseColors.TextMuted
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Pratinjau & Kirim",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (canSend) {
                                        Color.White
                                    } else {
                                        MuseColors.TextMuted
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConfirm) {
        val targets = accounts.filter { it.id in selectedIds }
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            containerColor = MuseColors.DialogSurface,
            title = { Text("Kirim broadcast?", color = MuseColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Pesan:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MuseColors.Ink
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.SurfaceSand,
                        border = BorderStroke(1.5.dp, MuseColors.Ink),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MuseColors.Ink,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Text(
                        text = "Tujuan (${targets.size}): " +
                            targets.joinToString(", ") {
                                it.detectedName?.takeIf { n ->
                                    n.isNotBlank()
                                } ?: it.label
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.TextSecondary
                    )
                    Text(
                        text = "Dikirim berurutan satu per satu, akun " +
                            "warm dulu lalu cold dibuka sementara " +
                            "di belakang layar dan ditutup lagi; " +
                            "akun berdraft dilewati dan dilaporkan.",
                        style = MaterialTheme.typography.bodySmall
                            .copy(fontSize = 11.sp),
                        color = MuseColors.TextMuted
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        lastSentMessage = message
                        onSend(message, targets.map { it.id })
                    }
                ) {
                    Text(
                        "Kirim sekarang",
                        color = MuseColors.Blue,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text("Batal", color = MuseColors.TextSecondary)
                }
            }
        )
    }

    retryTargets?.let { targets ->
        AlertDialog(
            onDismissRequest = { retryTargets = null },
            containerColor = MuseColors.DialogSurface,
            title = { Text("Kirim ulang?", color = MuseColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Pesan yang sama:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MuseColors.Ink
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.SurfaceSand,
                        border = BorderStroke(1.5.dp, MuseColors.Ink),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = lastSentMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MuseColors.Ink,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Text(
                        text = "Tujuan (${targets.size}): " +
                            targets.joinToString(", ") {
                                it.detectedName?.takeIf { n ->
                                    n.isNotBlank()
                                } ?: it.label
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.TextSecondary
                    )
                    Text(
                        text = "Hanya akun gagal/dilewati; akun yang " +
                            "sudah terkirim tidak dikirim ulang. " +
                            "Warm dulu, lalu cold. Akun yang masih " +
                            "berdraft tetap dilewati, draft tidak " +
                            "ditimpa.",
                        style = MaterialTheme.typography.bodySmall
                            .copy(fontSize = 11.sp),
                        color = MuseColors.TextMuted
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ids = targets.map { it.id }
                        retryTargets = null
                        onRetry(lastSentMessage, ids)
                    }
                ) {
                    Text(
                        "Kirim ulang sekarang",
                        color = MuseColors.Blue,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { retryTargets = null }) {
                    Text("Batal", color = MuseColors.TextSecondary)
                }
            }
        )
    }
}
