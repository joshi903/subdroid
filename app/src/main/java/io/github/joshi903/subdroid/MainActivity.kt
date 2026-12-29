package io.github.joshi903.subdroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.joshi903.subdroid.ui.ConnectScreen
import io.github.joshi903.subdroid.ui.Shell
import io.github.joshi903.subdroid.ui.SubdroidTheme

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        app.downloads.resume()
        app.updates.checkDaily()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            SubdroidTheme {
                if (app.api == null) ConnectScreen() else Shell()
            }
        }
    }
}
