package org.printscript.service.validate

import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class ValidateController(
    private val validation: ValidationService,
) {
    // Recurso sustantivo (/validations): un snippet invalido devuelve HTTP 200 con valid=false.
    @PostMapping("/validations")
    fun validate(
        @RequestBody request: ValidateRequest,
    ): ValidateResponse = validation.validate(request)
}
