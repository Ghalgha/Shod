package com.shod.client.ui.screens

import com.shod.client.ui.components.appSectionCardColor
import com.shod.client.ui.components.appSectionCardBorderColor
import com.shod.client.ui.components.metalPanelBase
import com.shod.client.ui.components.metalProtrusion

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalDensity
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
    val page = if (darkSurface) Color(0xFF252B31) else Color(0xFFE8EDF1)
    val raised = page
    val lightEdge = if (darkSurface) Color(0xFF3B444D) else Color(0xFFFFFFFF)
    val deepEdge = if (darkSurface) Color(0xFF151A1F) else Color(0xFFC5CED6)
    val ink = if (darkSurface) Color(0xFFEAF0F3) else Color(0xFF27343D)
    val muted = if (darkSurface) Color(0xFFA3B0B8) else Color(0xFF75838C)
    val accent = if (darkSurface) Color(0xFF83D1C4) else Color(0xFF438F86)
    val statusText = when {
        stopping -> "Отключение"
        connecting -> "Подключение"
        connected -> "Защищено"
        autoPausedForWifi -> "Ожидание сети"
        else -> "Отключено"
    }
    val cardBrush = if (darkSurface) {
        Brush.linearGradient(listOf(Color(0xFF303D49), Color(0xFF202A35), Color(0xFF263541)))
    } else {
        Brush.linearGradient(listOf(Color(0xFFF7FBFA), Color(0xFFDCE8E7), Color(0xFFEAF1F0)))
    }
    val screenBrush = if (darkSurface) {
        Brush.linearGradient(listOf(Color(0xFF131A23), Color(0xFF293947), Color(0xFF182630)))
    } else {
        Brush.linearGradient(listOf(Color(0xFFD5E2E3), Color(0xFFF0F5F4), Color(0xFFC9D9D8)))
    }
    Box(
        modifier = modifier.fillMaxSize().background(screenBrush),
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            Spacer(Modifier.height(2.dp))
            TactileConnectionSwitch(
                active = connected,
                busy = connecting || stopping,
                enabled = !connecting && !stopping,
                accent = accent,
                surface = raised,
                highlight = lightEdge,
                shadow = deepEdge,
                onClick = onToggleConnection,
            )
            Text(
                when {
                    stopping -> "Отключение"
                    connecting -> "Подключение"
                    connected -> "Подключено"
                    autoPausedForWifi -> "Ожидание сети"
                    else -> "Отключено"
                },
                color = ink.copy(alpha = 0.82f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                NeomorphicTile(
                    title = "Серверы",
                    detail = activeServerName,
                    symbol = "◎",
                    modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp),
                    background = cardBrush,
                    highlight = lightEdge,
                    shadow = deepEdge,
                    accent = accent,
                    ink = ink,
                    muted = muted,
                    onClick = { showServerDialog = true },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    NeomorphicTile(
                        title = "Мощность",
                        detail = "$workersPerHash потоков",
                        symbol = "◈",
                        modifier = Modifier.weight(1f).heightIn(min = 112.dp),
                        background = cardBrush,
                        highlight = lightEdge,
                        shadow = deepEdge,
                        accent = accent,
                        ink = ink,
                        muted = muted,
                        onClick = { showWorkerDialog = true },
                    )
                    NeomorphicTile(
                        title = "Хеши и авторизация",
                        detail = null,
                        symbol = "⌘",
                        modifier = Modifier.weight(1f).heightIn(min = 112.dp),
                        background = cardBrush,
                        highlight = lightEdge,
                        shadow = deepEdge,
                        accent = accent,
                        ink = ink,
                        muted = muted,
                        onClick = onOpenCredentials,
                    )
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
private fun NeomorphicTile(
    title: String,
    detail: String?,
    symbol: String,
    modifier: Modifier = Modifier,
    background: Brush,
    highlight: Color,
    shadow: Color,
    accent: Color,
    ink: Color,
    muted: Color,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val elevation by animateDpAsState(if (pressed) 2.dp else 12.dp, tween(130), label = "tile-elevation")
    val pressOffset by animateDpAsState(if (pressed) 2.dp else 0.dp, tween(130), label = "tile-press")
    val shape = RoundedCornerShape(26.dp)
    Row(
        modifier = modifier
            .offset(y = pressOffset)
            .shadow(elevation, shape, clip = false)
            .background(background, shape)
            .border(
                1.dp,
                if (pressed) shadow.copy(alpha = 0.52f) else highlight.copy(alpha = 0.72f),
                shape,
            )
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        Box(
            modifier = Modifier.size(48.dp)
                .shadow(if (pressed) 1.dp else 5.dp, CircleShape, clip = false)
                .background(background, CircleShape)
                .border(1.dp, highlight.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(symbol, color = accent, fontSize = 25.sp, fontWeight = FontWeight.Medium)
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(detail, color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text("›", color = accent, fontSize = 27.sp, fontWeight = FontWeight.Light)
    }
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
    val transition = rememberInfiniteTransition(label = "connection-ring")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (busy) 1500 else 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring-rotation",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val depth by animateDpAsState(if (pressed) 2.dp else 13.dp, tween(120), label = "power-depth")
    val scaleDepth by animateDpAsState(if (pressed) 1.dp else 6.dp, tween(120), label = "power-inner-depth")
    Box(
        modifier = Modifier.size(236.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                color = shadow.copy(alpha = 0.24f),
                style = Stroke(width = 5.dp.toPx()),
                radius = size.minDimension / 2f - 4.dp.toPx(),
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.08f),
                        accent.copy(alpha = 0.34f),
                        Color(0xFFB7FFF0),
                        accent,
                        accent.copy(alpha = 0.08f),
                    ),
                ),
                startAngle = rotation,
                sweepAngle = 292f,
                useCenter = false,
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                topLeft = Offset(4.dp.toPx(), 4.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(size.width - 8.dp.toPx(), size.height - 8.dp.toPx()),
            )
        }
        Box(
            modifier = Modifier.size(178.dp)
                .shadow(depth, CircleShape, clip = false)
                .background(
                    Brush.linearGradient(
                        colors = listOf(highlight.copy(alpha = 0.9f), surface, shadow.copy(alpha = 0.22f)),
                        start = Offset(0f, 0f),
                        end = with(LocalDensity.current) { Offset(178.dp.toPx(), 178.dp.toPx()) },
                    ),
                    CircleShape,
                )
                .border(1.dp, highlight.copy(alpha = 0.88f), CircleShape)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Switch, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.size(132.dp)
                    .shadow(scaleDepth, CircleShape, clip = false)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(surface, shadow.copy(alpha = 0.12f), surface),
                            start = Offset(0f, 0f),
                            end = with(LocalDensity.current) { Offset(132.dp.toPx(), 132.dp.toPx()) },
                        ),
                        CircleShape,
                    )
                    .border(1.dp, highlight.copy(alpha = 0.62f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PowerSettingsNew,
                    contentDescription = if (active) "Отключить VPN" else "Подключить VPN",
                    tint = if (active || busy) accent else accent.copy(alpha = 0.82f),
                    modifier = Modifier.size(48.dp),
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