package com.copyimage.share

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModelProvider
import com.copyimage.share.ui.ClipboardApp
import com.copyimage.share.ui.ClipboardViewModel

class MainActivity : ComponentActivity() {
    private val model by viewModels<ClipboardViewModel> {
        ViewModelProvider.AndroidViewModelFactory(application)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model.trace("ui_open")
        setContent { ClipboardApp(model) }
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }
}
