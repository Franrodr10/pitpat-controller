package io.github.franrodr10.entrenos.motor

/** Lo que pone el botón: qué va a pasar al tocarlo, no un «Aceptar» a secas. */
val Cambio.boton: String get() = when (this) {
    is Cambio.Pasos -> if (mas > 0) "Andar más" else "Andar menos"
    Cambio.Seguir -> "Probar dos semanas"
    is Cambio.Carbohidrato -> if (entreno + descanso > 0) "Sumar una mano" else "Quitar una mano"
    Cambio.Mantenimiento -> "Pasar a mantenimiento"
    is Cambio.Suavizar -> "Hacerla suave"
    is Cambio.Quitar -> "Quitarla"
    is Cambio.Evitar, is Cambio.Consultar -> "Cambiar mis sesiones"
    is Cambio.AnadirBjj -> "Añadir el BJJ"
}

/** Lo que dice la app cuando ya está hecho. */
val Cambio.hecho: String get() = when (this) {
    is Cambio.Pasos -> "Objetivo de pasos cambiado."
    Cambio.Seguir -> "Todo sigue igual dos semanas."
    is Cambio.Carbohidrato -> if (entreno + descanso > 0) "Una mano más, ya está en tu plan." else "Una mano menos, ya está en tu plan."
    Cambio.Mantenimiento -> "Ya estás en mantenimiento."
    is Cambio.Suavizar -> "Sesión cambiada a suave."
    is Cambio.Quitar -> "Sesión quitada de la semana."
    is Cambio.Evitar, is Cambio.Consultar -> "Dos semanas cambiadas para cuidarte."
    is Cambio.AnadirBjj -> "BJJ añadido a la semana."
}
