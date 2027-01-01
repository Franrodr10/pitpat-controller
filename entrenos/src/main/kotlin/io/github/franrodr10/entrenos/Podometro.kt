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
 * Solo el total de cada día, solo lectura y solo con la app abierta. Si hay varias fuentes, Android se encarga de no contar dos veces.
 */
object Podometro {
    const val PERMISO = "android.permission.health.READ_STEPS"
    /** Android no deja ver más atrás de treinta días desde que se da el permiso. */
    const val DIAS = 29L

    @get:ChecksSdkIntAtLeast(api = 34) val disponible get() = Build.VERSION.SDK_INT >= 34

    fun permitido(contexto: Context): Boolean = disponible && ContextCompat.checkSelfPermission(contexto, PERMISO) == PackageManager.PERMISSION_GRANTED

    /**
     * Los últimos [dias]. Nulo si no se puede leer ahora; los días sin datos no salen.
     * Los totales de Android dejan fuera a las apps que no están en su lista de prioridad, así que se comparan con lo que apuntó cada una
     * y vale lo más alto: nunca se suman dos fuentes.
     */
    suspend fun leer(contexto: Context, hoy: LocalDate, dias: Long = DIAS): Map<LocalDate, Int>? {
        if (!disponible || !permitido(contexto)) return null
        val desde = hoy.minusDays(dias)
        return try { totales(contexto, desde, hoy).let { t -> apuntes(contexto, desde, hoy).let { a -> (t.keys + a.keys).associateWith { maxOf(t[it] ?: 0, a[it] ?: 0) } } } } catch (_: HealthConnectException) { null } catch (_: SecurityException) { null } catch (_: IllegalStateException) { null }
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

    /** Suma lo que apuntó cada app y se queda, cada día, con la que más contó: así el móvil y el reloj no se suman dos veces. */
    @RequiresApi(34)
    internal suspend fun apuntes(contexto: Context, desde: LocalDate, hasta: LocalDate): Map<LocalDate, Int> {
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
        return suma.entries.groupBy({ it.key.first }, { it.value }).mapValues { (_, n) -> n.max().toInt() }.filterValues { it > 0 }
    }
}
