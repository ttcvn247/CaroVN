package com.caro.vn

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.caro.vn.data.learning.LiteRtCaroEvaluator
import com.caro.vn.data.learning.MatchTelemetryStore
import com.caro.vn.data.learning.SupabaseCloudLearningClient
import com.caro.vn.data.learning.SupabaseLearningConfig
import com.caro.vn.domain.ai.InMemoryExperienceBook
import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.WinResult
import com.caro.vn.presentation.game.GameScreen
import com.caro.vn.presentation.game.GameViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hideSystemNavigationBar()

        val config = CaroRuleConfig()
        val telemetryStore = MatchTelemetryStore(File(filesDir, "caro_learning"))
        val experienceBook = InMemoryExperienceBook(config.boardSize).also {
            telemetryStore.loadExperienceBook(it)
        }
        val neuralEvaluator = LiteRtCaroEvaluator(config.boardSize).also { eval ->
            val cachedVersion = telemetryStore.getActiveModelVersion()
            if (cachedVersion != null) {
                eval.loadFromFile(telemetryStore.getActiveModelFile(), cachedVersion)
            }
        }

        // Điền Supabase Project URL & Publishable Key để bật đồng bộ tự học toàn cầu
        val supabaseClient = SupabaseCloudLearningClient(
            SupabaseLearningConfig(
                projectUrl = "https://laejmgmqspbpxeuzewds.supabase.co",
                anonKey = "sb_publishable_OVVCSLf_lbvQj8o63bT_Nw_gMQd_26d"
            )
        )

        val viewModelFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return GameViewModel(
                    config = config,
                    experienceBook = experienceBook,
                    neuralEvaluator = neuralEvaluator,
                    onMatchFinished = { finalState ->
                        val winner = (finalState.winResult as? WinResult.Win)?.winner
                        val moves = finalState.moveHistory.map { it.cell to it.player }
                        lifecycleScope.launch(Dispatchers.IO) {
                            telemetryStore.saveExperienceBook(experienceBook)
                            telemetryStore.appendCompletedMatch(
                                boardSize = finalState.boardSize,
                                blockTwoEndsNoWin = finalState.blockTwoEndsNoWin,
                                difficulty = finalState.difficulty,
                                aiPlayer = finalState.aiPlayer,
                                winner = winner,
                                moves = moves
                            )
                            supabaseClient.uploadPendingMatches(telemetryStore)
                        }
                    }
                ) as T
            }
        }

        setContent {
            val gameViewModel: GameViewModel = viewModel(factory = viewModelFactory)

            // Đồng bộ nền: Global Verified Book + Model LiteRT OTA + đẩy các ván đang chờ
            androidx.compose.runtime.LaunchedEffect(Unit) {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    supabaseClient.syncGlobalBook(
                        boardSize = config.boardSize,
                        blockTwoEndsNoWin = config.blockTwoEndsNoWin,
                        book = experienceBook,
                        store = telemetryStore
                    )
                    supabaseClient.syncActiveNeuralModel(
                        boardSize = config.boardSize,
                        store = telemetryStore,
                        onModelReady = { modelFile, version ->
                            if (neuralEvaluator.loadFromFile(modelFile, version)) {
                                gameViewModel.onNeuralModelUpdated(version)
                            }
                        }
                    )
                    supabaseClient.uploadPendingMatches(telemetryStore)
                }
            }

            GameScreen(viewModel = gameViewModel)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemNavigationBar()
        }
    }

    private fun hideSystemNavigationBar() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.navigationBars())
    }
}