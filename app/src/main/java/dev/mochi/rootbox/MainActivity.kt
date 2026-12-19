package dev.mochi.rootbox

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.mutableIntStateOf
import dev.mochi.rootbox.core.KeyboxExpiryReminder
import dev.mochi.rootbox.i18n.I18n
import ui.feice.mochi.utils.mochiEnableEdgeToEdge

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    /** 外部入口（到期提醒通知）请求切换的底部标签；-1 表示没有请求。 */
    private val requestedTab = mutableIntStateOf(-1)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(I18n.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestedTab.intValue = tabFromIntent(intent)
        viewModel.syncLocaleStateIfNeeded()
        setContent { RootToolboxApp(viewModel, requestedTab) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedTab.intValue = tabFromIntent(intent)
    }

    private fun tabFromIntent(intent: Intent?): Int =
        if (intent?.getBooleanExtra(KeyboxExpiryReminder.EXTRA_OPEN_KEYS, false) == true) 1 else -1
}
