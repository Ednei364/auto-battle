package br.abr

/** Posicoes do jogo (pixels) na faixa do jogo normalizada para 1080 de largura. Medidas no video do usuario. */
object Layout {
    val skillX = intArrayOf(373, 421, 468, 516)
    const val BARRA_Y = 466
    const val RECARGA_X = 560
    const val VEZ_X = 706            // icone de fugir: so aparece na sua vez
    const val HEROI_X = 35; const val HEROI_Y = 463   // retrato do heroi da vez (painel inferior esquerdo)
    const val CONTINUAR_X = 607; const val CONTINUAR_Y = 474
    const val ENVIAR_X = 746; const val ENVIAR_Y = 433
    /** pontos onde costumam estar os inimigos (testados em ordem ate o turno acabar) */
    val alvos = listOf(700 to 250, 850 to 150, 930 to 330, 770 to 340, 890 to 250, 960 to 200)
    const val LIM_VEZ = 28
    const val LIM_TELA = 20
    const val LIM_HEROI = 10
}
