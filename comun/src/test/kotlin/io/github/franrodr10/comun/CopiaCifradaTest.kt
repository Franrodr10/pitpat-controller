package io.github.franrodr10.comun

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class CopiaCifradaTest {
    private val texto = "{\"peso\": 90.5, \"nota\": \"ñandú\"}".repeat(50)

    @Test fun `vuelve igual con su contrasena`() = assertEquals(texto, CopiaCifrada.descifrar(CopiaCifrada.cifrar(texto, "una clave larga"), "una clave larga"))

    @Test fun `no se abre con otra ni si se toca un byte`() {
        val datos = CopiaCifrada.cifrar(texto, "una clave larga")
        assertFailsWith<CopiaCifrada.ContrasenaIncorrecta> { CopiaCifrada.descifrar(datos, "otra clave larga") }
        datos[datos.size - 20] = (datos[datos.size - 20] + 1).toByte()
        assertFailsWith<CopiaCifrada.ContrasenaIncorrecta> { CopiaCifrada.descifrar(datos, "una clave larga") }
    }

    @Test fun `no deja ver el contenido ni repite el resultado`() {
        val a = CopiaCifrada.cifrar(texto, "una clave larga")
        assertFalse("peso" in a.decodeToString()); assertFalse(a.contentEquals(CopiaCifrada.cifrar(texto, "una clave larga")))
    }

    @Test fun `rechaza otros archivos y contrasenas cortas`() {
        assertFailsWith<IllegalArgumentException> { CopiaCifrada.descifrar("hola".toByteArray(), "una clave larga") }
        assertFailsWith<IllegalArgumentException> { CopiaCifrada.cifrar(texto, "corta") }
    }
}
