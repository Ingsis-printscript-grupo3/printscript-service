package org.printscript.service.execute

import org.printscript.service.common.ErrorDetail

// POST /executions: recibe todos los inputs en orden; no expone env por seguridad (siempre vacio).

data class ExecuteRequest(
    val language: String,
    val version: String,
    val content: String,
    val inputs: List<String> = emptyList(),
)

// outputs conserva lo impreso antes de fallar; waitingForInput indica falta de input (inputPrompt puede ser "").
data class ExecuteResponse(
    val outputs: List<String>,
    val errors: List<ErrorDetail>,
    val waitingForInput: Boolean = false,
    val inputPrompt: String? = null,
)
