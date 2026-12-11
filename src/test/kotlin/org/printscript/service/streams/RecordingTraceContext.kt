package org.printscript.service.streams

import java.util.concurrent.CopyOnWriteArrayList

// Spy del agente de New Relic (que solo existe en Docker); mantener sincronizado con snippet-service.
class RecordingTraceContext(
    private val outgoing: Map<String, String> = emptyMap(),
) : TraceContext {
    data class Transaction(
        val stream: String,
        val fields: Map<String, String>,
    )

    // los tests del scheduler los leen desde otro hilo
    val transactions = CopyOnWriteArrayList<Transaction>()
    val errors = CopyOnWriteArrayList<Pair<Transaction?, Throwable>>()
    val attributes = CopyOnWriteArrayList<Map<String, Any?>>()

    // la transaccion abierta en este momento, null fuera de un mensaje
    @Volatile
    var active: Transaction? = null
        private set

    override fun outgoingFields(): Map<String, String> = outgoing

    override fun <T> inMessageTransaction(
        stream: String,
        fields: Map<String, String>,
        block: () -> T,
    ): T {
        val transaction = Transaction(stream, fields)
        transactions += transaction
        active = transaction
        try {
            return block()
        } finally {
            active = null
        }
    }

    override fun noticeError(error: Throwable) {
        errors += active to error
    }

    override fun addAttributes(attributes: Map<String, Any?>) {
        this.attributes += attributes
    }
}
