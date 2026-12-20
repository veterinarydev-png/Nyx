package com.nyx.app.data

import java.io.File

/**
 * Fail-closed checks around converting a plaintext SQLite database to SQLCipher.
 *
 * These small, pure checks are intentionally kept separate from Android Cursor/SQLite APIs so
 * their failure cases can be exercised by local JVM unit tests.
 */
internal object SqliteMigrationGuards {
    fun requireCompleteWalCheckpoint(
        busy: Int,
        logFrames: Int,
        checkpointedFrames: Int,
    ) {
        check(busy == 0) {
            "SQLite WAL checkpoint is busy; refusing to migrate the plaintext database"
        }

        // SQLite reports -1/-1 when the database is not in WAL mode.
        if (logFrames == -1 || checkpointedFrames == -1) {
            check(logFrames == -1 && checkpointedFrames == -1) {
                "SQLite returned an invalid WAL checkpoint result"
            }
            return
        }

        check(logFrames >= 0 && checkpointedFrames >= 0) {
            "SQLite returned negative WAL checkpoint frame counts"
        }
        check(checkpointedFrames >= logFrames) {
            "SQLite WAL checkpoint was incomplete ($checkpointedFrames of $logFrames frames)"
        }
    }

    fun requireDeleteJournalMode(mode: String?) {
        check(mode.equals("delete", ignoreCase = true)) {
            "SQLite did not switch to DELETE journal mode; refusing to continue migration"
        }
    }

    fun requireNoPendingWal(walFile: File) {
        check(!walFile.exists() || walFile.length() == 0L) {
            "A non-empty WAL file remains after checkpoint; refusing to remove database sidecars"
        }
    }
}
