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

    Box(modifier = modifier.fillMaxSize().background(Color(0xFF0B1112))) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF245B53).copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.12f),
                    radius = size.maxDimension * 0.72f,
                ),
                radius = size.maxDimension * 0.72f,
                center = Offset(size.width * 0.5f, size.height * 0.12f),
            )
        }

        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Canvas(Modifier.size(42.dp)) {
                            val mark = Color(0xFF8FE0D0)
                            val stroke = 5.dp.toPx()
                            val p = Path().apply {
                                moveTo(size.width * .18f, size.height * .28f)
                                lineTo(size.width * .72f, size.height * .12f)
                                lineTo(size.width * .46f, size.height * .43f)
                                lineTo(size.width * .78f, size.height * .66f)
                                lineTo(size.width * .28f, size.height * .86f)
                                lineTo(size.width * .53f, size.height * .56f)
                                close()
                            }
                            drawPath(p, mark, style = Stroke(width = stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("Shod", color = Color(0xFFF2F7F5), fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp)
                            Text("Свобода в сети", color = Color(0xFF9AB8B0), fontSize = 12.sp)
                        }
                    }
                    headerActions?.let { Row(content = it) }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF14201F)),
                    border = BorderStroke(1.dp, Color(0xFF35564F)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                Modifier.size(8.dp).background(
                                    when {
                                        connected -> Color(0xFF72D9B7)
                                        connecting || stopping -> Color(0xFFE0B36F)
                                        else -> Color(0xFF82938E)
                                    },
                                    RoundedCornerShape(50),
                                )
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                when {
                                    stopping -> "ОТКЛЮЧЕНИЕ"
                                    connecting -> "ПОДКЛЮЧЕНИЕ"
                                    connected -> "ЗАЩИЩЁННОЕ СОЕДИНЕНИЕ"
                                    autoPausedForWifi -> "ОЖИДАНИЕ СЕТИ"
                                    else -> "СОЕДИНЕНИЕ ОТКЛЮЧЕНО"
                                },
                                color = Color(0xFFA8C5BC),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.3.sp,
                            )
                        }
                        Text(
                            when {
                                stopping -> "Завершаем подключение"
                                connecting -> "Подключаемся"
                                connected -> "Вы защищены"
                                autoPausedForWifi -> "Ожидаем сеть"
                                else -> "Всё под контролем"
                            },
                            color = Color(0xFFF3F8F6),
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            when {
                                stopping -> "Завершаем работу защищённого канала"
                                connecting -> "Устанавливаем защищённое соединение"
                                connected -> "Ваш интернет-трафик проходит через Shod"
                                autoPausedForWifi -> "Подключение возобновится при появлении сети"
                                else -> "Подключитесь одним нажатием"
                            },
                            color = Color(0xFFA3B9B2),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onToggleConnection,
                            enabled = !connecting && !stopping,
                            modifier = Modifier.fillMaxWidth().height(58.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF78D5C0),
                                contentColor = Color(0xFF09201B),
                                disabledContainerColor = Color(0xFF36564E),
                                disabledContentColor = Color(0xFFB7C9C3),
                            ),
                        ) {
                            Text(
                                when {
                                    connecting -> "Подключение…"
                                    stopping -> "Отключение…"
                                    connected -> "Отключить Shod"
                                    else -> "Подключить Shod"
                                },
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { showServerDialog = true },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF14201F)),
                    border = BorderStroke(1.dp, Color(0xFF2C4741)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 17.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text("◎", color = Color(0xFF8FE0D0), fontSize = 27.sp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("СЕРВЕР", color = Color(0xFF91B3A9), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
                            Text(activeServerName, color = Color(0xFFF0F6F3), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("Изменить  ›", color = Color(0xFF8FE0D0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF14201F)),
                    border = BorderStroke(1.dp, Color(0xFF2C4741)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("ТРАФИК", color = Color(0xFF91B3A9), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
                        Text(
                            statsText,
                            color = Color(0xFFF0F6F3),
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                        )
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF14201F)),
                    border = BorderStroke(1.dp, Color(0xFF2C4741)),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpenCredentials).padding(horizontal = 18.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text("⌘", color = Color(0xFF8FE0D0), fontSize = 23.sp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Хеши и авторизация", color = Color(0xFFF0F6F3), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("Управление доступом", color = Color(0xFF9AB8B0), fontSize = 12.sp)
                            }
                            Text("›", color = Color(0xFF8FE0D0), fontSize = 25.sp)
                        }
                        HorizontalDivider(color = Color(0xFF2C4741))
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { showWorkerDialog = true }.padding(horizontal = 18.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text("◈", color = Color(0xFF8FE0D0), fontSize = 23.sp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Мощность", color = Color(0xFFF0F6F3), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("$workersPerHash потоков", color = Color(0xFF9AB8B0), fontSize = 12.sp)
                            }
                            Text("›", color = Color(0xFF8FE0D0), fontSize = 25.sp)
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