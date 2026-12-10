package io.github.jzadl.betterglasses.core

import kotlinx.coroutines.CancellationException

/** What the user can do about a failure. */
enum class ErrorAction {
    RETRY,
    OPEN_SETTINGS,
    RE_PAIR,
    NONE,
}

/**
 * Every failure that can reach the UI. Data-layer code converts exceptions into
 * one of these, so screens never render a raw [Throwable].
 */
sealed class AppError(
    val userMessage: String,
    val action: ErrorAction,
) {
    data object BluetoothUnavailable : AppError(
        "Bluetooth is turned off or not available on this phone.",
        ErrorAction.OPEN_SETTINGS,
    )

    data object PermissionDenied : AppError(
        "Bluetooth permission is required to find the glasses.",
        ErrorAction.OPEN_SETTINGS,
    )

    data object DeviceNotFound : AppError(
        "The glasses could not be found. Keep them nearby and awake.",
        ErrorAction.RETRY,
    )

    data class Gatt(val status: Int) : AppError(
        "Bluetooth connection failed (GATT status $status).",
        ErrorAction.RETRY,
    )

    data object BondRejected : AppError(
        "The glasses rejected pairing. Remove the old pairing in Android settings and try again.",
        ErrorAction.RE_PAIR,
    )

    data object Timeout : AppError(
        "The glasses did not answer in time. Keep them awake and retry.",
        ErrorAction.RETRY,
    )

    data class Protocol(val detail: String) : AppError(
        detail.ifBlank { "The glasses sent an unexpected response." },
        ErrorAction.RETRY,
    )

    data class Wifi(val detail: String) : AppError(
        detail,
        ErrorAction.RETRY,
    )

    data class Http(val code: Int) : AppError(
        "The glasses media server returned HTTP $code.",
        ErrorAction.RETRY,
    )

    data class Io(val detail: String) : AppError(
        detail,
        ErrorAction.RETRY,
    )

    data class Unknown(val detail: String) : AppError(
        detail.ifBlank { "An unexpected error occurred." },
        ErrorAction.RETRY,
    )
}

sealed interface AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}

fun <T> AppResult<T>.getOrNull(): T? = (this as? AppResult.Success)?.value

fun <T> AppResult<T>.errorOrNull(): AppError? = (this as? AppResult.Failure)?.error

inline fun <T> appRun(block: () -> T): AppResult<T> =
    try {
        AppResult.Success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (security: SecurityException) {
        AppResult.Failure(AppError.PermissionDenied)
    } catch (error: Throwable) {
        AppResult.Failure(AppError.Unknown(error.message.orEmpty()))
    }
