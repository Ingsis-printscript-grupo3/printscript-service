package org.printscript.service.execute

import org.junit.jupiter.api.Test
import org.printscript.service.common.ErrorDetail
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExecutionServiceTest {
    private val execution = ExecutionService()

    private val greeting =
        """
        println("hola");
        let name: string = readInput("Name?");
        println("chau " + name);
        """.trimIndent()

    private fun run(
        content: String,
        inputs: List<String> = emptyList(),
    ): ExecuteResponse = execution.execute(ExecuteRequest("printscript", "1.1", content, inputs))

    @Test
    fun `running out of inputs reports the prompt it was waiting on`() {
        val res = run(greeting)

        assertTrue(res.waitingForInput)
        assertEquals("Name?", res.inputPrompt)
        assertEquals(listOf("hola"), res.outputs)
        // sigue habiendo un error, asi el worker de tests lo marca ERROR y no PASSED/FAILED
        assertEquals(listOf(ErrorDetail("Missing input for readInput(\"Name?\")", 0, 0, 0, 0)), res.errors)
    }

    @Test
    fun `with enough inputs it runs to completion`() {
        val res = run(greeting, listOf("Ana"))

        assertFalse(res.waitingForInput)
        assertNull(res.inputPrompt)
        assertEquals(listOf("hola", "chau Ana"), res.outputs)
        assertTrue(res.errors.isEmpty())
    }

    @Test
    fun `an empty prompt still counts as waiting for input`() {
        val res = run("let a: string = readInput(\"\");")

        assertTrue(res.waitingForInput)
        assertEquals("", res.inputPrompt)
        assertEquals(1, res.errors.size)
    }

    // con el env vacio, readEnv falla en runtime: es un error, pero no uno de falta de input
    @Test
    fun `a runtime error that is not a missing input is not waiting for input`() {
        val res = run("println(\"antes\");\nlet home: string = readEnv(\"HOME\");")

        assertFalse(res.waitingForInput)
        assertNull(res.inputPrompt)
        assertEquals(listOf("antes"), res.outputs)
        assertEquals(1, res.errors.size)
    }
}
