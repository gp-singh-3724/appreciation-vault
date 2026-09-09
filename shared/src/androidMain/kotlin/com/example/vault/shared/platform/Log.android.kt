package com.example.vault.shared.platform

import android.util.Log as AndroidUtilLog

/**
 * The Android sink.
 *
 * Everything reaching this point is already structured — an event constant, field names from a
 * closed enum, and values that are numbers, booleans, enum constants, timestamps or opaque ids.
 * There is no path by which a message body arrives here, because [LogFieldsBuilder] has no
 * `String` overload to put one in.
 *
 * The rendered line is therefore safe by construction rather than by scrubbing, which matters:
 * a scrubber runs after the call site already decided to pass content, and it fails open on
 * anything it does not recognise (`TECH.md` §6).
 */
private object AndroidLog : Log {

    private const val TAG = "vault"

    override fun log(level: LogLevel, event: LogEvent, fields: LogFields) {
        val line = buildString {
            append(event.name.lowercase())
            val rendered = fields.render()
            if (rendered.isNotEmpty()) {
                append(' ')
                append(rendered)
            }
        }
        when (level) {
            LogLevel.DEBUG -> AndroidUtilLog.d(TAG, line)
            LogLevel.INFO -> AndroidUtilLog.i(TAG, line)
            LogLevel.WARN -> AndroidUtilLog.w(TAG, line)
            LogLevel.ERROR -> AndroidUtilLog.e(TAG, line)
        }
    }
}

actual fun systemLog(): Log = AndroidLog
