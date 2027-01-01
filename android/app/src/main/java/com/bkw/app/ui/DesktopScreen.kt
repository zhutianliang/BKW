package com.bkw.app.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bkw.app.R
import com.bkw.app.data.Instance
import com.bkw.app.runtime.DesktopSession
import com.bkw.app.runtime.SessionManager
import com.bkw.app.runtime.VncClient
import com.bkw.app.runtime.VncView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val KEY_ESC = 0xFF1B
private const val KEY_TAB = 0xFF09
private const val KEY_LEFT = 0xFF51
private const val KEY_UP = 0xFF52
private const val KEY_DOWN = 0xFF53
private const val KEY_RIGHT = 0xFF54
private const val KEY_ENTER = 0xFF0D
private const val KEY_BACKSPACE = 0xFF08
private const val KEY_DELETE = 0xFFFF
private const val KEY_CTRL_L = 0xFFE3
private const val KEY_ALT_L = 0xFFE9

private val SIMPLE_KEYS = listOf(
    "Esc" to KEY_ESC,
    "Tab" to KEY_TAB,
    "←" to KEY_LEFT,
    "↑" to KEY_UP,
    "↓" to KEY_DOWN,
    "→" to KEY_RIGHT,
    "Enter" to KEY_ENTER,
    "Back" to KEY_BACKSPACE,
    "Del" to KEY_DELETE,
)

