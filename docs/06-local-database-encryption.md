# Local database encryption

## Current implementation

The Android chat store uses SQLCipher Community Edition for page-level database encryption. The database passphrase is generated randomly, wrapped with AES-GCM using a non-exportable Android Keystore key, and stored only as ciphertext in app-private preferences. The app disables Android backup in the manifest, avoiding a normal restore that would bring back an encrypted database without its device-bound Keystore key.

The existing database name remains `nyx.db`, and the logical schema version remains 4. Repository queries continue to use the same schema and SQL operations.

## First-run migration from plaintext SQLite

When an installation already has a plaintext `nyx.db`, the migration:

1. Loads SQLCipher before opening any database.
2. Uses the original Android SQLite helper to bring an older schema up to version 4.
3. Opens the plaintext database with an empty SQLCipher passphrase and runs a FULL WAL checkpoint. Migration stops unless SQLite reports no busy reader/writer and every logged WAL frame is checkpointed (or reports the documented `-1/-1` values for a database that is not in WAL mode).
4. Switches the source journal mode to DELETE and verifies SQLite actually returned `delete`; after closing the source connection, migration also refuses to remove sidecars while a non-empty WAL remains.
5. Attaches a new temporary SQLCipher database and copies the full schema and data using `sqlcipher_export()`.
6. Sets the exported database's user version and checks its integrity and schema version.
7. Closes all connections, removes stale sidecars, and atomically renames the verified encrypted file over the plaintext path.
8. Reopens the final path with the new passphrase and repeats the integrity check.

The original database path is not replaced unless the temporary encrypted copy passed validation. A failure before the atomic rename leaves the original plaintext database in place; the app fails closed rather than silently opening it without encryption.

## Key loss and emergency wipe

If an encrypted database exists but its Android Keystore key cannot be recovered, Nyx preserves the database and stops opening it. It does not create a replacement key and overwrite the existing encrypted file.

Emergency wipe closes the database, removes the database and its journal/WAL sidecars, verifies they are gone, deletes the wrapped passphrase and Keystore alias, and creates a fresh key for subsequent use.

## Verification still required before release

CI compilation and the debug APK build do not replace device-level data migration tests. Before release, test on supported Android devices:

- New installation creates an encrypted database.
- Upgrade preserves conversations and messages from every shipped schema version.
- Force-stop during each migration stage recovers without losing the original database.
- Low storage, failed rename, and database corruption leave the original file untouched.
- A missing or invalid Keystore key never triggers destructive recreation.
- Emergency wipe removes the database and prevents reuse of the old key.
- Normal messaging, sync, offline use, and app updates continue to work after migration.

Android flash storage does not guarantee secure overwriting of the physical blocks formerly used by the plaintext file. The migration atomically replaces the live database file, but it cannot promise forensic erasure of stale flash blocks.

## Dependency and platform notes

The app uses the SQLCipher Android Community Edition AAR and AndroidX SQLite API. SQLCipher's current integration documentation specifies the `net.zetetic:sqlcipher-android:4.22.0` artifact and `androidx.sqlite:sqlite:2.7.0`. SQLCipher supports Android API 23 and later; Nyx's minimum SDK is API 26.
