package com.gwaje.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.gwaje.app.ui.AppRoot
import com.gwaje.app.ui.AppTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme(vm.safeColors) { AppRoot(vm) } }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}
