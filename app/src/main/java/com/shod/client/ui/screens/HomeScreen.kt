package com.shod.client.ui.screens

import com.shod.client.ui.components.appSectionCardColor
import com.shod.client.ui.components.appSectionCardBorderColor
import com.shod.client.ui.components.metalPanelBase
import com.shod.client.ui.components.metalProtrusion

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.width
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
    val statsText by TunnelManager.stats.collectAsState()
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
    val darkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val page = if (darkSurface) Color(0xFF0B1117) else Color(0xFFE9EFF2)
    val panel = if (darkSurface) Color(0xFF151F27) else Color(0xFFF9FBFC)
    val panelRaised = if (darkSurface) Color(0xFF1B2932) else Color(0xFFFFFFFF)
    val edge = if (darkSurface) Color(0xFF2C3B45) else Color(0xFFD4DEE3)
    val ink = if (darkSurface) Color(0xFFEAF2F4) else Color(0xFF1C2B33)
    val muted = if (darkSurface) Color(0xFF91A2AB) else Color(0xFF6D7E87)
    val accent = if (darkSurface) Color(0xFF61D5C4) else Color(0xFF238F82)
    val statusText = when {
        stopping -> "Отключение"
        connecting -> "Подключение"
        connected -> "Защищено"
        autoPausedForWifi -> "Ожидание сети"
        else -> "Отключено"
    }
    val statusDetail = when {
        stopping -> "Завершаем соединение"
        connecting -> "Устанавливаем соединение"
        connected -> "Соединение активно"
        autoPausedForWifi -> "Ожидание доступной сети"
        else -> "Нажмите, чтобы подключиться"
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = if (darkSurface) listOf(Color(0xFF101A22), page, Color(0xFF080D12))
                    else listOf(Color(0xFFF4F7F8), page, Color(0xFFDDE6EA)),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        Box(
                            modifier = Modifier.size(42.dp)
                                .background(panelRaised, RoundedCornerShape(13.dp))
                                .border(1.dp, edge, RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("S", color = accent, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Text("Shod", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    }
                    headerActions?.let { Row(content = it) }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(30.dp),
                    color = panel,
                    border = BorderStroke(1.dp, edge.copy(alpha = 0.85f)),
                    shadowElevation = if (darkSurface) 12.dp else 5.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier.size(7.dp).background(
                                    when {
                                        connected -> accent
                                        connecting || stopping -> Color(0xFFE4AD65)
                                        else -> muted.copy(alpha = 0.7f)
                                    },
                                    CircleShape,
                                ),
                            )
                            Text(
                                statusText.uppercase(),
                                color = if (connected) accent else muted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.5.sp,
                            )
                        }
                        Text(
                            if (connected) "Shod защищает соединение" else if (autoPausedForWifi) "Подключение приостановлено" else "Shod готов к работе",
                            color = ink,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Text(statusDetail, color = muted, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .size(204.dp)
                                .shadow(if (connected) 26.dp else 16.dp, CircleShape, clip = false)
                                .background(
                                    Brush.radialGradient(
                                        colors = if (connected)
                                            listOf(accent.copy(alpha = 0.20f), panelRaised, panel)
                                        else listOf(edge.copy(alpha = 0.35f), panelRaised, panel),
                                    ),
                                    CircleShape,
                                )
                                .border(1.dp, edge.copy(alpha = 0.95f), CircleShape)
                                .clickable(
                                    enabled = !connecting && !stopping,
                                    role = Role.Switch,
                                    onClick = onToggleConnection,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.fillMaxSize().padding(10.dp)) {
                                val center = Offset(size.width / 2f, size.height / 2f)
                                drawCircle(
                                    color = accent.copy(alpha = if (connected) 0.72f else 0.26f),
                                    radius = size.minDimension * 0.46f,
                                    center = center,
                                    style = Stroke(width = 2.dp.toPx()),
                                )
                                drawCircle(
                                    color = edge.copy(alpha = 0.8f),
                                    radius = size.minDimension * 0.39f,
                                    center = center,
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                            }
                            Box(
                                modifier = Modifier.size(132.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                if (connected) Color(0xFF244C4A) else panelRaised,
                                                if (connected) Color(0xFF142C2D) else panel,
                                            ),
                                        ),
                                        CircleShape,
                                    )
                                    .border(
                                        1.dp,
                                        if (connected) accent.copy(alpha = 0.75f) else edge,
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PowerSettingsNew,
                                    contentDescription = if (connected) "Отключить" else "Подключить",
                                    tint = if (connected) accent else ink,
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                            if (connecting || stopping) {
                                Text("…", color = accent, fontSize = 24.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
                            }
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth().clickable(
                        role = Role.Button,
                        onClick = { showServerDialog = true },
                    ),
                    shape = RoundedCornerShape(22.dp),
                    color = panelRaised,
                    border = BorderStroke(1.dp, edge),
                    shadowElevation = 4.dp,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 17.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(44.dp)
                                .background(panel, RoundedCornerShape(14.dp))
                                .border(1.dp, edge, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("◎", color = accent, fontSize = 25.sp)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("СЕРВЕР", color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                            Text(
                                activeServerName,
                                color = ink,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text("›", color = accent, fontSize = 29.sp, fontWeight = FontWeight.Light)
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = panel,
                    border = BorderStroke(1.dp, edge.copy(alpha = 0.8f)),
                ) {
                    Text(
                        text = statsText,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
                        color = muted,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = panel,
                    border = BorderStroke(1.dp, edge),
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable(role = Role.Button, onClick = onOpenCredentials)
                                .padding(horizontal = 18.dp, vertical = 17.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                Modifier.size(42.dp).background(panelRaised, RoundedCornerShape(13.dp)).border(1.dp, edge, RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("⌘", color = accent, fontSize = 22.sp)
                            }
                            Text("Хеши и авторизация", modifier = Modifier.weight(1f), color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("›", color = accent, fontSize = 27.sp, fontWeight = FontWeight.Light)
                        }
                        HorizontalDivider(color = edge.copy(alpha = 0.75f), modifier = Modifier.padding(horizontal = 16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable(role = Role.Button, onClick = { showWorkerDialog = true })
                                .padding(horizontal = 18.dp, vertical = 17.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                Modifier.size(42.dp).background(panelRaised, RoundedCornerShape(13.dp)).border(1.dp, edge, RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("◈", color = accent, fontSize = 22.sp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Мощность", color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("$workersPerHash потоков", color = muted, fontSize = 12.sp)
                            }
                            Text("›", color = accent, fontSize = 27.sp, fontWeight = FontWeight.Light)
                        }
                    }
                }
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
private fun NeomorphicSurface(
    background: Color,
    highlight: Color,
    shadow: Color,
    modifier: Modifier = Modifier,
    cornerRadius: androidx.compose.ui.unit.Dp = 22.dp,
    contentPadding: androidx.compose.ui.unit.Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .shadow(12.dp, shape, clip = false)
            .background(background, shape)
            .border(1.dp, highlight.copy(alpha = 0.82f), shape)
            .padding(contentPadding),
    ) {
        content()
    }
}

@Composable
private fun NeomorphicInset(
    background: Color,
    highlight: Color,
    shadow: Color,
    modifier: Modifier = Modifier,
    cornerRadius: androidx.compose.ui.unit.Dp = 18.dp,
    contentPadding: androidx.compose.ui.unit.Dp = 12.dp,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .shadow(3.dp, shape, clip = false)
            .background(background, shape)
            .border(1.dp, shadow.copy(alpha = 0.34f), shape)
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun NeomorphicActionRow(
    title: String,
    subtitle: String,
    symbol: String,
    ink: Color,
    muted: Color,
    accent: Color,
    background: Color,
    highlight: Color,
    shadow: Color,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val lift by animateDpAsState(if (pressed) 2.dp else 8.dp, tween(110), label = "action-lift")
    val pressOffset by animateDpAsState(if (pressed) 2.dp else 0.dp, tween(110), label = "action-offset")
    Row(
        modifier = Modifier.fillMaxWidth()
            .offset(y = pressOffset)
            .shadow(lift, RoundedCornerShape(18.dp), clip = false)
            .background(background, RoundedCornerShape(18.dp))
            .border(1.dp, if (pressed) shadow.copy(alpha = 0.42f) else highlight.copy(alpha = 0.78f), RoundedCornerShape(18.dp))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 17.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        NeomorphicInset(
            background = background,
            highlight = highlight,
            shadow = shadow,
            modifier = Modifier.size(44.dp),
            cornerRadius = 14.dp,
        ) {
            Text(symbol, color = accent, fontSize = 23.sp, fontWeight = FontWeight.Medium)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = muted, fontSize = 12.sp)
        }
        Text("›", color = accent, fontSize = 28.sp, fontWeight = FontWeight.Light)
    }
}

@Composable
private fun TactileSurface(
    background: Color,
    highlight: Color,
    shadow: Color,
    modifier: Modifier = Modifier,
    cornerRadius: androidx.compose.ui.unit.Dp = 20.dp,
    contentPadding: androidx.compose.ui.unit.Dp = 16.dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val elevation by animateDpAsState(if (pressed) 2.dp else 11.dp, tween(120), label = "surface-elevation")
    val offsetY by animateDpAsState(if (pressed) 2.dp else 0.dp, tween(120), label = "surface-offset")
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier.offset(y = offsetY)
            .shadow(elevation, shape, clip = false)
            .background(background, shape)
            .border(1.dp, if (pressed) shadow.copy(alpha = 0.48f) else highlight.copy(alpha = 0.86f), shape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
    ) { content() }
}

@Composable
private fun TactileConnectionSwitch(
    active: Boolean,
    busy: Boolean,
    enabled: Boolean,
    accent: Color,
    surface: Color,
    highlight: Color,
    shadow: Color,
    onClick: () -> Unit,
) {
    val thumbPosition by animateDpAsState(
        targetValue = if (active) 86.dp else 6.dp,
        animationSpec = tween(durationMillis = 240),
        label = "connection-switch-position",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val thumbDepth by animateDpAsState(if (pressed) 3.dp else 9.dp, tween(100), label = "switch-thumb-depth")
    val trackDepth by animateDpAsState(if (pressed) 3.dp else 10.dp, tween(100), label = "switch-track-depth")
    val trackShape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .width(164.dp)
            .height(78.dp)
            .shadow(trackDepth, trackShape, clip = false)
            .background(surface, trackShape)
            .border(1.dp, highlight.copy(alpha = 0.82f), trackShape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Switch, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(shadow.copy(alpha = 0.72f), surface, highlight.copy(alpha = 0.35f)),
                    start = Offset(0f, size.height),
                    end = Offset(size.width, 0f),
                ),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f),
            )
            drawRoundRect(
                color = shadow.copy(alpha = 0.3f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = thumbPosition)
                .size(66.dp)
                .shadow(thumbDepth, CircleShape, clip = false)
                .background(surface, CircleShape)
                .border(1.dp, highlight, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(highlight, surface, shadow.copy(alpha = 0.24f)),
                        start = Offset(size.width * 0.2f, 0f),
                        end = Offset(size.width * 0.8f, size.height),
                    ),
                )
                drawCircle(
                    color = shadow.copy(alpha = 0.28f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
            if (busy) {
                Text("…", color = accent, fontSize = 28.sp, fontWeight = FontWeight.Medium)
            } else {
                Icon(
                    imageVector = Icons.Filled.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (active) accent else accent.copy(alpha = 0.78f),
                    modifier = Modifier.size(29.dp),
                )
            }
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