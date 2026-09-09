package com.example.vault.android.data.remote

/**
 * Where the server is, and who we are to it.
 *
 * `baseUrl` is `http://10.0.2.2:54321` in debug against the local stack — the emulator's
 * `localhost` is the emulator itself, so `127.0.0.1` reaches nothing. That address is cleartext
 * and therefore needs a `networkSecurityConfig` on the **debug** manifest only.
 */
data class SupabaseConfig(
    val baseUrl: String,
    val anonKey: String,
) {
    val restUrl: String get() = baseUrl.trimEnd('/') + "/rest/v1"
    val rpcUrl: String get() = restUrl + "/rpc"
}

/**
 * The caller's access token.
 *
 * `TECH.md` §8: Google Sign-In via Credential Manager with an email magic-link fallback, both
 * native to Supabase Auth. Every RPC below is `SECURITY INVOKER` and every table read goes through
 * RLS, so this token is the entire authorisation story — there is no service key on the device and
 * there must never be one.
 *
 * Returning null means "not signed in": the sync driver treats that as a reason to stop quietly,
 * not to fail. The local vault still reads.
 */
fun interface AccessTokenProvider {
    suspend fun accessToken(): String?
}
