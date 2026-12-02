package net.jonasmf.auctionengine.dashboard

import jakarta.validation.ConstraintViolationException
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Parameters outside their OpenAPI bounds (such as `page`) answer 400 instead of 500; invalid bodies list their fields. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackageClasses = [DashboardController::class])
class DashboardControllerAdvice {
    @ExceptionHandler(ConstraintViolationException::class)
    fun handleConstraintViolation(): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request parameter")

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleInvalidBody(exception: MethodArgumentNotValidException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid dashboard").apply {
            setProperty("errors", exception.bindingResult.fieldErrors.take(10).map { mapOf("field" to it.field, "message" to (it.defaultMessage ?: "invalid")) })
        }
}
