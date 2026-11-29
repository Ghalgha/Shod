package com.shod.client.ui.screens

import com.shod.client.ui.components.appSectionCardColor
import com.shod.client.ui.components.appSectionCardBorderColor
import com.shod.client.ui.components.metalPanelBase
import com.shod.client.ui.components.metalProtrusion

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import com.shod.client.settings.model.ImportedConnectionSettings
import com.shod.client.SettingsStore
import com.shod.client.TunnelManager
import com.shod.client.vpn.workers.WorkerCountPolicy
import com.shod.client.settings.model.defaultProfileName
import com.shod.client.links.parseShodLink
import com.shod.client.ui.design.ShodShapes
import com.shod.client.ui.design.ShodSizes
import com.shod.client.ui.components.LocalHeaderActions
import kotlinx.coroutines.launch


@Composable
private fun WorkerProfileButton(
    title: String,
    value: String,
    selected: Boolean,
    onClick: () -> Unit,
    onInfoClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.weight(1f).heightIn(min = 54.dp),
            shape = ShodShapes.Control,
            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            ),
            border = BorderStroke(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(value, style = MaterialTheme.typography.bodySmall, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = onInfoClick, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                contentDescription = "Информация: $title",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun HomeScreen(
    settingsStore: SettingsStore,
    activeProfile: Int,
    connected: Boolean,
    connecting: Boolean,
    stopping: Boolean = false,
    autoPausedForWifi: Boolean = false,
    onToggleConnection: () -> Unit,
    onOpenCredentials: () -> Unit,
    onOpenDeploy: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val headerActions = LocalHeaderActions.current
    val activeWorkers by TunnelManager.activeWorkers.collectAsState()
    val vpnReady by TunnelManager.vpnReady.collectAsState()
    val statsText by TunnelManager.stats.collectAsState()
    val dnsProfile by TunnelManager.dnsProfile.collectAsState()
    val userFacingError by TunnelManager.userFacingError.collectAsState()
    val ownerMode by settingsStore.uiOwnerMode.collectAsState(initial = false)
    val occupiedProfiles by settingsStore.occupiedProfiles.collectAsState(initial = emptySet())
    val profileNames by settingsStore.profileNames.collectAsState(initial = emptyMap())
    val workersPerHash by settingsStore.workersPerHash.collectAsState(initial = 18)
    val workerProfileMode by settingsStore.workerProfileMode.collectAsState(initial = "custom")
    val workersMaximum by settingsStore.workersMaximum.collectAsState(initial = 70)
    val scope = rememberCoroutineScope()
    var showServerDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showBuyDialog by remember { mutableStateOf(false) }
    var linkText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var showWorkerDialog by remember { mutableStateOf(false) }
    var workerProfileInfoMode by remember { mutableStateOf<String?>(null) }
    var showCustomWorkers by remember { mutableStateOf(false) }
    var customWorkers by remember { mutableStateOf(workersPerHash.toFloat()) }

    val activeServerName = profileNames[activeProfile]
        ?.takeIf { it.isNotBlank() }
        ?: if (activeProfile in occupiedProfiles) defaultProfileName(activeProfile) else "Сервер не выбран"
    val connectionLabel = when {
        stopping -> "ОСТАНОВКА"
        connecting -> "УСТАНОВЛЕНИЕ СВЯЗИ"
        connected -> "ЗАЩИЩЁННОЕ СОЕДИНЕНИЕ АКТИВНО"
        autoPausedForWifi -> "ОЖИДАНИЕ СЕТИ"
        else -> "СОЕДИНЕНИЕ ОТКЛЮЧЕНО"
    }
    val connectionHint = when {
        stopping -> "Завершаем работу туннеля"
        connecting -> "Устанавливаем защищённый канал"
        connected -> "Ваш трафик проходит через Shod"
        autoPausedForWifi -> "Подключение возобновится при доступе к Wi-Fi"
        else -> "Нажмите на центральный модуль, чтобы подключиться"
    }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color(0xFF070C0D))
            drawCircle(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF2C8C7B).copy(alpha = 0.22f), Color(0xFF163B36).copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(size.width * 0.52f, size.height * 0.34f),
                    radius = size.maxDimension * 0.82f,
                ),
                radius = size.maxDimension * 0.82f,
                center = Offset(size.width * 0.52f, size.height * 0.34f),
            )
            val grid = Color(0xFF47766D).copy(alpha = 0.10f)
            for (i in 1..5) {
                val y = size.height * i / 6f
                drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            drawLine(Color(0xFF6BC9B2).copy(alpha = 0.22f), Offset(size.width * 0.06f, 0f), Offset(size.width * 0.06f, size.height), 1.dp.toPx())
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(modifier = Modifier.widthIn(max = 540.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        Canvas(Modifier.size(42.dp)) {
                            val c = Color(0xFF9DE6D5)
                            val w = 5.dp.toPx()
                            drawLine(c, Offset(size.width * .16f, size.height * .27f), Offset(size.width * .67f, size.height * .27f), w, StrokeCap.Square)
                            drawLine(c, Offset(size.width * .16f, size.height * .27f), Offset(size.width * .16f, size.height * .53f), w, StrokeCap.Square)
                            drawLine(c, Offset(size.width * .16f, size.height * .53f), Offset(size.width * .43f, size.height * .53f), w, StrokeCap.Square)
                            drawLine(c, Offset(size.width * .43f, size.height * .53f), Offset(size.width * .43f, size.height * .76f), w, StrokeCap.Square)
                            drawLine(c, Offset(size.width * .43f, size.height * .76f), Offset(size.width * .86f, size.height * .76f), w, StrokeCap.Square)
                            drawLine(c, Offset(size.width * .86f, size.height * .76f), Offset(size.width * .86f, size.height * .48f), w, StrokeCap.Square)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                            Text("SHOD", color = Color(0xFFF0F7F4), fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                            Text("СВОБОДА В СЕТИ", color = Color(0xFF80B8AA), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        }
                    }
                    headerActions?.let { Row(content = it) }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("СОСТОЯНИЕ СИСТЕМЫ", color = Color(0xFF83A99F), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Row(
                        modifier = Modifier.background(Color(0xFF172A26), RoundedCornerShape(50)).border(1.dp, Color(0xFF4D8778), RoundedCornerShape(50)).padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.size(6.dp).background(if (connected) Color(0xFF76E6BC) else Color(0xFFD8A66C), RoundedCornerShape(50)))
                        Text(
                            when { stopping -> "ОСТАНОВКА"; connecting -> "СВЯЗЬ"; connected -> "ЗАЩИЩЕНО"; autoPausedForWifi -> "ОЖИДАНИЕ"; else -> "ОТКЛЮЧЕНО" },
                            color = Color(0xFFD3E8E0), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                        )
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 390.dp).background(
                        Brush.linearGradient(listOf(Color(0xFF1A302D), Color(0xFF101B1B), Color(0xFF0B1213))),
                        RoundedCornerShape(30.dp),
                    ).border(1.dp, Color(0xFF416D63), RoundedCornerShape(30.dp)),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val accent = Color(0xFF69CDB4)
                        drawLine(accent.copy(alpha = .38f), Offset(size.width * .08f, size.height * .16f), Offset(size.width * .92f, size.height * .16f), 1.dp.toPx())
                        drawLine(accent.copy(alpha = .22f), Offset(size.width * .08f, size.height * .84f), Offset(size.width * .92f, size.height * .84f), 1.dp.toPx())
                        drawCircle(accent.copy(alpha = .07f), size.minDimension * .43f, Offset(size.width * .50f, size.height * .51f))
                        drawCircle(accent.copy(alpha = .12f), size.minDimension * .35f, Offset(size.width * .50f, size.height * .51f), style = Stroke(1.dp.toPx()))
                        val cut = Path().apply {
                            moveTo(size.width * .72f, 0f)
                            lineTo(size.width, 0f)
                            lineTo(size.width, size.height * .24f)
                            lineTo(size.width * .86f, size.height * .24f)
                            close()
                        }
                        drawPath(cut, Color(0xFF37675C).copy(alpha = .32f))
                        drawLine(accent.copy(alpha = .5f), Offset(size.width * .08f, size.height * .10f), Offset(size.width * .22f, size.height * .10f), 2.dp.toPx())
                    }
                    Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("ЗАЩИЩЁННЫЙ КАНАЛ", color = Color(0xFF8BB9AC), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                                Text(
                                    when { stopping -> "Отключение"; connecting -> "Соединяем"; connected -> "Вы в сети"; autoPausedForWifi -> "Нет Wi-Fi"; else -> "Готов к запуску" },
                                    color = Color(0xFFF2F8F5), fontSize = 23.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                            Text("01", color = Color(0xFF65988B), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        }

                        Box(
                            modifier = Modifier.size(190.dp).clickable(enabled = !connecting && !stopping, role = Role.Button, onClick = onToggleConnection),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val radius = size.minDimension * .46f
                                val glow = if (connected) Color(0xFF75E2C2) else Color(0xFF69CDB4)
                                drawCircle(glow.copy(alpha = .07f), radius, center)
                                drawCircle(Color(0xFF07100F), radius * .84f, center)
                                drawCircle(Color(0xFF557F74).copy(alpha = .7f), radius * .84f, center, style = Stroke(1.2.dp.toPx()))
                                drawCircle(Color(0xFF29443E), radius * .72f, center, style = Stroke(8.dp.toPx()))
                                drawArc(glow, -220f, if (connected) 310f else 250f, false, Offset(center.x - radius * .72f, center.y - radius * .72f), androidx.compose.ui.geometry.Size(radius * 1.44f, radius * 1.44f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                                drawCircle(Color(0xFF0D1917), radius * .59f, center)
                                drawCircle(glow.copy(alpha = .32f), radius * .59f, center, style = Stroke(1.dp.toPx()))
                                drawLine(glow, Offset(center.x, center.y - radius * .25f), Offset(center.x, center.y + radius * .02f), 4.dp.toPx(), StrokeCap.Round)
                                drawArc(glow, 135f, 270f, false, Offset(center.x - radius * .19f, center.y - radius * .19f), androidx.compose.ui.geometry.Size(radius * .38f, radius * .38f), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                            }
                            Text(if (connecting || stopping) "…" else if (connected) "STOP" else "START", color = Color(0xFFE0F8EF), fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        }

                        Text(
                            when { stopping -> "Завершаем работу туннеля"; connecting -> "Устанавливаем защищённый канал"; connected -> "Трафик проходит через Shod"; autoPausedForWifi -> "Возобновим подключение при доступе к Wi-Fi"; else -> "Коснитесь центра, чтобы подключиться" },
                            color = Color(0xFFA8C9BF), fontSize = 11.sp, lineHeight = 16.sp,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF142420), RoundedCornerShape(17.dp))
                        .border(1.dp, Color(0xFF3B655A), RoundedCornerShape(17.dp))
                        .clickable(role = Role.Button) { showServerDialog = true }
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("⌖", color = Color(0xFF9DE6D5), fontSize = 24.sp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("УЗЕЛ ПОДКЛЮЧЕНИЯ", color = Color(0xFF82A99D), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                        Text(activeServerName, color = Color(0xFFF0F7F4), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("СМЕНИТЬ  ↗", color = Color(0xFF8FDFC9), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .7.sp)
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("ПОТОК ДАННЫХ", color = Color(0xFF9BC8BA), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                        Text("LIVE / TRAFFIC", color = Color(0xFF63877C), fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                    Text(statsText, color = Color(0xFFE6F3ED), fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
                    Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                        val lineColor = Color(0xFF31574D)
                        drawLine(lineColor, Offset(0f, size.height * .55f), Offset(size.width, size.height * .55f), 1.dp.toPx())
                        val points = listOf(.02f, .17f, .23f, .37f, .42f, .55f, .62f, .76f, .82f, .98f)
                        val heights = listOf(.55f, .35f, .72f, .48f, .82f, .30f, .62f, .42f, .70f, .50f)
                        for (i in 0 until points.lastIndex) {
                            drawLine(Color(0xFF69CDB4).copy(alpha = if (connected) .85f else .25f), Offset(size.width * points[i], size.height * heights[i]), Offset(size.width * points[i + 1], size.height * heights[i + 1]), 2.dp.toPx(), StrokeCap.Round)
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(
                        Modifier.weight(1f).background(Color(0xFF142420), RoundedCornerShape(18.dp)).border(1.dp, Color(0xFF3B655A), RoundedCornerShape(18.dp))
                            .clickable(role = Role.Button, onClick = onOpenCredentials).padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("A / ДОСТУП", color = Color(0xFF79B9A7), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Text("Хеши и авторизация", color = Color(0xFFF0F7F4), fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 18.sp)
                        Text("Управление ключами  ↗", color = Color(0xFF9BCDBF), fontSize = 10.sp)
                    }
                    Column(
                        Modifier.weight(1f).background(Color(0xFF142420), RoundedCornerShape(18.dp)).border(1.dp, Color(0xFF3B655A), RoundedCornerShape(18.dp))
                            .clickable(role = Role.Button) { showWorkerDialog = true }.padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("B / РЕСУРСЫ", color = Color(0xFF79B9A7), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Text("Мощность", color = Color(0xFFF0F7F4), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("$workersPerHash потоков  ↗", color = Color(0xFF9BCDBF), fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showServerDialog) {
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            title = { Text("Выбор сервера") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (occupiedProfiles.isEmpty()) {
                        Text(
                            "Добавленных серверов пока нет",
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        occupiedProfiles.sorted().forEach { profile ->
                            val name = profileNames[profile]?.takeIf { it.isNotBlank() } ?: defaultProfileName(profile)
                            TextButton(
                                onClick = {
                                    scope.launch { settingsStore.saveActiveProfile(profile) }
                                    showServerDialog = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    if (profile == activeProfile) "$name · выбран" else name,
                                    modifier = Modifier.fillMaxWidth(),
                                    color = if (profile == activeProfile) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (profile == activeProfile) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                    if (ownerMode) {
                        OutlinedButton(
                            onClick = { showServerDialog = false; onOpenDeploy() },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Деплой", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    TextButton(
                        onClick = {
                            showServerDialog = false
                            linkText = ""
                            errorText = null
                            showAddDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Добавить сервер")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showServerDialog = false }) { Text("Закрыть") }
            },
        )
    }

    if (showWorkerDialog) {
        Dialog(
            onDismissRequest = { showWorkerDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.92f),
                shape = ShodShapes.Dialog,
                color = MaterialTheme.colorScheme.background,
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { showWorkerDialog = false }, modifier = Modifier.size(48.dp)) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", modifier = Modifier.size(24.dp))
                        }
                        Text("Мощность", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        WorkerProfileButton(
                            title = "Энергосбережение",
                            value = "${WorkerCountPolicy.normalize(10, workersMaximum)} воркеров",
                            selected = workerProfileMode == "economy",
                            onClick = { scope.launch { settingsStore.saveWorkerProfileMode("economy") }; showWorkerDialog = false },
                            onInfoClick = { workerProfileInfoMode = "economy" },
                        )
                        WorkerProfileButton(
                            title = "Сбалансированный",
                            value = "${WorkerCountPolicy.normalize(20, workersMaximum)} воркеров",
                            selected = workerProfileMode == "balanced",
                            onClick = { scope.launch { settingsStore.saveWorkerProfileMode("balanced") }; showWorkerDialog = false },
                            onInfoClick = { workerProfileInfoMode = "balanced" },
                        )
                        WorkerProfileButton(
                            title = "Максимальный",
                            value = "${WorkerCountPolicy.normalize(workersMaximum, workersMaximum)} воркеров",
                            selected = workerProfileMode == "maximum",
                            onClick = { scope.launch { settingsStore.saveWorkerProfileMode("maximum") }; showWorkerDialog = false },
                            onInfoClick = { workerProfileInfoMode = "maximum" },
                        )
                        OutlinedButton(
                            onClick = { customWorkers = workersPerHash.toFloat(); showWorkerDialog = false; showCustomWorkers = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                            shape = ShodShapes.Control,
                        ) {
                            Text("Выбрать вручную", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
    workerProfileInfoMode?.let { mode ->
        val (title, description) = when (mode) {
            "economy" -> "Энергосбережение" to "Минимально необходимое количество ресурсов для повседневной работы. Приоритет — экономия энергии, а не максимальная скорость."
            "balanced" -> "Сбалансированный" to "Оптимальное сочетание скорости и экономичности для большинства повседневных задач."
            else -> "Максимальный" to "Приоритет пропускной способности соединения. Использует больше ресурсов ради максимально возможной скорости передачи данных."
        }
        AlertDialog(
            onDismissRequest = { workerProfileInfoMode = null },
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .border(BorderStroke(1.dp, appSectionCardBorderColor()), ShodShapes.Dialog),
            shape = ShodShapes.Dialog,
            containerColor = appSectionCardColor(),
            title = {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = { workerProfileInfoMode = null },
                    modifier = Modifier.fillMaxWidth().height(ShodSizes.ControlHeight),
                    shape = ShodShapes.Pill,
                    colors = ButtonDefaults.buttonColors(
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(
                        "Понятно",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            tonalElevation = 0.dp,
        )
    }

    if (showCustomWorkers) {
        Dialog(
            onDismissRequest = { showCustomWorkers = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.92f),
                shape = ShodShapes.Dialog,
                color = MaterialTheme.colorScheme.background,
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { showCustomWorkers = false; showWorkerDialog = true }, modifier = Modifier.size(48.dp)) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", modifier = Modifier.size(24.dp))
                        }
                        Text("Количество воркеров", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Slider(value = customWorkers.coerceIn(10f, workersMaximum.toFloat()), onValueChange = { customWorkers = it }, valueRange = 10f..workersMaximum.toFloat().coerceAtLeast(10f))
                        Text("Допустимый максимум для выбранного сервера: $workersMaximum", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { scope.launch { settingsStore.saveWorkersPerHash(WorkerCountPolicy.normalize(customWorkers.toInt(), workersMaximum)) }; showCustomWorkers = false },
                            modifier = Modifier.fillMaxWidth(),
                            shape = ShodShapes.Control,
                        ) { Text("Сохранить") }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Добавить сервер") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoxWithConstraints {
                        if (maxWidth < 340.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(linkText, { linkText = it; errorText = null }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Ссылка Shod") }, placeholder = { Text("shod://…") })
                                TextButton(onClick = { scope.launch { importServerLink(settingsStore, linkText, { errorText = it }, { showAddDialog = false }) } }, enabled = linkText.isNotBlank(), modifier = Modifier.align(Alignment.End)) { Text("ОК") }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(linkText, { linkText = it; errorText = null }, modifier = Modifier.weight(1f).widthIn(min = 0.dp), singleLine = true, label = { Text("Ссылка Shod") }, placeholder = { Text("shod://…") })
                                TextButton(onClick = { scope.launch { importServerLink(settingsStore, linkText, { errorText = it }, { showAddDialog = false }) } }, enabled = linkText.isNotBlank()) { Text("ОК") }
                            }
                        }
                    }
                    errorText?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { showBuyDialog = true }, modifier = Modifier.align(Alignment.Start)) { Text("Купить сервер") }
                }
            },
            confirmButton = { TextButton(onClick = { showAddDialog = false }) { Text("Закрыть") } },
        )
    }

    if (showBuyDialog) {
        AlertDialog(
            onDismissRequest = { showBuyDialog = false },
            title = { Text("Покупка сервера") },
            text = { Text("Покупка серверов пока недоступна.") },
            confirmButton = { TextButton(onClick = { showBuyDialog = false }) { Text("Понятно") } },
        )
    }

    userFacingError?.let { message ->
        AlertDialog(
            onDismissRequest = TunnelManager::dismissUserFacingError,
            title = { Text("Не удалось подключиться") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = TunnelManager::dismissUserFacingError) { Text("Понятно") }
            },
        )
    }
}

@Composable
private fun HeroConnectionControl(
    active: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val accent = if (active) Color(0xFF8FE0CF) else Color(0xFF63B8AC)
    Box(
        modifier = Modifier.size(194.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.45f
            drawCircle(Color(0xFF030809).copy(alpha = 0.72f), radius * 1.02f, center)
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFF345A58).copy(alpha = 0.42f), Color(0xFF101B1D), Color(0xFF070D0F)),
                    center,
                    radius,
                ),
                radius * 0.94f,
                center,
            )
            drawCircle(Color(0xFF829C97).copy(alpha = 0.48f), radius * 0.91f, center, style = Stroke(1.2.dp.toPx()))
            drawCircle(Color(0xFF263B3B), radius * 0.79f, center, style = Stroke(7.dp.toPx()))
            drawCircle(accent.copy(alpha = 0.18f), radius * 0.79f, center, style = Stroke(2.2.dp.toPx()))
            drawArc(
                color = accent,
                startAngle = -218f,
                sweepAngle = if (active) 300f else 238f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.79f, center.y - radius * 0.79f),
                size = androidx.compose.ui.geometry.Size(radius * 1.58f, radius * 1.58f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
            )
            drawCircle(Color(0xFF0B1315), radius * 0.65f, center)
            drawCircle(Color(0xFF5C7772).copy(alpha = 0.62f), radius * 0.65f, center, style = Stroke(1.dp.toPx()))
            drawCircle(accent.copy(alpha = 0.13f), radius * 0.48f, center)
            drawCircle(Color(0xFFB5D1C9).copy(alpha = 0.75f), radius * 0.075f, center, style = Stroke(1.5.dp.toPx()))
            drawCircle(accent.copy(alpha = 0.9f), radius * 0.025f, center)
            repeat(8) { index ->
                val angle = Math.toRadians(index * 45.0 - 90.0)
                val x = center.x + kotlin.math.cos(angle).toFloat() * radius * 0.88f
                val y = center.y + kotlin.math.sin(angle).toFloat() * radius * 0.88f
                val bolt = Offset(x, y)
                drawCircle(Color(0xFF030708), radius * 0.055f, bolt)
                drawCircle(Brush.linearGradient(listOf(Color(0xFFB5C0BB), Color(0xFF4B5A56), Color(0xFF182322)), bolt, bolt + Offset(5.dp.toPx(), 5.dp.toPx())), radius * 0.038f, bolt)
                drawLine(Color(0xFF192321), bolt + Offset(-2.dp.toPx(), 0f), bolt + Offset(2.dp.toPx(), 0f), 1.dp.toPx())
            }
        }
        Text(if (busy) "…" else "SHOD", color = Color(0xFFD8E5E1), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
    }
}

@Composable
private fun HomeConnectionInfo(stats: String, dns: String) {
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val cardHeight = (screenHeightDp * 0.17f).coerceIn(140f, 190f).dp
    Card(
        modifier = Modifier.fillMaxWidth().height(cardHeight),
        shape = ShodShapes.Card,
        colors = CardDefaults.cardColors(containerColor = appSectionCardColor()),
        border = BorderStroke(1.dp, appSectionCardBorderColor()),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stats,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "DNS: $dns",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InfoCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(value, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

private suspend fun importServerLink(
    settingsStore: SettingsStore,
    link: String,
    onError: (String) -> Unit,
    onImported: () -> Unit,
) {
    val parsed = parseShodLink(link)
    if (parsed == null) {
        onError("Некорректная ссылка Shod")
        return
    }
        val freeProfile = settingsStore.findFirstFreeProfile()
        if (freeProfile == null) {
            onError("Достигнут лимит в 32 сервера")
            return
        }
        val saved = settingsStore.saveImportedConnection(
            profile = freeProfile,
            imported = ImportedConnectionSettings(
                host = parsed.host,
                port = parsed.port,
                password = parsed.password,
                hashes = parsed.hashes,
                vkAccessToken = parsed.vkAccessToken,
                power = parsed.power,
                name = parsed.host,
            ),
            participantLink = link.trim().takeIf { parsed.hashes.isNotEmpty() || parsed.vkAccessToken.isNotEmpty() },
        )
        if (saved) {
            settingsStore.saveActiveProfile(freeProfile)
            onImported()
        } else {
            onError("Не удалось сохранить ссылку: в ней отсутствует пароль подключения")
        }
}