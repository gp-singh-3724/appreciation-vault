package com.example.vault

/**
 * Everywhere this app can be.
 *
 * Six destinations, and the list is short on purpose: `DESIGN.md` §8 orders the screens by
 * priority and v1 has exactly these. There is no tab bar, no drawer and — §13 — **no feed**.
 *
 * ## Why this is not Navigation-Compose
 *
 * Navigation-Compose exists to solve deep graphs, nested back stacks, string routes and
 * type-safe argument serialisation. This app has six screens, one stack, and two arguments
 * between them. What it does have is an unusually specific motion language: every transition is
 * a spring authored in `shared/design/motion.json`, and `DESIGN.md` §6 forbids anything
 * bouncier or faster than that. Adapting a general navigation library's animation model to
 * those springs is more code than the ninety lines in [AppNavigator], and it adds a dependency
 * whose default transitions are exactly the "screens sliding" the design rejects.
 *
 * When a seventh screen arrives this decision is worth revisiting. It is not worth pre-paying.
 */
sealed interface AvDestination {

    /** How this destination arrives on screen. */
    val presentation: AvPresentation

    /**
     * The vault.
     *
     * One destination, two faces: the *empty state* when nothing has been added yet, and the
     * *moment of need* once something has. `DESIGN.md` §8 calls the empty state the most
     * important screen in the app — with the wide vault it is a seeding flow, not a shrug — so
     * which face shows is a property of the vault's contents, decided by the screen against the
     * local database, not by a navigation argument. Routing on it would mean a cold start could
     * land on the wrong one before the first query returns.
     */
    data object Home : AvDestination {
        override val presentation: AvPresentation get() = AvPresentation.Root
    }

    /**
     * One message at a time (`DESIGN.md` §8.3).
     *
     * Never a scrolling wall: *"a wall of praise reads as noise and invites dismissal."*
     *
     * @param personId when set, the thread is that one person's messages — the per-person view
     *   from `FEATURES.md` §4.3.
     * @param itemId when set, this exact item opens first. This is how "I need this right now"
     *   (§4.4) hands over the single item the surfacing engine chose.
     */
    data class Reader(val personId: String? = null, val itemId: String? = null) : AvDestination {
        override val presentation: AvPresentation get() = AvPresentation.Push
    }

    /** The people who have written. Not a count of them — `DESIGN.md` §13. */
    data object People : AvDestination {
        override val presentation: AvPresentation get() = AvPresentation.Push
    }

    /**
     * The reveal ceremony (`DESIGN.md` §7) — the one place expressive design is correct.
     *
     * Its intensity comes from the occasion, through `AvCeremony.forOccasion`, and is provided
     * to the composition rather than branched on inside the flow (§7.1).
     */
    data class Reveal(val collectionId: String) : AvDestination {
        override val presentation: AvPresentation get() = AvPresentation.Root
    }

    /** Add your own item — four types, one flow (`FEATURES.md` §5). */
    data object AddYourOwn : AvDestination {
        override val presentation: AvPresentation get() = AvPresentation.Sheet
    }

    /**
     * Crisis resources.
     *
     * `DESIGN.md` §8.4: one tap away, quiet and unalarming. It rises as a sheet rather than
     * pushing, because it is something you reach for and then put down — it must never feel
     * like leaving the vault.
     */
    data object Crisis : AvDestination {
        override val presentation: AvPresentation get() = AvPresentation.Sheet
    }
}

/**
 * The three ways a destination can arrive.
 *
 * Deliberately three, not one per screen. `DESIGN.md` §3 — one material, one physical idea, used
 * consistently — applies to motion as much as to surfaces.
 */
enum class AvPresentation {
    /** Bottom of the stack. Cross-fades; nothing slides in from nowhere. */
    Root,

    /** Moves in laterally, like paper being moved across a desk. */
    Push,

    /** Rises from below and can be put back down. */
    Sheet,
}

// ── Saved-state encoding ─────────────────────────────────────────────────────────────────────
//
// The back stack survives process death, so each destination has to round-trip through a
// String. This is hand-rolled rather than reflective or serialised for one reason worth stating:
// a destination argument here is an OPAQUE ID and never content. `TECH.md` §6 forbids message
// bodies in logs; saved instance state is written to disk by the system and is the same class of
// leak. Keeping the codec explicit means a future argument cannot become a message body without
// somebody typing it into this file.

/** ASCII unit separator. It cannot occur in a UUID, so no argument ever needs escaping. */
private const val SEP = '\u001F'

internal fun AvDestination.encode(): String = when (this) {
    AvDestination.Home -> "home"
    AvDestination.People -> "people"
    AvDestination.AddYourOwn -> "add"
    AvDestination.Crisis -> "crisis"
    is AvDestination.Reveal -> "reveal$SEP$collectionId"
    is AvDestination.Reader -> "reader$SEP${personId.orEmpty()}$SEP${itemId.orEmpty()}"
}

internal fun decodeDestination(encoded: String): AvDestination {
    val parts = encoded.split(SEP)
    return when (parts.firstOrNull()) {
        "people" -> AvDestination.People
        "add" -> AvDestination.AddYourOwn
        "crisis" -> AvDestination.Crisis
        "reveal" -> parts.getOrNull(1)
            ?.takeIf { it.isNotEmpty() }
            ?.let { AvDestination.Reveal(it) }
            ?: AvDestination.Home
        "reader" -> AvDestination.Reader(
            personId = parts.getOrNull(1)?.takeIf { it.isNotEmpty() },
            itemId = parts.getOrNull(2)?.takeIf { it.isNotEmpty() },
        )
        // Anything unrecognised — a stale saved stack after an upgrade that removed a screen —
        // lands on the vault rather than throwing. Losing your place is recoverable; a crash
        // opening the app that holds your mother's last message is not.
        else -> AvDestination.Home
    }
}
