package io.github.jzadl.betterglasses

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.jzadl.betterglasses.ui.BetterGlassesRoot
import io.github.jzadl.betterglasses.ui.MainViewModel
import io.github.jzadl.betterglasses.ui.theme.BetterGlassesTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as BetterGlassesApp).container
        setContent {
            val viewModel: MainViewModel = viewModel(factory = MainViewModel.factory(container))
            val state by viewModel.state.collectAsStateWithLifecycle()
            BetterGlassesTheme(settings = state.settings) {
                BetterGlassesRoot(viewModel = viewModel, state = state)
            }
        }
    }
}
