package com.nyx.app.data

import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Test

class SqliteMigrationGuardsTest {
    @Test
    fun acceptsFullyCheckpointedWal() {
        SqliteMigrationGuards.requireCompleteWalCheckpoint(
            busy = 0,
            logFrames = 128,
            checkpointedFrames = 128,
        )
    }

    @Test
    fun acceptsDatabaseThatWasNotInWalMode() {
        SqliteMigrationGuards.requireCompleteWalCheckpoint(
            busy = 0,
            logFrames = -1,
            checkpointedFrames = -1,
        )
    }

    @Test
    fun rejectsBusyCheckpointEvenWhenFrameCountsMatch() {
        assertThrows(IllegalStateException::class.java) {
            SqliteMigrationGuards.requireCompleteWalCheckpoint(
                busy = 1,
                logFrames = 128,
                checkpointedFrames = 128,
            )
        }
    }

    @Test
    fun rejectsIncompleteCheckpoint() {
        assertThrows(IllegalStateException::class.java) {
            SqliteMigrationGuards.requireCompleteWalCheckpoint(
                busy = 0,
                logFrames = 128,
                checkpointedFrames = 127,
            )
        }
    }

    @Test
    fun rejectsMalformedCheckpointFrameCounts() {
        assertThrows(IllegalStateException::class.java) {
            SqliteMigrationGuards.requireCompleteWalCheckpoint(
                busy = 0,
                logFrames = -1,
                checkpointedFrames = 0,
            )
        }
    }

    @Test
    fun acceptsDeleteJournalModeCaseInsensitively() {
        SqliteMigrationGuards.requireDeleteJournalMode("delete")
        SqliteMigrationGuards.requireDeleteJournalMode("DELETE")
    }

    @Test
    fun rejectsJournalModeThatDidNotChange() {
        assertThrows(IllegalStateException::class.java) {
            SqliteMigrationGuards.requireDeleteJournalMode("wal")
        }
    }

    @Test
    fun rejectsNonEmptyWalFile() {
        val wal = File.createTempFile("nyx-migration", ".wal")
        try {
            wal.writeText("uncheckpointed frames")
            assertThrows(IllegalStateException::class.java) {
                SqliteMigrationGuards.requireNoPendingWal(wal)
            }
        } finally {
            wal.delete()
        }
    }

    @Test
    fun acceptsMissingOrEmptyWalFile() {
        val wal = File.createTempFile("nyx-migration", ".wal")
        try {
            wal.writeBytes(ByteArray(0))
            SqliteMigrationGuards.requireNoPendingWal(wal)
            wal.delete()
            SqliteMigrationGuards.requireNoPendingWal(wal)
        } finally {
            wal.delete()
        }
    }
}
