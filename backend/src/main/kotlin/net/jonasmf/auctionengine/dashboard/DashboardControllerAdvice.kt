package net.jonasmf.auctionengine.dashboard

import jakarta.validation.ConstraintViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Query parameters outside their OpenAPI bounds (such as `page`) answer 400 instead of 500. */
@RestControllerAdvice(basePackageClasses = [DashboardController::class])
class DashboardControllerAdvice {
    @ExceptionHandler(ConstraintViolationException::class)
    fun handleConstraintViolation(): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request parameter")
}
