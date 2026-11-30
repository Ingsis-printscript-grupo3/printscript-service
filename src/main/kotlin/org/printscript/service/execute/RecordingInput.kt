package org.printscript.service.execute

import printscript.interpreter.input.InputProvider

// reparte los inputs del request en orden. Si el snippet pide uno mas de los que hay, anota el prompt
// y corta: el Engine convierte cualquier excepcion en un Failure generico, asi que el "por que paro"
// se lee de aca y no del Failure.
// Uno nuevo por request: la cola se vacia al usarse y el prompt anotado es de ESTA ejecucion.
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
            throw MissingInputException(prompt)
        }
        return pending.removeFirst()
    }
}

class MissingInputException(
    prompt: String,
) : NoSuchElementException(missingInputMessage(prompt))

// el mismo texto va en la excepcion y en el ErrorDetail de la respuesta
fun missingInputMessage(prompt: String): String = "Missing input for readInput(\"$prompt\")"
