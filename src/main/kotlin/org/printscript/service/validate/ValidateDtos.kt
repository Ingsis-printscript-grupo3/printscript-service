package org.printscript.service.validate

import org.printscript.service.common.ErrorDetail

// el contrato acordado con el equipo: lo que entra y sale de POST /validations

data class ValidateRequest(
    val language: String,
    val version: String,
    val content: String,
)

// Se mantiene como lista para soportar multiples errores a futuro sin romper el contrato (hoy corta en el primero).
data class ValidateResponse(
    val valid: Boolean,
    val errors: List<ErrorDetail>,
)
