package com.inknote

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.inknote.ui.EditorScreen
import com.inknote.ui.HomeScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )
        setContent { InkNoteApp() }
    }
}

private val Light = lightColorScheme(
    primary = Color(0xFF3F5EA8),
    secondary = Color(0xFF5B6B8C),
    background = Color(0xFFF4F5F8),
    surface = Color(0xFFFFFFFF)
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9DB4F0),
    secondary = Color(0xFFA9B6CE),
    background = Color(0xFF14161A),
    surface = Color(0xFF1D2026)
)

@Composable
fun InkNoteApp() {
    val dark = isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) Dark else Light) {
        Surface(modifier = Modifier, color = MaterialTheme.colorScheme.background) {
            var openPageId by remember { mutableStateOf<String?>(null) }
            var currentFolder by remember { mutableStateOf<String?>(null) }

            val pageId = openPageId
            if (pageId == null) {
                HomeScreen(
                    folderId = currentFolder,
                    onNavigateFolder = { currentFolder = it },
                    onOpenPage = { openPageId = it }
                )
            } else {
                BackHandler { openPageId = null }
                EditorScreen(pageId = pageId, onBack = { openPageId = null })
            }
        }
    }
}
