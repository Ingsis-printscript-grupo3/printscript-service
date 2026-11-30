package org.printscript.service.streams

import org.springframework.data.redis.connection.stream.RecordId
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

interface StreamProducer {
    fun publish(
        stream: String,
        payload: Any,
    ): RecordId?
}

@Component
class RedisStreamProducer(
    private val redis: StringRedisTemplate,
    private val objectMapper: ObjectMapper,
    private val traceContext: TraceContext,
) : StreamProducer {
    // los campos de la traza van al lado de payload, no adentro: un consumidor que solo lee payload los ignora
    override fun publish(
        stream: String,
        payload: Any,
    ): RecordId? {
        val json = if (payload is String) payload else objectMapper.writeValueAsString(payload)
        val fields = traceContext.outgoingFields() + ("payload" to json)
        return redis.opsForStream<String, String>().add(stream, fields)
    }
}
