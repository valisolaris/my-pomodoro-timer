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
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.my_pomodolo_timer.data.PresetRepository
import com.example.my_pomodolo_timer.presets.EditPresetViewModel
import com.example.my_pomodolo_timer.presets.PresetsViewModel
import com.example.my_pomodolo_timer.ui.EditPresetScreen
import com.example.my_pomodolo_timer.timer.TimerEvent
import com.example.my_pomodolo_timer.timer.TimerPhase
import com.example.my_pomodolo_timer.timer.TimerSound
import com.example.my_pomodolo_timer.timer.TimerSoundPlayer
import com.example.my_pomodolo_timer.timer.TimerViewModel
import com.example.my_pomodolo_timer.ui.PresetsScreen
import com.example.my_pomodolo_timer.ui.TimerScreen
import com.example.my_pomodolo_timer.ui.theme.MypomodolotimerTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

private object Routes {
    const val TIMER = "timer"
    const val PRESETS = "presets"

    /** 編集画面。presetId無し=新規。 */
    const val EDIT = "edit?${EditPresetViewModel.ARG_PRESET_ID}={${EditPresetViewModel.ARG_PRESET_ID}}"
    const val EDIT_NEW = "edit"
    fun editRoute(id: String) = "edit?${EditPresetViewModel.ARG_PRESET_ID}=$id"
}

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
                val context = LocalContext.current
                // DataStoreはプロセス単一。Activityスコープで1つ生成し各ViewModelのファクトリへ渡す
                val repository = remember { PresetRepository(context.applicationContext) }

                // タイマーVM・音・ライフサイクル連動はNavHostより上(Activityスコープ)に置く。
                // これによりプリセット画面へ遷移してもタイマーは動き続け、通知も途切れない
                val viewModel: TimerViewModel = viewModel(factory = TimerViewModel.factory(repository))
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val lifecycle = this@MainActivity.lifecycle

                // 動作中のみ画面をスリープさせない(常時表示)
                KeepScreenOn(enabled = state.phase == TimerPhase.RUNNING)

                // イベント種別に応じて合成音を鳴らし、切替/完了では画面も一瞬フラッシュさせる
                val player = remember { TimerSoundPlayer(context) }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                var flashSignal by remember { mutableIntStateOf(0) }
                // ライフサイクル(STARTED)に連動して、イベント購読とtickをまとめて制御する。
                // 復帰直後のcatch-up(背面中に過ぎた境界)はViewModel側で鳴らさないため、emitは
                // 購読が安定しているフォアグラウンドのリアルタイム境界のみ。購読開始順のレースは起きない。
                // 背面(STOPPED)に回ったらブロックごとキャンセルされ、tickを止め、鳴っている最中の音も止める。
                LaunchedEffect(viewModel, lifecycle, player) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        launch {
                            viewModel.events.collect { event ->
                                when (event) {
                                    // カウントダウンは音のみ(毎秒フラッシュは目障りなので出さない)
                                    TimerEvent.Countdown -> player.play(TimerSound.COUNTDOWN)
                                    TimerEvent.WorkFinished -> { player.play(TimerSound.WORK_END); flashSignal++ }
                                    TimerEvent.BreakFinished -> { player.play(TimerSound.BREAK_END); flashSignal++ }
                                    TimerEvent.Finished -> { player.play(TimerSound.FINISHED); flashSignal++ }
                                }
                            }
                        }
                        viewModel.onForeground()
                        try {
                            awaitCancellation()
                        } finally {
                            viewModel.onBackground()
                            player.stop()
                        }
                    }
                }

                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = Routes.TIMER) {
                    composable(Routes.TIMER) {
                        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                            TimerScreen(
                                state = state,
                                onStart = viewModel::start,
                                onPause = viewModel::pause,
                                onReset = viewModel::reset,
                                onSkip = viewModel::skip,
                                onOpenPresets = { navController.navigate(Routes.PRESETS) },
                                flashSignal = flashSignal,
                                modifier = Modifier.padding(innerPadding),
                            )
                        }
                    }
                    composable(Routes.PRESETS) {
                        val presetsViewModel: PresetsViewModel =
                            viewModel(factory = PresetsViewModel.factory(repository))
                        val presetsState by presetsViewModel.uiState.collectAsStateWithLifecycle()
                        PresetsScreen(
                            state = presetsState,
                            onSelect = { id ->
                                // 選択の永続化はActivityスコープのタイマーVMで行う(presets画面のpop後も中断されない)
                                viewModel.selectPreset(id)
                                navController.popBackStack()
                            },
                            onCreate = { navController.navigate(Routes.EDIT_NEW) },
                            onEdit = { id -> navController.navigate(Routes.editRoute(id)) },
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(
                        route = Routes.EDIT,
                        arguments = listOf(
                            navArgument(EditPresetViewModel.ARG_PRESET_ID) {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) {
                        val editViewModel: EditPresetViewModel =
                            viewModel(factory = EditPresetViewModel.factory(repository))
                        EditPresetScreen(
                            viewModel = editViewModel,
                            onDone = { navController.popBackStack() },
                            onBack = { navController.popBackStack() },
                        )
                    }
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
