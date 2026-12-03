package app.foundwith

import android.util.Log

/**
 * Firebase sometimes fails on its own background thread right after the code is entered:
 * IllegalArgumentException "Given String is empty or null" inside firebase-auth (about 1 in 200
 * sign-ins in our phone tests; Firebase issue #6412, still open, so no Firebase version fixes it).
 * Uncaught there, it closed WhoHas. This catches exactly that error on Firebase's own threads and
 * lets WhoHas carry on: the sign-in then times out (AuthManager.SIGN_IN_WAIT_MS) and the code screen
 * says "Try again" (3 Dec 2026). Every other crash goes to Android as before.
 */
object FirebaseCrashGuard {
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (isFirebaseEmptyString(thread.name, error)) {
                Log.w("FoundWith", "Firebase failed on ${thread.name}; WhoHas carries on", error)
            } else {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    internal fun isFirebaseEmptyString(threadName: String, error: Throwable): Boolean =
        threadName.startsWith("Firebase") &&
            error is IllegalArgumentException &&
            error.message == "Given String is empty or null" &&
            error.stackTrace.any { it.className.contains("firebase") || it.className.contains("gms") }
}
