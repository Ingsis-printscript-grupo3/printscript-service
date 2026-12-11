package org.printscript.service.execute

import printscript.interpreter.input.InputProvider

// Entrega los inputs en orden por ejecucion; si faltan, guarda el prompt y corta (el Engine oculta la excepcion).
class RecordingInput(
    inputs: List<String>,
) : InputProvider {
    private val pending = ArrayDeque(inputs)

    // null = no se quedo sin inputs. El prompt puede ser "", por eso no alcanza con mirar si esta vacio
    var missingPrompt: String? = null
        private set

    override fun readInput(prompt: String): String {
        if (pending.isEmpty()) {
            missingPrompt = prompt
            throw MissingInputException()
        }
        return pending.removeFirst()
    }
}

// Excepcion interna para abortar la ejecucion; ExecutionService arma el error usando missingPrompt.
private class MissingInputException : NoSuchElementException()
