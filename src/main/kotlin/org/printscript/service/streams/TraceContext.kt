package org.printscript.service.streams

import com.newrelic.api.agent.ConcurrentHashMapHeaders
import com.newrelic.api.agent.HeaderType
import com.newrelic.api.agent.NewRelic
import com.newrelic.api.agent.Trace
import com.newrelic.api.agent.TransportType
import org.springframework.stereotype.Component
import java.util.UUID

// Propagacion de trazas New Relic via campos propios del mensaje Redis junto a payload (ADR-015).
interface TraceContext {
    // los campos que identifican la traza actual, para escribirlos en el mensaje. Vacio si no hay traza
    fun outgoingFields(): Map<String, String>

    // procesa un mensaje en una transaccion propia que continua la traza de quien lo publico
    fun <T> inMessageTransaction(
        stream: String,
        fields: Map<String, String>,
        block: () -> T,
    ): T

    // marca el error en la transaccion actual, para que cuente en el error rate del servicio
    fun noticeError(error: Throwable)

    // atributos de negocio en la transaccion actual (snippetId, jobId, testId), para buscar trazas por ellos
    fun addAttributes(attributes: Map<String, Any?>)
}

// Sin el agente de New Relic (local/tests), la API es no-op y el flujo sigue normal sin chequeos extra.
@Component
class NewRelicTraceContext : TraceContext {
    override fun outgoingFields(): Map<String, String> {
        val headers = ConcurrentHashMapHeaders.build(HeaderType.MESSAGE)
        NewRelic.getAgent().transaction.insertDistributedTraceHeaders(headers)
        return headers.mapCopy.mapValues { (_, values) -> values.first() }
    }

    // dispatcher = true inicia transaccion por mensaje fuera de HTTP; no puede ser inline para instrumentarlo.
    @Trace(dispatcher = true)
    override fun <T> inMessageTransaction(
        stream: String,
        fields: Map<String, String>,
        block: () -> T,
    ): T {
        NewRelic.setTransactionName(TRANSACTION_CATEGORY, "/$stream")
        val headers = ConcurrentHashMapHeaders.buildFromFlatMap(HeaderType.MESSAGE, fields)
        NewRelic.getAgent().transaction.acceptDistributedTraceHeaders(TransportType.Queue, headers)
        return block()
    }

    override fun noticeError(error: Throwable) = NewRelic.noticeError(error)

    override fun addAttributes(attributes: Map<String, Any?>) {
        attributes.forEach { (key, value) -> if (value != null) NewRelic.addCustomParameter(key, value.toString()) }
    }

    companion object {
        // la transaccion se ve en APM como OtherTransaction/RedisStream/<stream>
        private const val TRANSACTION_CATEGORY = "RedisStream"
    }
}

// Adjunta los IDs no nulos del mensaje como atributos de la transaccion para buscar trazas en New Relic.
fun TraceContext.addMessageIds(
    snippetId: UUID? = null,
    jobId: UUID? = null,
    testId: UUID? = null,
) = addAttributes(mapOf("snippetId" to snippetId, "jobId" to jobId, "testId" to testId))
