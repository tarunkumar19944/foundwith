package app.foundwith.core

/** How this version of WhoHas knows about calls. The words on every screen say only what is true of it. */
enum class CallsFrom {
    /** Android's call log, with its permission (Google Play has to approve it). */
    CALL_LOG,
    /** Its own list, as the phone's caller ID app ([OwnCalls]); no call log permission (24 Dec 2026). */
    CALLER_ID,
    /** Not at all: contacts only. */
    NOWHERE,
}
