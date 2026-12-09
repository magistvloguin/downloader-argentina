package ar.downloaderargentina.app

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uiMode = getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        val pm = packageManager
        val isTv = uiMode.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            pm.hasSystemFeature("android.software.leanback") ||
            !pm.hasSystemFeature("android.hardware.touchscreen")
        val store = Store(applicationContext)
        val downloads = Downloads.get(applicationContext)
        setContent { DownloaderApp(isTv, store, downloads) }
    }
}
