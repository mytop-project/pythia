package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.mytop.gaming.GameLauncher

internal class PythiaGameLauncher(private val connection: PythiaConnection) : GameLauncher<String, Answer> {
    override suspend fun launch(game: String): Answer = connection.call { playGame(game) }
}