@Composable
fun DesktopScreen(
    instance: Instance,
    session: DesktopSession?,
    onBack: () -> Unit,
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var connected by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("正在启动桌面…") }
    var failed by remember { mutableStateOf(false) }
    var keyboardOn by remember { mutableStateOf(false) }
    var barsVisible by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var ctrlDown by remember { mutableStateOf(false) }
    var altDown by remember { mutableStateOf(false) }
    var vncView by remember { mutableStateOf<VncView?>(null) }

    /** 是否检测到外接鼠标（物理 USB/蓝牙鼠标，或 adb 注入的鼠标事件）。 */
    var mousePresent by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val client = remember(instance.id, session?.port) {
        VncClient("127.0.0.1", session?.port ?: SessionManager.portFor(instance.id))
    }

    val listener = remember(client) {
        object : VncClient.Listener {
            override fun onConnected(width: Int, height: Int) {
                mainHandler.post {
                    connected = true
                    failed = false
                    status = "已连接 · ${width}×${height}"
                }
                vncView?.refresh()
            }

            override fun onFrame(bitmap: Bitmap) {
                vncView?.refresh()
            }

            override fun onState(message: String, fatal: Boolean) {
                mainHandler.post {
                    status = message
                    if (fatal) {
                        connected = false
                        failed = true
                    }
                }
            }
        }
    }

    LaunchedEffect(client) {
        client.start(listener)
    }

    DisposableEffect(client) {
        onDispose { client.close() }
    }

    // 监听输入设备变化：有鼠标（SOURCE_MOUSE）接入就把右侧触屏辅助键藏起来
    val deviceView = LocalView.current
    DisposableEffect(deviceView) {
        val im = deviceView.context.getSystemService(Context.INPUT_SERVICE) as InputManager
        fun check() {
            mousePresent = im.inputDeviceIds.any { id ->
                val d = im.getInputDevice(id) ?: return@any false
                (d.sources and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
            }
        }
        check()
        val deviceListener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = check()
            override fun onInputDeviceRemoved(deviceId: Int) = check()
            override fun onInputDeviceChanged(deviceId: Int) = check()
        }
        im.registerInputDeviceListener(deviceListener, mainHandler)
        onDispose { im.unregisterInputDeviceListener(deviceListener) }
    }

    LaunchedEffect(session) {
        if (session == null) {
            status = "会话不存在"
            failed = true
            return@LaunchedEffect
        }
        while (true) {
            if (!session.running) {
                if (!connected) {
                    status = "桌面进程已退出"
                    failed = true
                }
                break
            }
            delay(400)
        }
    }

    // 桌面期间：屏幕常亮 + 横屏 + 隐藏系统状态栏/导航栏，让桌面撑满整块屏幕
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        val activity = view.context as? Activity
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            view.keepScreenOn = false
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    BackHandler { onBack() }

    // 隐藏输入框的聚焦控制：开 → 弹出系统软键盘；关 → 收起
    LaunchedEffect(keyboardOn) {
        if (keyboardOn) {
            focusRequester.requestFocus()
            delay(80)
            keyboardController?.show()
        } else {
            focusManager.clearFocus()
            keyboardController?.hide()
            // 收起软键盘后把焦点还给 VncView，接续外接键盘（OTG / 电脑模拟）输入
            vncView?.post { vncView?.requestFocus() }
        }
    }

    // 用 Surface 包一层：否则 LocalContentColor 默认是黑色，顶栏文字/图标在深色背景上会看不见
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
        ) {
            AndroidView(
                factory = { ctx ->
                    VncView(ctx).also {
                        it.bind(client)
                        // adb 注入的鼠标事件不会注册成输入设备，靠收到 SOURCE_MOUSE 事件兜底判定
                        it.onMouseEvent = { mousePresent = true }
                        vncView = it
                    }
                },
                update = { it.bind(client) },
                modifier = Modifier.fillMaxSize(),
            )

            // 隐藏的 IME 接收器：1dp 的 BasicTextField 只负责挂住系统输入法，
            // 界面上不显示任何输入框，输入内容实时翻译成键盘事件发给桌面。
            // 只在软键盘开启时才挂载：否则它一直持有输入法连接，会把外接/电脑模拟键盘的按键
            // 截成拼音输入，导致硬件键盘无法直接控制桌面。
            if (keyboardOn) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(1.dp),
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { new ->
                            syncText(client, text, new)
                            text = new
                        },
                        modifier = Modifier
                            .size(1.dp)
                            .focusRequester(focusRequester),
                        singleLine = true,
                        textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                        cursorBrush = SolidColor(Color.Transparent),
                    )
                }
            }

            if (!connected) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (failed && session != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = session.logTail(8).ifBlank { "（没有输出）" },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(10.dp),
                        )
                    }
                }
            }

            // 顶栏浮层：默认隐藏，点右侧按钮展开
            if (barsVisible) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = instance.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = { keyboardOn = !keyboardOn }) {
                    Text(if (keyboardOn) "收起键盘" else "键盘")
                }
                }
            }

            // 右侧悬浮按钮组：工具栏开关 + 鼠标右键 + 键盘 + 滚轮条
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 工具栏开关：默认隐藏，点一下展开/收起顶栏与按键栏
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .alpha(0.2f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { barsVisible = !barsVisible },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Menu,
                        contentDescription = "工具栏",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }

                // 外接鼠标时这些触屏辅助键都藏起来，只留菜单按钮
                if (!mousePresent) {
                // 鼠标右键：SVG 矢量图标，透明度 80%
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .alpha(0.2f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { client.rightClick() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_mouse_right),
                        contentDescription = "鼠标右键",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(26.dp),
                    )
                }

                // 键盘：直接弹出系统软键盘，不用先开工具栏
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .alpha(0.2f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { keyboardOn = !keyboardOn },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyboard),
                        contentDescription = "键盘",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }

                // 鼠标滚轮条：跟在按钮组后面排，不会压到其他组件
                MouseScrollBar(
                    alpha = 0.2f,
                    onScroll = { up -> client.scroll(up) },
                )
                }
            }
        }

        if (barsVisible) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KeyChip("Ctrl", active = ctrlDown) {
                    ctrlDown = !ctrlDown
                    client.sendKey(KEY_CTRL_L, ctrlDown)
                }
                KeyChip("Alt", active = altDown) {
                    altDown = !altDown
                    client.sendKey(KEY_ALT_L, altDown)
                }
                SIMPLE_KEYS.forEach { (label, keysym) ->
                    KeyChip(label) {
                        client.sendKey(keysym, true)
                        client.sendKey(keysym, false)
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun KeyChip(label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 鼠标滚轮条：上下拖动滑块，等价于鼠标滚轮上下滚动。方角矩形，松手后滑块自动回中间。 */
@Composable
private fun MouseScrollBar(
    alpha: Float,
    onScroll: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val trackHeight = 100.dp
    val thumbHeight = 34.dp
    val maxTravel = with(density) { (trackHeight - thumbHeight).toPx() }
    val step = with(density) { 8.dp.toPx() }
    val center = maxTravel / 2f
    var thumbY by remember { mutableStateOf(center) }
    var acc by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    var backJob by remember { mutableStateOf<Job?>(null) }

    fun springBack() {
        backJob?.cancel()
        backJob = scope.launch {
            animate(initialValue = thumbY, targetValue = center) { value, _ -> thumbY = value }
        }
    }

    Box(
        modifier = modifier
            .width(20.dp)
            .height(trackHeight)
            .alpha(alpha)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(maxTravel, step) {
                detectDragGestures(
                    onDragStart = { backJob?.cancel() },
                    onDragEnd = { springBack() },
                    onDragCancel = { springBack() },
                ) { change, dragAmount ->
                    change.consume()
                    thumbY = (thumbY + dragAmount.y).coerceIn(0f, maxTravel)
                    acc += dragAmount.y
                    while (acc >= step) {
                        acc -= step
                        onScroll(false)
                    }
                    while (acc <= -step) {
                        acc += step
                        onScroll(true)
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(0, thumbY.roundToInt()) }
                .width(20.dp)
                .height(thumbHeight)
                .background(MaterialTheme.colorScheme.onSurfaceVariant),
        )
    }
}

/** 按增量把输入框的新增/删除同步成键盘事件发给桌面。 */
private fun syncText(client: VncClient, old: String, new: String) {
    if (old == new) return
    var prefix = 0
    val minLen = minOf(old.length, new.length)
    while (prefix < minLen && old[prefix] == new[prefix]) prefix++

    repeat(old.length - prefix) {
        client.sendKey(KEY_BACKSPACE, true)
        client.sendKey(KEY_BACKSPACE, false)
    }
    for (i in prefix until new.length) {
        val ch = new[i]
        val keysym = when {
            ch == '\n' -> KEY_ENTER
            ch.code in 0x20..0x7E -> ch.code
            else -> ch.code or 0x01000000
        }
        client.sendKey(keysym, true)
        client.sendKey(keysym, false)
    }
}
