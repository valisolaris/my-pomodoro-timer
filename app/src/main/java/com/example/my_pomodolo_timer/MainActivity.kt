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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.my_pomodolo_timer.timer.AlarmPlayer
import com.example.my_pomodolo_timer.timer.TimerPhase
import com.example.my_pomodolo_timer.timer.TimerViewModel
import com.example.my_pomodolo_timer.ui.TimerScreen
import com.example.my_pomodolo_timer.ui.theme.MypomodolotimerTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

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
                val lifecycle = this@MainActivity.lifecycle

                // 動作中のみ画面をスリープさせない(常時表示)
                KeepScreenOn(enabled = state.phase == TimerPhase.RUNNING)

                // ステップ切替・完了イベントでアラーム音を鳴らし、画面を一瞬フラッシュさせる
                val context = LocalContext.current
                val alarmPlayer = remember { AlarmPlayer(context) }
                DisposableEffect(alarmPlayer) {
                    onDispose { alarmPlayer.release() }
                }
                var flashSignal by remember { mutableIntStateOf(0) }
                // ライフサイクル(STARTED)に連動して、イベント購読とtickをまとめて制御する。
                // 復帰直後のcatch-up(背面中に過ぎた境界)はViewModel側で鳴らさないため、emitは
                // 購読が安定しているフォアグラウンドのリアルタイム境界のみ。購読開始順のレースは起きない。
                // 背面(STOPPED)に回ったらブロックごとキャンセルされ、tickを止め、鳴っている最中のアラームも止める。
                LaunchedEffect(viewModel, lifecycle, alarmPlayer) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        launch {
                            viewModel.events.collect {
                                alarmPlayer.play()
                                flashSignal++
                            }
                        }
                        viewModel.onForeground()
                        try {
                            awaitCancellation()
                        } finally {
                            viewModel.onBackground()
                            alarmPlayer.stop()
                        }
                    }
                }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    TimerScreen(
                        state = state,
                        onStart = viewModel::start,
                        onPause = viewModel::pause,
                        onReset = viewModel::reset,
                        onSkip = viewModel::skip,
                        flashSignal = flashSignal,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }
}

/** [enabled] の間だけ画面をスリープさせない。Composableの破棄時にも確実に解除する。 */
@Composable
private fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}
