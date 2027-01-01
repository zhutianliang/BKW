package com.bkw.app

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bkw.app.data.InstanceState
import com.bkw.app.runtime.SessionManager
import com.bkw.app.runtime.VncView
import com.bkw.app.ui.DesktopScreen
import com.bkw.app.ui.HomeScreen
import com.bkw.app.ui.HomeViewModel
import com.bkw.app.ui.theme.BkwTheme

class MainActivity : ComponentActivity() {

    /**
     * 外接键盘 / 电脑模拟的 OTG 键盘（scrcpy UHID 等）按键先在这里拦截，
     * 直接转发给当前桌面会话；否则会被 Compose 隐藏输入框或系统吃掉。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (VncView.active?.handleHardwareKey(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = getSharedPreferences("bkw_prefs", MODE_PRIVATE)

        setContent {
            // 深色是默认；切换结果记在 SharedPreferences 里，下次启动保持
            var darkTheme by remember { mutableStateOf(prefs.getBoolean("dark_theme", true)) }

            BkwTheme(darkTheme = darkTheme) {
                val viewModel: HomeViewModel = viewModel()
                val instances by viewModel.instances.collectAsState()
                val message by viewModel.message.collectAsState()
                val stats by viewModel.stats.collectAsState()
                var activeId by rememberSaveable { mutableStateOf<String?>(null) }

                val activeInstance = instances.firstOrNull {
                    it.id == activeId && it.state == InstanceState.RUNNING
                }

                if (activeInstance != null) {
                    DesktopScreen(
                        instance = activeInstance,
                        session = SessionManager.get(activeInstance.id),
                        onBack = { activeId = null },
                    )
                } else {
                    HomeScreen(
                        instances = instances,
                        stats = stats,
                        message = message,
                        darkTheme = darkTheme,
                        onDarkThemeChange = { dark ->
                            darkTheme = dark
                            prefs.edit().putBoolean("dark_theme", dark).apply()
                        },
                        onMessageShown = viewModel::clearMessage,
                        onCreate = viewModel::create,
                        onRename = viewModel::rename,
                        onUpdateConfig = viewModel::updateConfig,
                        onSetIconBitmap = viewModel::setIconBitmap,
                        onDelete = viewModel::delete,
                        onInstall = viewModel::install,
                        onCancelInstall = viewModel::cancelInstall,
                        onStart = { id -> if (viewModel.start(id)) activeId = id },
                        onStop = viewModel::stop,
                        onOpen = { id -> activeId = id },
                    )
                }
            }
        }
    }
}
