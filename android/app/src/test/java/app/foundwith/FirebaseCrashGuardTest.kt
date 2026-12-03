package app.foundwith

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only Firebase's known empty-string failure on its own threads is caught (3 Dec 2026). */
class FirebaseCrashGuardTest {
    private fun firebaseError(message: String = "Given String is empty or null") = IllegalArgumentException(message).apply {
        stackTrace = arrayOf(StackTraceElement("com.google.android.gms.internal.firebase-auth-api.zzagc", "<init>", "x", 5))
    }

    @Test fun catchesFirebasesKnownFailure() {
        assertTrue(FirebaseCrashGuard.isFirebaseEmptyString("Firebase Blocking Thread #5", firebaseError()))
    }

    @Test fun leavesEverythingElse() {
        assertFalse(FirebaseCrashGuard.isFirebaseEmptyString("main", firebaseError()))
        assertFalse(FirebaseCrashGuard.isFirebaseEmptyString("Firebase Blocking Thread #5", firebaseError("other")))
        assertFalse(FirebaseCrashGuard.isFirebaseEmptyString("Firebase Blocking Thread #5", IllegalStateException("Given String is empty or null")))
        assertFalse(FirebaseCrashGuard.isFirebaseEmptyString("Firebase Blocking Thread #5",
            IllegalArgumentException("Given String is empty or null")))          // not from Firebase's code
    }
}
