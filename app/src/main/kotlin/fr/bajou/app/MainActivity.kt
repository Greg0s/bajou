package fr.bajou.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import fr.bajou.app.ui.App
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.Curtain
import fr.bajou.app.ui.RoomPictures

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        base.languageChange()?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RoomPictures.prepare(resources)
        val services = (application as MainApplication).services
        // After a turn of the phone, the app is already there: nothing to hide.
        val curtain = if (savedInstanceState == null) Curtain() else null
        if (curtain != null) splashScreen.setOnExitAnimationListener { picture ->
            val at = IntArray(2)
            val logo = picture.iconView?.also { it.getLocationInWindow(at) }
            curtain.takeOver(logo?.let { Rect(Offset(at[0].toFloat(), at[1].toFloat()), Size(it.width.toFloat(), it.height.toFloat())) })
            // The curtain is drawn at the same place before the picture goes.
            picture.postOnAnimation { picture.postOnAnimation(picture::remove) }
        }
        setContent { AppTheme { App(services, curtain) } }
    }
}
