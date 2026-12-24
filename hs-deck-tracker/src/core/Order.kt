package com.tabernatracker.app.core

/**
 * Como compareBy(vararg) de Kotlin, pero sin su lambda interna: esa se compila con invokedynamic y Android no trae
 * LambdaMetafactory, así que fallaría en el móvil.
 */
internal fun <T> byKeys(vararg keys: (T) -> Comparable<*>?): Comparator<T> = object : Comparator<T> {
    override fun compare(a: T, b: T): Int = compareValuesBy(a, b, *keys)
}
