package com.asistvoz.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.asistvoz.app.ui.MainScreen
import com.asistvoz.app.ui.MainViewModel
import com.asistvoz.app.ui.theme.AsistVozTheme
import com.asistvoz.app.ui.theme.ThemeColorRepository

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeColorRepository.initialize(applicationContext)
        setContent {
            AsistVozTheme {
                MainScreen(viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // El usuario pudo volver de los ajustes de batería, permisos, overlay o accesibilidad.
        viewModel.refreshBatteryOptimization()
        viewModel.refreshAccessibilityStatus()
        viewModel.refreshFloatingBubbleState()
    }
}
