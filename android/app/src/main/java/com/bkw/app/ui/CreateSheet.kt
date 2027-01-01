package com.bkw.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bkw.app.data.CpuCores
import com.bkw.app.data.Desktop
import com.bkw.app.data.DiskSize
import com.bkw.app.data.Distro
import com.bkw.app.data.MemorySize
import com.bkw.app.data.NewInstance
import com.bkw.app.data.ScreenSize
import com.bkw.app.data.ShareDir

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateInstanceSheet(
    onDismiss: () -> Unit,
    onConfirm: (NewInstance) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember { mutableStateOf("") }
    var distro by remember { mutableStateOf(Distro.UBUNTU) }
    var desktop by remember { mutableStateOf(Desktop.GNOME) }
    var screen by remember { mutableStateOf(ScreenSize.DEFAULT) }
    var memory by remember { mutableStateOf(MemorySize.DEFAULT) }
    var cores by remember { mutableStateOf(CpuCores.DEFAULT) }
    var disk by remember { mutableStateOf(DiskSize.DEFAULT) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "新建实例",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "创建后会自动下载所需系统",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(18.dp))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称") },
                placeholder = { Text("留空则自动命名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(18.dp))

            ChipGroup(
                title = "系统",
                options = Distro.entries.toList(),
                selected = distro,
                label = { it.label },
            ) {
                distro = it
                if (desktop !in it.desktops) desktop = it.desktops.first()
            }

            Spacer(Modifier.height(14.dp))

            ChipGroup(
                title = "桌面",
                options = distro.desktops,
                selected = desktop,
                label = { "${it.label} · ${it.minRamGb}GB" },
            ) { desktop = it }

            Spacer(Modifier.height(14.dp))

            ChipGroup(
                title = "分辨率",
                options = ScreenSize.entries.toList(),
                selected = screen,
                label = { it.label },
            ) { screen = it }

            Spacer(Modifier.height(14.dp))

            ChipGroup(
                title = "内存上限",
                options = MemorySize.entries.toList(),
                selected = memory,
                label = { it.label },
            ) { memory = it }

            Spacer(Modifier.height(14.dp))

            ChipGroup(
                title = "CPU 核心",
                options = CpuCores.entries.toList(),
                selected = cores,
                label = { it.label },
            ) { cores = it }

            Spacer(Modifier.height(14.dp))

            ChipGroup(
                title = "磁盘容量",
                options = DiskSize.entries.toList(),
                selected = disk,
                label = { it.label },
            ) { disk = it }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "首次需下载 ${desktop.sizeMb} MB",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "建议 ${desktop.minRamGb} GB 内存",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = {
                    onConfirm(
                        NewInstance(
                            name = name,
                            distro = distro,
                            desktop = desktop,
                            screen = screen,
                            memoryMb = memory.mb,
                            cores = cores.count,
                            diskMb = disk.mb,
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = CircleShape,
            ) {
                Text("创建并下载", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipGroup(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(label(option)) },
                    shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        }
    }
}

@Composable
fun RenameDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("重命名") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConfigDialog(
    memoryMb: Int,
    cores: Int,
    diskMb: Int,
    screen: ScreenSize,
    sharedDirs: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int, Int, ScreenSize, List<String>) -> Unit,
) {
    var memory by remember { mutableStateOf(MemorySize.ofMb(memoryMb)) }
    var cpu by remember { mutableStateOf(CpuCores.ofCount(cores)) }
    var disk by remember { mutableStateOf(DiskSize.ofMb(diskMb)) }
    var resolution by remember { mutableStateOf(screen) }
    var shared by remember { mutableStateOf(sharedDirs.toSet()) }
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasAllFilesAccess(context)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("资源配置") },
        text = {
            Column {
                ChipGroup(
                    title = "分辨率",
                    options = ScreenSize.entries.toList(),
                    selected = resolution,
                    label = { it.label },
                ) { resolution = it }
                Spacer(Modifier.height(12.dp))
                ChipGroup(
                    title = "内存上限",
                    options = MemorySize.entries.toList(),
                    selected = memory,
                    label = { it.label },
                ) { memory = it }
                Spacer(Modifier.height(12.dp))
                ChipGroup(
                    title = "CPU 核心",
                    options = CpuCores.entries.toList(),
                    selected = cpu,
                    label = { it.label },
                ) { cpu = it }
                Spacer(Modifier.height(12.dp))
                ChipGroup(
                    title = "磁盘容量",
                    options = DiskSize.entries.toList(),
                    selected = disk,
                    label = { it.label },
                ) { disk = it }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "共享 Android 目录",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ShareDir.entries.forEach { d ->
                        FilterChip(
                            selected = d.dir in shared,
                            onClick = {
                                shared = if (d.dir in shared) shared - d.dir else shared + d.dir
                            },
                            label = { Text(d.label, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(),
                        )
                    }
                }
                if (shared.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    if (granted) {
                        Text(
                            text = "桌面里位于 /root/Android/…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "需要“所有文件访问权限”才能读写手机目录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = {
                            openAllFilesSettings(context)
                            granted = hasAllFilesAccess(context)
                        }) { Text("去授权") }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "重新启动实例后生效",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(memory.mb, cpu.count, disk.mb, resolution, shared.toList()) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** Android 11+ 必须拿到“所有文件访问权限”才能读写内部存储的公共目录。 */
private fun hasAllFilesAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        true
    }

private fun openAllFilesSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val intent = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Composable
fun DeleteDialog(
    name: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("删除「$name」") },
        text = {
            Text(
                text = "系统盘和其中的文件将被永久删除，无法恢复。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
