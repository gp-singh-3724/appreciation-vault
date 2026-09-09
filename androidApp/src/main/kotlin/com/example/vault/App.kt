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
 *
 * That initialisation is [AppBootstrap], driven by [AppSession] from a coroutine [MainActivity]
 * launches once the composition has already drawn. Deliberately not from here: `onCreate` is on
 * the critical path of every cold start, including the widget's.
 */
class VaultApp : Application()
