package com.bkw.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bkw.app.data.Instance
import com.bkw.app.data.InstanceState
import com.bkw.app.data.ScreenSize
import com.bkw.app.data.NewInstance
import com.bkw.app.runtime.ResourceSnapshot
import com.bkw.app.ui.theme.BkwAmber
import com.bkw.app.ui.theme.BkwGreen

@Composable
fun HomeScreen(
    instances: List<Instance>,
    stats: Map<String, ResourceSnapshot>,
    message: String?,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    onMessageShown: () -> Unit,
    onCreate: (NewInstance) -> Unit,
    onRename: (String, String) -> Unit,
    onUpdateConfig: (String, Int, Int, Int, ScreenSize, List<String>) -> Unit,
    onSetIconBitmap: (String, Bitmap) -> Unit,
    onDelete: (String) -> Unit,
    onInstall: (String) -> Unit,
    onCancelInstall: (String) -> Unit,
    onStart: (String) -> Unit,
    onStop: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    var showCreate by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Instance?>(null) }
    var configTarget by remember { mutableStateOf<Instance?>(null) }
    var deleteTarget by remember { mutableStateOf<Instance?>(null) }
    var iconTarget by remember { mutableStateOf<Instance?>(null) }
    var cropTarget by remember { mutableStateOf<Instance?>(null) }
    var cropUri by remember { mutableStateOf<Uri?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    // 选图后先进裁剪页，确认再交给 ViewModel 存成 192×192 的 PNG
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = iconTarget
        iconTarget = null
        if (uri != null && target != null) {
            cropTarget = target
            cropUri = uri
        }
    }

    LaunchedEffect(message) {
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            onMessageShown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // 补上默认内容色：没有 Surface/Scaffold 包裹时 LocalContentColor 默认是黑色，
        // 深色背景下像「实例」这种没显式写 color 的 Text 会直接隐身。
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            Header(
                instances = instances,
                darkTheme = darkTheme,
                onDarkThemeChange = onDarkThemeChange,
                onAbout = { showAbout = true },
            )

            if (instances.isEmpty()) {
                EmptyState(
                    modifier = Modifier.weight(1f),
                    onCreate = { showCreate = true },
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(instances, key = { it.id }) { instance ->
                        InstanceCard(
                            instance = instance,
                            stats = stats[instance.id],
                            onInstall = { onInstall(instance.id) },
                            onCancel = { onCancelInstall(instance.id) },
                            onStart = { onStart(instance.id) },
                            onStop = { onStop(instance.id) },
                            onRename = { renameTarget = instance },
                            onConfig = { configTarget = instance },
                            onPickIcon = {
                                iconTarget = instance
                                iconPicker.launch("image/*")
                            },
                            onDelete = { deleteTarget = instance },
                            onOpen = { onOpen(instance.id) },
                        )
                    }
                }
            }

            NewInstanceButton(onClick = { showCreate = true })
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 84.dp, start = 16.dp, end = 16.dp),
        )
        }

        // 关于页直接盖在同一个窗口里，不用 Dialog：Dialog 会给背后的窗口加暗幕，
        // edge-to-edge 下连系统导航栏一起被压暗，看着就是导航栏颜色变深。
        if (showAbout) {
            AboutPage(onDismiss = { showAbout = false })
        }

        val cu = cropUri
        val ct = cropTarget
        if (cu != null && ct != null) {
            IconCropPage(
                uri = cu,
                onDismiss = {
                    cropTarget = null
                    cropUri = null
                },
                onConfirm = { bmp ->
                    cropTarget = null
                    cropUri = null
                    onSetIconBitmap(ct.id, bmp)
                },
            )
        }
    }

    if (showCreate) {
        CreateInstanceSheet(
            onDismiss = { showCreate = false },
            onConfirm = {
                showCreate = false
                onCreate(it)
            },
        )
    }

    renameTarget?.let { target ->
        RenameDialog(
            initial = target.name,
            onDismiss = { renameTarget = null },
            onConfirm = {
                onRename(target.id, it)
                renameTarget = null
            },
        )
    }

    configTarget?.let { target ->
        ConfigDialog(
            memoryMb = target.memoryMb,
            cores = target.cores,
            diskMb = target.diskMb,
            screen = target.screen,
            sharedDirs = target.sharedDirs,
            onDismiss = { configTarget = null },
            onConfirm = { memoryMb, cores, diskMb, screen, dirs ->
                onUpdateConfig(target.id, memoryMb, cores, diskMb, screen, dirs)
                configTarget = null
            },
        )
    }

    deleteTarget?.let { target ->
        DeleteDialog(
            name = target.name,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                onDelete(target.id)
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun Header(
    instances: List<Instance>,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    onAbout: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "实例",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = summaryOf(instances),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "菜单",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("深色") },
                    trailingIcon = {
                        if (darkTheme) {
                            Text("✓", color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    onClick = {
                        menuOpen = false
                        onDarkThemeChange(true)
                    },
                )
                DropdownMenuItem(
                    text = { Text("浅色") },
                    trailingIcon = {
                        if (!darkTheme) {
                            Text("✓", color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    onClick = {
                        menuOpen = false
                        onDarkThemeChange(false)
                    },
                )
                DropdownMenuItem(
                    text = { Text("关于 BKW") },
                    onClick = {
                        menuOpen = false
                        onAbout()
                    },
                )
            }
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier, onCreate: () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("还没有实例", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "创建一个 Linux 桌面，点开就是一台电脑",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onCreate, shape = CircleShape) {
            Text("新建第一个实例")
        }
    }
}

@Composable
private fun InstanceCard(
    instance: Instance,
    stats: ResourceSnapshot?,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRename: () -> Unit,
    onConfig: () -> Unit,
    onPickIcon: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val running = instance.state == InstanceState.RUNNING

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = running, onClick = onOpen),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (running) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InstanceIcon(instance)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = instance.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = instance.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                StateBadge(instance)
            }

            // 运行中才显示资源圆环：CPU 占用（按分配的核数归一）、内存占用、磁盘占用
            if (running) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ResourceRing(
                        percent = stats?.cpuPercent ?: 0,
                        label = "CPU",
                        detail = "${instance.cores} 核",
                        color = MaterialTheme.colorScheme.primary,
                    )
                    ResourceRing(
                        percent = stats?.memPercent ?: 0,
                        label = "内存",
                        detail = "${fmtMb(stats?.memMb ?: 0)} / ${fmtMb(instance.memoryMb)}",
                        color = BkwAmber,
                    )
                    ResourceRing(
                        percent = stats?.diskPercent ?: 0,
                        label = "磁盘",
                        detail = "${fmtMb(stats?.diskUsedMb ?: 0)} / ${fmtMb(stats?.diskTotalMb ?: 0)}",
                        color = BkwGreen,
                    )
                }
            }

            if (instance.state == InstanceState.INSTALLING) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { instance.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = noteOf(instance),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                when (instance.state) {
                    InstanceState.READY -> ActionPill("启动", primary = true, onClick = onStart)
                    InstanceState.RUNNING -> ActionPill("停止", primary = false, onClick = onStop)
                    InstanceState.INSTALLING -> ActionPill("暂停", primary = false, onClick = onCancel)
                    InstanceState.NOT_INSTALLED -> ActionPill("安装", primary = true, onClick = onInstall)
                }

                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "更多",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("更换图标") },
                            onClick = {
                                menuOpen = false
                                onPickIcon()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("资源配置") },
                            onClick = {
                                menuOpen = false
                                onConfig()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("重命名") },
                            onClick = {
                                menuOpen = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 实例图标：有自定义图标（png/jpg 都行）就显示图片，没有就显示名称首字的占位块。 */
@Composable
private fun InstanceIcon(instance: Instance) {
    val icon = remember(instance.iconPath) {
        instance.iconPath?.let { path ->
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(10.dp)
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(42.dp)
                .clip(shape),
        )
    } else {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = instance.name.take(1).ifEmpty { "?" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 圆环资源图：环形占比 + 中间百分比，下方是名称和用量明细。 */
@Composable
private fun ResourceRing(
    percent: Int,
    label: String,
    detail: String,
    color: Color,
) {
    val pct = percent.coerceIn(0, 100)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier = Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 5.dp.toPx()
                val diameter = size.minDimension - stroke
                val topLeft = Offset((size.minDimension - diameter) / 2f, (size.minDimension - diameter) / 2f)
                val arcSize = Size(diameter, diameter)
                drawArc(
                    color = color.copy(alpha = 0.18f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                if (pct > 0) {
                    drawArc(
                        color = color,
                        startAngle = -90f,
                        sweepAngle = 360f * pct / 100f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = color,
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 把 MB 格式化成 512 MB / 1.5 GB / 49 GB 这种紧凑文本。 */
private fun fmtMb(mb: Int): String {
    if (mb < 1024) return "$mb MB"
    val gb = mb / 1024f
    return if (gb >= 10f || gb == gb.toInt().toFloat()) "%.0f GB".format(gb) else "%.1f GB".format(gb)
}

@Composable
private fun StateBadge(instance: Instance) {
    val (label, color) = when (instance.state) {
        InstanceState.RUNNING -> "运行中" to MaterialTheme.colorScheme.primary
        InstanceState.INSTALLING -> "安装中" to BkwAmber
        InstanceState.READY -> "已关机" to MaterialTheme.colorScheme.onSurfaceVariant
        InstanceState.NOT_INSTALLED -> "未安装" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (instance.state == InstanceState.RUNNING || instance.state == InstanceState.READY) {
            Box(
                Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun ActionPill(text: String, primary: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.height(32.dp),
        shape = CircleShape,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        colors = if (primary) {
            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
        } else {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface,
            )
        },
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun NewInstanceButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Button(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = CircleShape,
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("新建实例", style = MaterialTheme.typography.titleSmall)
        }
    }
}

private fun summaryOf(instances: List<Instance>): String {
    if (instances.isEmpty()) return "还没有实例"
    val running = instances.count { it.state == InstanceState.RUNNING }
    return buildString {
        append("${instances.size} 个实例")
        if (running > 0) append(" · $running 个运行中")
    }
}

private fun noteOf(instance: Instance): String = when (instance.state) {
    InstanceState.NOT_INSTALLED -> "系统未安装"
    InstanceState.INSTALLING -> "${instance.progress}% · ${instance.sizeMb} MB"
    InstanceState.READY -> "已关机 · 点「启动」开机"
    InstanceState.RUNNING -> "点卡片进入桌面"
}
