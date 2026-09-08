package com.example.vault.shared.platform

import com.example.vault.shared.model.Timestamp

/**
 * Wall-clock time, injectable.
 *
 * Nothing in `shared` calls a platform clock directly. Every decision that depends on "now"
 * takes a [Timestamp] parameter instead, which is what keeps the surfacing engine pure and the
 * reveal logic testable at a chosen instant.
 */
interface Clock {
    fun now(): Timestamp
}

/** Fixed time, for tests and for evaluating a whole batch against one consistent instant. */
class FixedClock(private val instant: Timestamp) : Clock {
    override fun now(): Timestamp = instant
}

expect fun systemClock(): Clock

/**
 * Identifier minting. Ids are generated on the client because items are written offline
 * (`TECH.md` §C1) and must be stable before they ever reach the server.
 */
interface UuidGenerator {
    /** A lowercase RFC-4122 v4 string. */
    fun newUuid(): String
}

expect fun systemUuidGenerator(): UuidGenerator

/**
 * Cryptographically secure randomness. Used for contributor link secrets and revocation receipt
 * tokens, both of which are bearer secrets whose only defence is being unguessable
 * (`TECH.md` §6).
 */
interface SecureRandom {
    fun nextBytes(count: Int): ByteArray
}

expect fun systemSecureRandom(): SecureRandom
