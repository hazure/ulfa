package io.ulfa.launcher.core.model

import java.io.IOException
import kotlinx.coroutines.CancellationException

internal sealed interface DomainError {
    data class Storage(val cause: IOException) : DomainError
    data class InvalidInput(val cause: IllegalArgumentException) : DomainError
    data class Unexpected(val cause: Exception) : DomainError

    val message: String get() {
        val error = when (this) {
            is Storage -> cause
            is InvalidInput -> cause
            is Unexpected -> cause
        }
        return error.message ?: error.javaClass.simpleName
    }
}

internal sealed interface AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>
    data class Failure(val error: DomainError) : AppResult<Nothing>
}

internal inline fun <T> appResult(block: () -> T): AppResult<T> = try {
    AppResult.Success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    AppResult.Failure(when (e) {
        is IOException -> DomainError.Storage(e)
        is IllegalArgumentException -> DomainError.InvalidInput(e)
        else -> DomainError.Unexpected(e)
    })
}
