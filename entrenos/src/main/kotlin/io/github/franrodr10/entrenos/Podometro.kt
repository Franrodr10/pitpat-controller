package io.github.franrodr10.entrenos

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.AggregateRecordsGroupedByPeriodResponse
import android.health.connect.AggregateRecordsRequest
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.LocalTimeRangeFilter
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.StepsRecord
import android.os.Build
import android.os.OutcomeReceiver
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Lee los pasos de Health Connect, el sitio de Android donde los dejan Samsung Health, un reloj o el propio móvil.
 * Solo el total de cada día, solo lectura y solo con la app abierta. Cada vez que se abre se ponen al día todos los días desde la última,
 * así que no hace falta abrirla a diario para que no falte ninguno.
 */
object Podometro {
    const val PERMISO = "android.permission.health.READ_STEPS"
    /** Android no deja ver más atrás de treinta días desde que se da el permiso. */
    const val DIAS = 29L

    const val SAMSUNG = "com.sec.android.app.shealth"

    /** Los pasos de un día y la app que los contó; nula si es el total que junta Android. */
    data class Lectura(val pasos: Int, val fuente: String?)

    @get:ChecksSdkIntAtLeast(api = 34) val disponible get() = Build.VERSION.SDK_INT >= 34

    fun permitido(contexto: Context): Boolean = disponible && ContextCompat.checkSelfPermission(contexto, PERMISO) == PackageManager.PERMISSION_GRANTED

    /**
     * Los últimos [dias]. Nulo si no se puede leer ahora; los días sin datos no salen.
     * Manda el número de Samsung Health, para que coincida con lo que se ve allí. Si no los está pasando, o se ha quedado muy atrás,
     * vale lo más alto entre lo que apuntó cada app y el total de Android. Nunca se suman dos fuentes.
     */
    suspend fun leer(contexto: Context, hoy: LocalDate, dias: Long = DIAS): Map<LocalDate, Lectura>? {
        if (!disponible || !permitido(contexto)) return null
        val desde = hoy.minusDays(dias)
        return try { totales(contexto, desde, hoy).let { t -> apuntes(contexto, desde, hoy).let { a -> (t.keys + a.keys).associateWith { elegir(t[it], a[it].orEmpty()) } } } } catch (_: HealthConnectException) { null } catch (_: SecurityException) { null } catch (_: IllegalStateException) { null }
    }

    internal fun elegir(total: Int?, apuntes: Map<String, Int>): Lectura {
        val (app, suyo) = apuntes.entries.maxByOrNull { it.value }?.toPair() ?: (null to 0); val alto = maxOf(total ?: 0, suyo)
        val samsung = apuntes[SAMSUNG] ?: 0
        return if (samsung > 0 && samsung >= alto * 0.8) Lectura(samsung, SAMSUNG) else Lectura(alto, app.takeIf { suyo == alto })
    }

    @RequiresApi(34)
    internal suspend fun totales(contexto: Context, desde: LocalDate, hasta: LocalDate): Map<LocalDate, Int> {
        val gestor = contexto.getSystemService(HealthConnectManager::class.java) ?: return emptyMap()
        val rango = LocalTimeRangeFilter.Builder().setStartTime(desde.atStartOfDay()).setEndTime(hasta.plusDays(1).atStartOfDay()).build()
        val peticion = AggregateRecordsRequest.Builder<Long>(rango).addAggregationType(StepsRecord.STEPS_COUNT_TOTAL).build()
        val dias: List<AggregateRecordsGroupedByPeriodResponse<Long>> = suspendCancellableCoroutine { c ->
            gestor.aggregateGroupByPeriod(peticion, Period.ofDays(1), contexto.mainExecutor, object : OutcomeReceiver<List<AggregateRecordsGroupedByPeriodResponse<Long>>, HealthConnectException> {
                override fun onResult(r: List<AggregateRecordsGroupedByPeriodResponse<Long>>) { c.resume(r) }
                override fun onError(e: HealthConnectException) { c.resumeWithException(e) }
            })
        }
        return dias.mapNotNull { d -> d.get(StepsRecord.STEPS_COUNT_TOTAL)?.takeIf { it > 0 }?.let { d.startTime.toLocalDate() to it.toInt() } }.toMap()
    }

    /** Lo que apuntó cada app, cada día. */
    @RequiresApi(34)
    internal suspend fun apuntes(contexto: Context, desde: LocalDate, hasta: LocalDate): Map<LocalDate, Map<String, Int>> {
        val gestor = contexto.getSystemService(HealthConnectManager::class.java) ?: return emptyMap()
        val zona = ZoneId.systemDefault(); val suma = mutableMapOf<Pair<LocalDate, String>, Long>()
        val rango = TimeInstantRangeFilter.Builder().setStartTime(desde.atStartOfDay(zona).toInstant()).setEndTime(hasta.plusDays(1).atStartOfDay(zona).toInstant()).build()
        var pagina = -1L
        do {
            val peticion = ReadRecordsRequestUsingFilters.Builder(StepsRecord::class.java).setTimeRangeFilter(rango).setPageSize(5000).apply { if (pagina != -1L) setPageToken(pagina) }.build()
            val r: ReadRecordsResponse<StepsRecord> = suspendCancellableCoroutine { c ->
                gestor.readRecords(peticion, contexto.mainExecutor, object : OutcomeReceiver<ReadRecordsResponse<StepsRecord>, HealthConnectException> {
                    override fun onResult(r: ReadRecordsResponse<StepsRecord>) { c.resume(r) }
                    override fun onError(e: HealthConnectException) { c.resumeWithException(e) }
                })
            }
            r.records.forEach { x -> suma.merge(x.startTime.atZone(zona).toLocalDate() to x.metadata.dataOrigin.packageName.orEmpty(), x.count, Long::plus) }
            pagina = r.nextPageToken
        } while (pagina != -1L)
        return suma.entries.filter { it.value > 0 }.groupBy({ it.key.first }, { it.key.second to it.value.toInt() }).mapValues { it.value.toMap() }
    }
}
