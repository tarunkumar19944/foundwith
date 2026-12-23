package app.foundwith.data

import android.app.Activity
import android.content.Context
import app.foundwith.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Phone sign-in. Production uses Identity Platform (Firebase Authentication) with an SMS code;
 * the API checks the ID token on every request. Debug builds can instead use "dev:<number>"
 * tokens against a local backend started with AUTH_MODE=dev.
 */
class AuthManager(private val context: Context, private val store: LocalStore) {

    /** True when the build has google-services.json, so SMS sign-in is possible. */
    val smsSignInAvailable: Boolean
        get() = FirebaseApp.getApps(context).isNotEmpty()

    val devSignInAllowed: Boolean
        get() = BuildConfig.DEBUG && BuildConfig.DEV_SIGN_IN

    private val firebase: FirebaseAuth?
        get() = if (smsSignInAvailable) FirebaseAuth.getInstance() else null

    val isSignedIn: Boolean
        get() = devPhone() != null || firebase?.currentUser != null

    /** The verified number of whoever is signed in, in E.164 form. */
    fun signedInPhone(): String? = devPhone() ?: firebase?.currentUser?.phoneNumber

    private fun devPhone(): String? = if (devSignInAllowed) store.devPhone else null

    suspend fun idToken(forceRefresh: Boolean): String? {
        devPhone()?.let { return "dev:$it" }
        val user = firebase?.currentUser ?: return null
        return user.getIdToken(forceRefresh).await().token
    }

    /** Sends the SMS code. Results arrive through [callbacks] on the main thread. */
    fun sendCode(
        activity: Activity,
        e164: String,
        resendToken: PhoneAuthProvider.ForceResendingToken?,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks,
    ) {
        val auth = firebase ?: error("SMS sign-in isn't set up in this build")
        // The fixed test numbers (Terraform's test_phone_numbers: no SMS is sent, the code is always the same)
        // skip Google's check of the app itself. It can fail for reasons that have nothing to do with the
        // person: a phone without the Play Store, or a copy Google Play signed with a key Firebase doesn't know
        // yet. Google Play's reviewer signs in with such a number (24 Dec 2026: also in release builds, so the
        // reviewer always gets in). Real numbers always go through the check, and for them this setting would
        // do nothing: Google sends no SMS without it.
        auth.firebaseAuthSettings.setAppVerificationDisabledForTesting(e164 in TEST_NUMBERS)
        val builder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(e164)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
        if (resendToken != null) builder.setForceResendingToken(resendToken)
        PhoneAuthProvider.verifyPhoneNumber(builder.build())
    }

    suspend fun signIn(credential: PhoneAuthCredential) {
        val auth = firebase ?: error("SMS sign-in isn't set up in this build")
        // Firebase can fail on its own thread and never answer (see FirebaseCrashGuard): don't wait
        // for ever, so the code screen says "Try again" instead of spinning (3 Dec 2026).
        withTimeoutOrNull(SIGN_IN_WAIT_MS) { auth.signInWithCredential(credential).await() }
            ?: throw IllegalStateException("Sign-in didn't finish. Try again.")
    }

    suspend fun signInWithCode(verificationId: String, code: String) {
        signIn(PhoneAuthProvider.getCredential(verificationId, code))
    }

    fun devSignIn(e164: String) {
        check(devSignInAllowed) { "dev sign-in is only for debug builds" }
        store.devPhone = e164
    }

    fun signOut() {
        store.devPhone = null
        firebase?.signOut()
    }

    private companion object {
        /** Signing in with the code normally takes 1-3 s (3 Dec 2026). */
        const val SIGN_IN_WAIT_MS = 30_000L

        /** The fictional numbers set up for testing, +91 90000 00001 to 00010: only these, a neighbour can be someone's real number. */
        val TEST_NUMBERS = (1..10).map { "+9190000000%02d".format(java.util.Locale.ROOT, it) }.toSet()
    }

}
