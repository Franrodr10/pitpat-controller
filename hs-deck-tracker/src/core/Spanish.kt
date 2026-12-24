package com.tabernatracker.app.core

/**
 * HS Deck Tracker espera en español textos que el juego no usa: busca «Fin de turno» y «Turno enemigo», y el botón pone «LISTO» y
 * «ESPERANDO» (GAMEPLAY.txt). Sin ellos no ve los turnos ni lo que juega el rival. Aquí se le cambian por los que entiende.
 * El inglés se deja como está.
 */
object Spanish {
    private val enemy = listOf("esperan", "sperand", "perando")
    private val header = listOf("eligeuna", "descubre", "eleccionpara")
    private val classes = mapOf(
        "maga" to "Mago", "bruja" to "Brujo", "picara" to "Pícaro", "sacerdotisa" to "Sacerdote", "guerrera" to "Guerrero",
        "cazadora" to "Cazador", "cazadora de demonios" to "Cazador de demonios", "chamana" to "Chamán",
    )

    /** El texto que hay que darle en lugar de este, o nulo si vale tal cual. [board]: la línea con las medidas de [ScreenRegions.toBoard]. */
    fun fix(board: OcrLine): String? {
        val text = CardNameIndex.normalize(board.text)
        val tight = text.replace(" ", "")
        if (tight.length < 4 || tight.length > 60) return null
        if (ScreenRegions.isTurnButton(board) && tight.length <= 12) {
            if (enemy.any { it in tight } || CardNameIndex.similarity(tight, "esperando") >= 0.7) return "Turno enemigo"
            if ("listo" in tight || CardNameIndex.similarity(tight, "listo") >= 0.6) return "Fin de turno"
        }
        if (ScreenRegions.isBanner(board) && text != "tu turno" && CardNameIndex.similarity(tight, "tuturno") >= 0.85) return "Tu turno"
        if (ScreenRegions.isResult(board) && text != "victoria" && text != "derrota" && text != "empate") {
            if (tight == "hasganado" || tight.length <= 10 && CardNameIndex.similarity(tight, "victoria") >= 0.85) return "Victoria"
            if (tight == "hasperdido" || tight.length <= 9 && CardNameIndex.similarity(tight, "derrota") >= 0.85) return "Derrota"
        }
        if (ScreenRegions.isPlayerLabel(board)) classes[text]?.let { return it }
        if (ScreenRegions.isHeader(board) && text != "elige una" && header.any { tight.startsWith(it) } && tight.length <= 40) return "Elige una"
        if (text != "la moneda" && (tight == "lamoneda" || tight == "tienesunacartamas" || tight == "obtienesunacartaadicional")) return "La moneda"
        if (text != "mano inicial" && tight == "manoinicial") return "Mano inicial"
        return null
    }
}
