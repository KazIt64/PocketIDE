package com.pocketcode.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.pocketcode.app.preview.PreviewService
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.shortcuts.ShortcutDispatcher
import com.pocketcode.app.ui.shell.PocketRoot

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.factory((application as PocketApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handlePreviewIntent(intent)
        setContent { PocketRoot(viewModel) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePreviewIntent(intent)
    }

    private fun handlePreviewIntent(intent: Intent?) {
        if (intent?.action == PreviewService.ACTION_OPEN_PREVIEW) {
            viewModel.showPreviewUi()
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForeground()
    }

    override fun onStop() {
        viewModel.onAppBackground()
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Hardware Escape mirrors the Back gesture for overlays / drawer / find bar.
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.repeatCount == 0) {
            if (viewModel.handleEscape()) return true
        }
        // Tab accepts the inline suggestion when one is showing; otherwise Sora handles it.
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_TAB && event.repeatCount == 0) {
            val meta = event.metaState
            val modifiers = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_CTRL_RIGHT_ON or
                KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON or
                KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_RIGHT_ON or
                KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON or KeyEvent.META_META_RIGHT_ON
            if ((meta and modifiers) == 0 && viewModel.handleTab()) return true
        }
        val combo = ShortcutDispatcher.match(event.keyCode, event.metaState, event.action, event.repeatCount)
        if (combo != null && viewModel.dispatchShortcut(combo.keyCode, combo.ctrl, combo.shift, combo.alt)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
