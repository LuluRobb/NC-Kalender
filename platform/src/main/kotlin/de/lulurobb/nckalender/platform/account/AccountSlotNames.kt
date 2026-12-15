package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountKey

/**
 * The names of everything that belongs to ONE account slot (KO-01, KO-06, architektur 16.2). Every name is built here and
 * nowhere else; [AccountSlotNames.keyOfFile] and [AccountSlotNames.keyOfAlias] read the key back out of a name, for the
 * orphan sweep (16.10). The key is never reused (`AccountRegistryState.nextKey`), so a leftover of a removed account can
 * never be taken for the data of a new one.
 *
 * None of these names clashes with a name of the single-account version ([AccountSlotNames.LEGACY_FILES],
 * [AccountSlotNames.LEGACY_ALIASES]); that data is removed once by `LegacyDataCleanup` (KO-11).
 */
internal class SlotNames(val key: AccountKey) {
    /** The database file; the side files `-wal`, `-shm` and `-journal` belong to it. */
    val databaseName: String = "nckalender_a$key.db"

    /** Folder of the large objects, inside `noBackupFilesDir`. */
    val objectsDirectoryName: String = "a${key}_objects"

    /** File of the encrypted credentials, inside `noBackupFilesDir`. */
    val credentialsFileName: String = "a${key}_credentials.bin"

    /** Keystore key of the credentials (the second key slot has the suffix `_b`). */
    val credentialsAlias: String = "nck_a${key}_credentials"

    /** File of the encrypted running login, inside `noBackupFilesDir`. */
    val pendingLoginFileName: String = "a${key}_pending_login.bin"

    /** Keystore key of the running login (the second key slot has the suffix `_b`). */
    val pendingLoginAlias: String = "nck_a${key}_pending_login"

    /** Marker file of the event colour backfill, inside `noBackupFilesDir`. */
    val backfillMarkerName: String = "a${key}_event_color_backfill.done"

    /** The preferences file of the sync state (the app version of the last run). */
    val syncStateFileName: String = "nck_sync_state_a$key"

    /** The normalized profile picture (256 px PNG), inside `noBackupFilesDir`; exists only for a custom picture (KO-12). */
    val avatarImageName: String = "a${key}_avatar.png"

    /** The metadata of the profile picture (ETag and whether it is custom), inside `noBackupFilesDir` (KO-12). */
    val avatarMetaName: String = "a${key}_avatar.json"

    /** Every file or folder name of the slot (not the Keystore keys), for tests and the sweep. */
    val fileNames: List<String>
        get() = listOf(databaseName, objectsDirectoryName, credentialsFileName, pendingLoginFileName, backfillMarkerName, syncStateFileName, avatarImageName, avatarMetaName)

    /** Both Keystore key names of the slot, without the `_b` slots. */
    val aliases: List<String>
        get() = listOf(credentialsAlias, pendingLoginAlias)
}

/** Entry point of the slot names, see [SlotNames]. */
internal object AccountSlotNames {

    /** The slot [key] (1, 2, 3, ...). */
    fun of(key: AccountKey): SlotNames {
        require(key >= 1) { "Account keys start at 1" }
        return SlotNames(key)
    }

    // A canonical number: no sign, no leading zero, so that "a01_..." is never read as the slot of "a1_...".
    private const val NUMBER = "([1-9][0-9]{0,8})"

    private val FILE_PATTERNS: List<Regex> = listOf(
        // database with its side files
        Regex("nckalender_a$NUMBER\\.db(-wal|-shm|-journal)?"),
        Regex("a${NUMBER}_objects"),
        // encrypted files with the temporary file of an interrupted write
        Regex("a${NUMBER}_credentials\\.bin(\\.tmp)?"),
        Regex("a${NUMBER}_pending_login\\.bin(\\.tmp)?"),
        Regex("a${NUMBER}_event_color_backfill\\.done"),
        // profile picture and its metadata with the temporary file of an interrupted write
        Regex("a${NUMBER}_avatar\\.(png|json)(\\.tmp)?"),
        // preferences file with the backup file the system may leave
        Regex("nck_sync_state_a$NUMBER(\\.xml|\\.xml\\.bak)?"),
    )

    private val ALIAS_PATTERN = Regex("nck_a${NUMBER}_(credentials|pending_login)(_b)?")

    /**
     * The slot key a file or folder [name] belongs to, or null when it belongs to no slot (the names of the single-account
     * version, other files, a name that is not canonical). [name] is the plain name without a folder.
     */
    fun keyOfFile(name: String): AccountKey? =
        FILE_PATTERNS.firstNotNullOfOrNull { it.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() }

    /** The slot key a Keystore key [alias] belongs to (also the `_b` slot), or null. */
    fun keyOfAlias(alias: String): AccountKey? = ALIAS_PATTERN.matchEntire(alias)?.groupValues?.get(1)?.toIntOrNull()

    /** The file and folder names of the single-account version (KO-11), none of them is a slot name. */
    val LEGACY_FILES: List<String> = listOf(
        "nckalender.db",
        "nckalender.db-wal",
        "nckalender.db-shm",
        "nckalender.db-journal",
        "objects",
        "credentials.bin",
        "credentials.bin.tmp",
        "pending_login.bin",
        "pending_login.bin.tmp",
        "event_color_backfill.done",
        "nck_sync_state",
        "nck_sync_state.xml",
    )

    /** The Keystore keys of the single-account version, with their second slots. */
    val LEGACY_ALIASES: List<String> = listOf("nck_credentials", "nck_credentials_b", "nck_pending_login", "nck_pending_login_b")
}
