package org.printscript.service.streams

import org.junit.jupiter.api.Test
import org.printscript.service.execute.ExecutionService
import org.printscript.service.format.FormattingService
import org.printscript.service.lint.LintingService
import org.springframework.data.redis.connection.stream.RecordId
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.jsonMapper
import tools.jackson.module.kotlin.kotlinModule
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WorkerHandlersTest {
    private val objectMapper: ObjectMapper = jsonMapper { addModule(kotlinModule()) }

    private class FakeProducer : StreamProducer {
        val published = mutableListOf<Pair<String, Any>>()

        override fun publish(
            stream: String,
            payload: Any,
        ): RecordId {
            published.add(stream to payload)
            return RecordId.of("1-0")
        }
    }

    @Test
    fun `lint worker publishes warnings with custom rules`() {
        val producer = FakeProducer()
        val handler = LintWorkerHandler(LintingService(), producer, objectMapper, RecordingTraceContext())
        val msg =
            LintRequestMessage(
                jobId = UUID.randomUUID(),
                userId = "u1",
                snippetId = UUID.randomUUID(),
                snippetVersion = Instant.now(),
                language = "printscript",
                version = "1.0",
                content = "let my_var: number = 1;\nprintln(1);",
                rules = mapOf("identifier_format" to "camel case"),
            )

        handler.handle(objectMapper.writeValueAsString(msg))

        assertEquals(1, producer.published.size)
        val (stream, result) = producer.published.first()
        assertEquals(StreamNames.LINT_RESULTS, stream)
        val lintRes = result as LintResultMessage
        assertEquals(1, lintRes.warnings.size)
        assertTrue(lintRes.errors.isEmpty())
    }

    @Test
    fun `lint worker with empty rules disables all lint rules`() {
        val producer = FakeProducer()
        val handler = LintWorkerHandler(LintingService(), producer, objectMapper, RecordingTraceContext())
        val msg =
            LintRequestMessage(
                jobId = UUID.randomUUID(),
                userId = "u1",
                snippetId = UUID.randomUUID(),
                snippetVersion = Instant.now(),
                language = "printscript",
                version = "1.0",
                content = "let my_var: number = 1;\nprintln(1 + 2);",
                rules = emptyMap(),
            )

        handler.handle(objectMapper.writeValueAsString(msg))

        val lintRes = producer.published.single().second as LintResultMessage
        assertTrue(lintRes.warnings.isEmpty())
        assertTrue(lintRes.errors.isEmpty())
    }

    // un mensaje sin el campo rules no puede apagar el linteo sin avisar: corren las predeterminadas,
    // como en POST /lintings
    @Test
    fun `lint worker without rules runs the default rules`() {
        val producer = FakeProducer()
        val handler = LintWorkerHandler(LintingService(), producer, objectMapper, RecordingTraceContext())
        // un mapa y no un LintRequestMessage: asi el campo rules directamente no viaja
        val payload =
            mapOf(
                "userId" to "u1",
                "snippetId" to UUID.randomUUID(),
                "snippetVersion" to Instant.now(),
                "language" to "printscript",
                "version" to "1.0",
                "content" to "let my_var: number = 1;\nprintln(1);",
            )

        handler.handle(objectMapper.writeValueAsString(payload))

        val lintRes = producer.published.single().second as LintResultMessage
        assertEquals(1, lintRes.warnings.size)
    }

    @Test
    fun `format worker publishes formatted content`() {
        val producer = FakeProducer()
        val handler = FormatWorkerHandler(FormattingService(), producer, objectMapper, RecordingTraceContext())
        val msg =
            FormatRequestMessage(
                jobId = UUID.randomUUID(),
                userId = "u1",
                snippetId = UUID.randomUUID(),
                snippetVersion = Instant.now(),
                language = "printscript",
                version = "1.0",
                content = "let x:number=5;",
                rules = mapOf("enforce-spacing-around-equals" to true),
            )

        handler.handle(objectMapper.writeValueAsString(msg))

        val (stream, result) = producer.published.first()
        assertEquals(StreamNames.FORMAT_RESULTS, stream)
        val formatRes = result as FormatResultMessage
        assertEquals("let x:number = 5;", formatRes.formattedContent?.trim())
    }

    @Test
    fun `test worker evaluates outputs and reports PASSED or FAILED`() {
        val producer = FakeProducer()
        val handler = TestWorkerHandler(ExecutionService(), producer, objectMapper, RecordingTraceContext())
        val snippetId = UUID.randomUUID()
        val testId = UUID.randomUUID()

        val passMsg =
            TestRequestMessage(
                userId = "u1",
                snippetId = snippetId,
                snippetVersion = Instant.now(),
                testId = testId,
                language = "printscript",
                version = "1.0",
                content = "let x: number = 5;\nprintln(x * 2);",
                inputs = emptyList(),
                expectedOutputs = listOf("10"),
            )
        handler.handle(objectMapper.writeValueAsString(passMsg))

        val (stream, result) = producer.published.first()
        assertEquals(StreamNames.TEST_RESULTS, stream)
        val testRes = result as TestResultMessage
        assertEquals("PASSED", testRes.status)
        assertEquals(listOf("10"), testRes.outputs)
    }

    // un test con menos inputs de los que pide el snippet tiene que quedar ERROR, aunque lo impreso
    // hasta ahi coincida con lo esperado
    @Test
    fun `test worker reports ERROR when the snippet runs out of inputs`() {
        val producer = FakeProducer()
        val handler = TestWorkerHandler(ExecutionService(), producer, objectMapper, RecordingTraceContext())
        val msg =
            TestRequestMessage(
                userId = "u1",
                snippetId = UUID.randomUUID(),
                snippetVersion = Instant.now(),
                testId = UUID.randomUUID(),
                language = "printscript",
                version = "1.1",
                content = "println(\"hola\");\nlet a: string = readInput(\"Name?\");",
                inputs = emptyList(),
                expectedOutputs = listOf("hola"),
            )

        handler.handle(objectMapper.writeValueAsString(msg))

        val testRes = producer.published.single().second as TestResultMessage
        assertEquals("ERROR", testRes.status)
        assertEquals(listOf("hola"), testRes.outputs)
    }

    // ADR-015: con los ids como atributos, en New Relic se pueden buscar las trazas de un snippet o de un job
    @Test
    fun `a worker tags its transaction with the ids of the message it handles`() {
        val tracing = RecordingTraceContext()
        val handler = FormatWorkerHandler(FormattingService(), FakeProducer(), objectMapper, tracing)
        val snippetId = UUID.randomUUID()
        val jobId = UUID.randomUUID()
        val msg =
            FormatRequestMessage(
                jobId = jobId,
                userId = "u1",
                snippetId = snippetId,
                snippetVersion = Instant.now(),
                language = "printscript",
                version = "1.0",
                content = "let x:number=5;",
            )

        handler.handle(objectMapper.writeValueAsString(msg))

        val attributes = tracing.attributes.single()
        assertEquals(snippetId, attributes["snippetId"])
        assertEquals(jobId, attributes["jobId"])
    }
}
