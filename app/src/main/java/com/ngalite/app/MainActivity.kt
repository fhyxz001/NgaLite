package com.ngalite.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ngalite.app.data.AppearanceStore
import com.ngalite.app.data.ShortcutHelper
import com.ngalite.app.ui.NavGraph
import com.ngalite.app.ui.NgaTheme
import com.ngalite.app.ui.ShortcutLaunch
import com.ngalite.app.ui.shouldUseDarkTheme

class MainActivity : ComponentActivity() {

    /** 从桌面快捷方式触发的一次性跳转请求（带递增 token，消费后置空，避免旋转屏幕重复入栈） */
    private var pendingShortcut by mutableStateOf<ShortcutLaunch?>(null)
    private var shortcutToken = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 仅在首次冷启动时读取 Intent 中的快捷方式参数；配置变更重建不再重复触发
        if (savedInstanceState == null) {
            dispatchShortcut(intent)
        }
        setContent {
            val themeMode by AppearanceStore.themeMode.collectAsState()
            val fontScale by AppearanceStore.fontScale.collectAsState()
            val isDark = shouldUseDarkTheme(themeMode)

            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
            }

            NgaTheme(themeMode = themeMode, fontScale = fontScale) {
                NavGraph(
                    shortcutLaunch = pendingShortcut,
                    onShortcutConsumed = { pendingShortcut = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchShortcut(intent)
    }

    private fun dispatchShortcut(intent: Intent?) {
        val fid = ShortcutHelper.extractFid(intent)?.takeIf { it.isNotBlank() } ?: return
        val forumName = ShortcutHelper.extractForumName(intent)?.takeIf { it.isNotBlank() }
        shortcutToken++
        pendingShortcut = ShortcutLaunch(fid = fid, forumName = forumName, token = shortcutToken)
    }
}
