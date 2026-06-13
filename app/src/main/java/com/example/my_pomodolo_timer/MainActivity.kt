package com.example.my_pomodolo_timer

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.my_pomodolo_timer.timer.TimerViewModel
import com.example.my_pomodolo_timer.ui.TimerScreen
import com.example.my_pomodolo_timer.ui.theme.MypomodolotimerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // アプリはダーク固定なので、システム設定に関わらずステータスバーを明るいアイコンにする
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            MypomodolotimerTheme {
                val viewModel: TimerViewModel = viewModel()
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    TimerScreen(
                        state = state,
                        onStart = viewModel::start,
                        onPause = viewModel::pause,
                        onReset = viewModel::reset,
                        onSkip = viewModel::skip,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }
}
