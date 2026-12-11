package org.printscript.service.common

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice

// Aplica a todos los controllers para devolver 400 en vez de 500 ante argumentos invalidos.
@RestControllerAdvice
class ApiExceptionHandler {
    // un lenguaje, una version o una regla que no existe es un error de protocolo: el cliente pidio algo imposible
    @ExceptionHandler(IllegalArgumentException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun badRequest(error: IllegalArgumentException): Map<String, String> =
        mapOf("error" to (error.message ?: "Bad request"))
}
