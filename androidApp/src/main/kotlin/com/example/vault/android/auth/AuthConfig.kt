package com.example.vault.android.auth

import android.content.Context
import com.example.vault.BuildConfig

/**
 * Where the auth endpoints are and what identifies this client to them.
 *
 * Three values, resolved from three different places for three different reasons:
 *
 * · [baseUrl] comes from `BuildConfig.API_BASE_URL`, which the module's build file sets per
 *   build type. Debug is `http://10.0.2.2:54321` — the emulator's route to the host loopback,
 *   because inside the emulator "localhost" *is* the emulator. Release is `https://api.invalid`,
 *   which RFC 2606 guarantees can never resolve, so a release build wired to the wrong host dies
 *   at the first request instead of quietly talking to something that happens to answer.
 *
 * · [anonKey] is a **publishable** key. It is in the JWT that every Supabase client ships in its
 *   bundle; it grants nothing on its own, because `0002_rls.sql` revokes everything from `anon`
 *   and then hands back exactly three functions. Storing it in a string resource is correct and
 *   is not a secret leak. The local default below is Supabase's own published demo key, the same
 *   one `supabase status` prints on every machine, so a fresh clone talks to a local stack with
 *   no setup.
 *
 * · [googleServerClientId] is the **web** OAuth client id, not the Android one. Credential
 *   Manager returns an ID token minted for the server that will verify it, and the server here
 *   is Supabase Auth — so it is Supabase's configured Google client. Getting this wrong produces
 *   a token Supabase rejects with a bad-audience error and nothing more helpful.
 *
 * When it is absent the app does not break: [googleAvailable] goes false, the Google affordance
 * is simply not offered, and the email path carries sign-in on its own. That matters more than
 * it sounds — `supabase/config.toml` leaves `[auth.external.google]` disabled locally on purpose
 * so that `supabase start` needs no credentials, which means the *default developer machine* is
 * a machine with no Google client id.
 */
data class AuthConfig(
    val baseUrl: String,
    val anonKey: String,
    val googleServerClientId: String?,
) {
    /** Whether the Google affordance should be offered at all. */
    val googleAvailable: Boolean get() = !googleServerClientId.isNullOrBlank()

    internal fun url(path: String): String = baseUrl.trimEnd('/') + path

    companion object {

        /**
         * Supabase's published local demo anon key — the literal string `supabase status` prints
         * on every developer machine. Debug builds only, and never a fallback in release: a
         * release build with no configured key must fail loudly rather than send a key that is
         * valid nowhere.
         */
        private const val LOCAL_DEMO_ANON_KEY =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
                "eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6ImFub24iLCJleHAiOjE5ODM4MTI5OTZ9." +
                "CRXP1A7WOeoJeXxjNni43kdQwgnWNReilDMblYTn_I0"

        /**
         * Read the configuration for this build.
         *
         * String resources are looked up by *name* rather than through a generated `R` field so
         * that this file compiles whether or not `res/values/` has grown them yet — the res tree
         * belongs to another part of the app, and auth must not be the thing that stops it
         * building. A missing key is a real, handled state, not a crash.
         */
        fun from(context: Context): AuthConfig {
            val anon = stringResource(context, "supabase_anon_key")
                ?: LOCAL_DEMO_ANON_KEY.takeIf { BuildConfig.DEBUG }
                ?: ""
            return AuthConfig(
                baseUrl = BuildConfig.API_BASE_URL,
                anonKey = anon,
                googleServerClientId = stringResource(context, "google_server_client_id"),
            )
        }

        private fun stringResource(context: Context, name: String): String? {
            @Suppress("DiscouragedApi")
            val id = context.resources.getIdentifier(name, "string", context.packageName)
            if (id == 0) return null
            return runCatching { context.getString(id) }.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }
}
