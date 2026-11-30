package org.printscript.service.execute

import org.printscript.service.common.ErrorDetail

// POST /executions. Los inputs vienen TODOS de antemano y en orden (US#8).
// No hay campo env a proposito: el servicio corre siempre con un env vacio, asi un snippet
// no puede leerse las variables de entorno del contenedor.

data class ExecuteRequest(
    val language: String,
    val version: String,
    val content: String,
    val inputs: List<String> = emptyList(),
)

// outputs trae lo que alcanzo a imprimirse, aunque despues haya fallado.
// waitingForInput dice si paro porque se quedo sin inputs, e inputPrompt cual estaba pidiendo: la UI
// lo pide y vuelve a correr todo con un input mas. Hace falta el booleano porque el prompt puede ser "".
data class ExecuteResponse(
    val outputs: List<String>,
    val errors: List<ErrorDetail>,
    val waitingForInput: Boolean = false,
    val inputPrompt: String? = null,
)
