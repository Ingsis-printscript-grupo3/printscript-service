package org.printscript.service.format

import org.printscript.service.common.ErrorDetail
import tools.jackson.databind.node.ObjectNode

// POST /formattings: rules sigue el config de PrintScript; si se omite, no aplica reglas.
data class FormatRequest(
    val language: String,
    val version: String,
    val content: String,
    val rules: ObjectNode? = null,
)

// content es null cuando el snippet no parsea: no hay version formateada que devolver
data class FormatResponse(
    val content: String?,
    val errors: List<ErrorDetail>,
)
