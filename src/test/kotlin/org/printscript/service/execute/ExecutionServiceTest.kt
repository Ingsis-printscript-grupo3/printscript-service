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

    private val twoInputs =
        """
        let a: string = readInput("A?");
        println(a);
        let b: string = readInput("B?");
        println(a + b);
        """.trimIndent()

    private fun execute(
        content: String,
        inputs: List<String> = emptyList(),
    ): ExecuteResponse = execution.execute(ExecuteRequest("printscript", "1.1", content, inputs))

    @Test
    fun `running out of inputs reports the prompt it was waiting on`() {
        val res = execute(greeting)

        assertTrue(res.waitingForInput)
        assertEquals("Name?", res.inputPrompt)
        assertEquals(listOf("hola"), res.outputs)
        // sigue habiendo un error, asi el worker de tests lo marca ERROR y no PASSED/FAILED
        assertEquals(listOf(ErrorDetail("Missing input for readInput(\"Name?\")", 0, 0, 0, 0)), res.errors)
    }

    @Test
    fun `with enough inputs it runs to completion`() {
        val res = execute(greeting, listOf("Ana"))

        assertFalse(res.waitingForInput)
        assertNull(res.inputPrompt)
        assertEquals(listOf("hola", "chau Ana"), res.outputs)
        assertTrue(res.errors.isEmpty())
    }

    // la segunda vuelta de la UI: ya mando el primer input y vuelve a correr todo desde cero
    @Test
    fun `with one input of two it stops at the second readInput`() {
        val res = execute(twoInputs, listOf("x"))

        assertTrue(res.waitingForInput)
        assertEquals("B?", res.inputPrompt)
        assertEquals(listOf("x"), res.outputs)
    }

    // ADR-012 se apoya en esto: re-ejecutar con los mismos inputs tiene que dar lo mismo
    @Test
    fun `the same content with the same inputs gives the same response`() {
        listOf(emptyList(), listOf("x"), listOf("x", "y")).forEach { inputs ->
            assertEquals(execute(twoInputs, inputs), execute(twoInputs, inputs))
        }
    }

    @Test
    fun `an empty prompt still counts as waiting for input`() {
        val res = execute("let a: string = readInput(\"\");")

        assertTrue(res.waitingForInput)
        assertEquals("", res.inputPrompt)
        assertEquals(1, res.errors.size)
    }

    // con el env vacio, readEnv falla en runtime: es un error, pero no uno de falta de input
    @Test
    fun `a runtime error that is not a missing input is not waiting for input`() {
        val res = execute("println(\"antes\");\nlet home: string = readEnv(\"HOME\");")

        assertFalse(res.waitingForInput)
        assertNull(res.inputPrompt)
        assertEquals(listOf("antes"), res.outputs)
        assertEquals(1, res.errors.size)
    }
}
