package org.printscript.service.execute

import org.printscript.service.common.CollectingOutput
import org.printscript.service.common.ErrorDetail
import org.printscript.service.common.resolveVersion
import org.printscript.service.common.toErrorDetail
import org.springframework.stereotype.Service
import printscript.interpreter.env.MapEnvProvider
import printscript.runner.Engine
import printscript.runner.ExecutionResult

@Service
class ExecutionService {
    fun execute(request: ExecuteRequest): ExecuteResponse {
        val version = resolveVersion(request.language, request.version)
        val output = CollectingOutput()
        // Engine e input nuevos por request porque la cola de inputs es stateful y propia de cada ejecucion.
        val input = RecordingInput(request.inputs)
        val engine = Engine(output, input, MapEnvProvider())
        val result = engine.execute(request.content, version)
        // se mira el input y no el Failure: el Engine reporta la falta de input como un error "Internal" cualquiera
        val missingPrompt = input.missingPrompt
        return when {
            missingPrompt != null -> waitingFor(missingPrompt, output.lines)
            result is ExecutionResult.Failure -> ExecuteResponse(output.lines, listOf(result.toErrorDetail()))
            else -> ExecuteResponse(output.lines, emptyList())
        }
    }

    // el error sigue viajando en errors: quien no conoce waitingForInput (el worker de tests) lo ve como ERROR
    private fun waitingFor(
        prompt: String,
        outputs: List<String>,
    ): ExecuteResponse =
        ExecuteResponse(
            outputs = outputs,
            errors = listOf(ErrorDetail("Missing input for readInput(\"$prompt\")", 0, 0, 0, 0)),
            waitingForInput = true,
            inputPrompt = prompt,
        )
}
