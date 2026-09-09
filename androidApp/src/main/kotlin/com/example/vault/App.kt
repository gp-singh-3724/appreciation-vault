package com.example.vault

import android.app.Application

/**
 * Process entry point.
 *
 * Deliberately almost empty. `TECH.md` C1 makes the local database the read source of truth, so
 * nothing here may do I/O — a cold start must reach the first frame without waiting on anything,
 * least of all the network. Opening the SQLCipher vault (`TECH.md` §6.3) and starting the
 * WorkManager sync driver belong to the data layer's own initialisation, off the main thread,
 * behind the first frame.
 */
class VaultApp : Application()
