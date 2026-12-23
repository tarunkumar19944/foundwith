package app.foundwith.core

/**
 * Why someone reports a person on WhoHas (approved by Y, 23 Dec 2026). People see names that others typed
 * ("Their own name: …"), so Google Play asks for a way to report them inside the app, beside Block, and
 * our own terms promise it. [code] is what the server takes (backend/foundwith/schemas.py, ReportIn).
 */
enum class ReportReason(val code: String, val label: String) {
    FAKE_NAME("fake_name", "Fake name"),
    IMPERSONATION("impersonation", "Pretends to be someone else"),
    OFFENSIVE("offensive", "Offensive name"),
    OTHER("other", "Something else"),
}

/** The words around it; [name] is what the number's page calls the person. */
object ReportText {
    const val SENT = "Reported. We will check it."

    fun menu(name: String): String = "Report $name"
    fun title(name: String): String = "Why are you reporting $name?"
    fun note(name: String): String = "We check every report. $name won’t be told."
}
