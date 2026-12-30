package fr.bajou.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import fr.bajou.app.ui.App
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.RoomPictures

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RoomPictures.prepare(resources)
        val services = (application as MainApplication).services
        setContent { AppTheme { App(services) } }
    }
}
