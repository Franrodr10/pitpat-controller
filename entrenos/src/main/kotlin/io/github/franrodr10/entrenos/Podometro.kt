package io.github.franrodr10.entrenos

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.AggregateRecordsGroupedByPeriodResponse
import android.health.connect.AggregateRecordsRequest
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.LocalTimeRangeFilter
import android.health.connect.datatypes.StepsRecord
import android.os.Build
import android.os.OutcomeReceiver
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.LocalDate
import java.time.Period
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Lee los pasos de Health Connect, el sitio de Android donde los dejan Samsung Health, un reloj o el propio móvil.
 * Solo el total de cada día, solo lectura y solo con la app abierta. Si hay varias fuentes, Android se encarga de no contar dos veces.
 */
object Podometro {
    const val PERMISO = "android.permission.health.READ_STEPS"
    /** Android no deja ver más atrás de treinta días desde que se da el permiso. */
    private const val DIAS = 29L

    @get:ChecksSdkIntAtLeast(api = 34) val disponible get() = Build.VERSION.SDK_INT >= 34

    fun permitido(contexto: Context): Boolean = disponible && ContextCompat.checkSelfPermission(contexto, PERMISO) == PackageManager.PERMISSION_GRANTED

    /** Nulo si no se puede leer ahora; los días sin datos no salen. */
    suspend fun leer(contexto: Context, hoy: LocalDate): Map<LocalDate, Int>? {
        if (!disponible || !permitido(contexto)) return null
        return try { pedir(contexto, hoy.minusDays(DIAS), hoy) } catch (_: HealthConnectException) { null } catch (_: SecurityException) { null } catch (_: IllegalStateException) { null }
    }

    @RequiresApi(34)
    private suspend fun pedir(contexto: Context, desde: LocalDate, hasta: LocalDate): Map<LocalDate, Int>? {
        val gestor = contexto.getSystemService(HealthConnectManager::class.java) ?: return null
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
}
