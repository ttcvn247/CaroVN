package com.caro.vn.data.learning

import com.caro.vn.domain.ai.InMemoryExperienceBook
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import java.io.File

/**
 * Lưu trữ cục bộ lịch sử ván đấu (JSONL Telemetry Queue) và bảng kinh nghiệm AI (Experience Book)
 * sẵn sàng đồng bộ lên Cloud Backend (Supabase / Firebase / Cloudflare R2) cho pipeline tự học toàn cầu.
 */
class MatchTelemetryStore(
    private val storageDir: File
) {
    private val telemetryFile = File(storageDir, "match_telemetry.jsonl")
    private val experienceBookFile = File(storageDir, "experience_book.txt")
    private val verifiedCloudBookFile = File(storageDir, "verified_cloud_book.txt")
    private val activeModelFile = File(storageDir, "caro_vn_active.tflite")
    private val activeModelVersionFile = File(storageDir, "active_model_version.txt")

    init {
        if (!storageDir.exists()) {
            storageDir.mkdirs()
        }
    }

    fun loadExperienceBook(book: InMemoryExperienceBook) {
        runCatching {
            if (experienceBookFile.exists()) {
                book.loadBiases(experienceBookFile.readText(Charsets.UTF_8))
            }
            if (verifiedCloudBookFile.exists()) {
                verifiedCloudBookFile.readLines(Charsets.UTF_8).forEach { line ->
                    val parts = line.trim().split('|')
                    if (parts.size == 3) {
                        val hash = parts[0].toLongOrNull() ?: return@forEach
                        val row = parts[1].toIntOrNull() ?: return@forEach
                        val col = parts[2].toIntOrNull() ?: return@forEach
                        book.putVerifiedBestMove(hash, Cell(row, col))
                    }
                }
            }
        }
    }

    fun saveExperienceBook(book: InMemoryExperienceBook) {
        runCatching {
            experienceBookFile.writeText(book.serializeBiases(), Charsets.UTF_8)
        }
    }

    fun saveVerifiedCloudBook(serialized: String) {
        runCatching {
            verifiedCloudBookFile.writeText(serialized, Charsets.UTF_8)
        }
    }

    fun readPendingMatchLines(): List<String> {
        return runCatching {
            if (!telemetryFile.exists()) emptyList()
            else telemetryFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun clearPendingMatches() {
        runCatching {
            if (telemetryFile.exists()) {
                telemetryFile.writeText("", Charsets.UTF_8)
            }
        }
    }

    fun getActiveModelFile(): File = activeModelFile

    fun getTempModelFile(): File = File(storageDir, "caro_vn_downloading.tmp")

    fun getActiveModelVersion(): String? {
        return runCatching {
            if (activeModelVersionFile.exists()) {
                activeModelVersionFile.readText(Charsets.UTF_8).trim().ifBlank { null }
            } else {
                null
            }
        }.getOrNull()
    }

    fun saveActiveModelVersion(version: String) {
        runCatching {
            activeModelVersionFile.writeText(version, Charsets.UTF_8)
        }
    }

    /**
     * Ghi nhận 1 ván đấu hoàn chỉnh vào hàng đợi JSONL cục bộ để đồng bộ lên Cloud GPU Training Lake.
     */
    fun appendCompletedMatch(
        boardSize: Int,
        blockTwoEndsNoWin: Boolean,
        difficulty: Difficulty,
        aiPlayer: Player,
        winner: Player?,
        moves: List<Pair<Cell, Player>>
    ) {
        if (moves.isEmpty()) return
        runCatching {
            val movesJson = moves.joinToString(prefix = "[", postfix = "]") { (cell, player) ->
                "\"${player.name}:${cell.row},${cell.col}\""
            }
            val line = buildString {
                append("{")
                append("\"ts\":").append(System.currentTimeMillis()).append(',')
                append("\"size\":").append(boardSize).append(',')
                append("\"vnRule\":").append(blockTwoEndsNoWin).append(',')
                append("\"diff\":\"").append(difficulty.name).append("\",")
                append("\"ai\":\"").append(aiPlayer.name).append("\",")
                append("\"winner\":\"").append(winner?.name ?: "DRAW").append("\",")
                append("\"moves\":").append(movesJson)
                append("}\n")
            }
            telemetryFile.appendText(line, Charsets.UTF_8)
        }
    }
}
