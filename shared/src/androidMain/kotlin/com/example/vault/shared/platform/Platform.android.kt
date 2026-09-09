package com.example.vault.shared.platform

import com.example.vault.shared.model.Timestamp
import java.security.SecureRandom as JavaSecureRandom
import java.util.UUID

private object AndroidClock : Clock {
    override fun now(): Timestamp = Timestamp(System.currentTimeMillis())
}

actual fun systemClock(): Clock = AndroidClock

private object AndroidUuidGenerator : UuidGenerator {
    override fun newUuid(): String = UUID.randomUUID().toString()
}

actual fun systemUuidGenerator(): UuidGenerator = AndroidUuidGenerator

/**
 * One seeded instance, reused. `SecureRandom()` on Android is a correctly seeded CSPRNG; creating
 * a fresh one per call buys nothing and costs a reseed.
 */
private object AndroidSecureRandom : SecureRandom {
    private val delegate = JavaSecureRandom()

    override fun nextBytes(count: Int): ByteArray {
        require(count >= 0) { "count must not be negative" }
        val bytes = ByteArray(count)
        delegate.nextBytes(bytes)
        return bytes
    }
}

actual fun systemSecureRandom(): SecureRandom = AndroidSecureRandom
