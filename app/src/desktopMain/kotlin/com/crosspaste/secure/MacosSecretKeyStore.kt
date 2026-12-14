package com.crosspaste.secure

import com.crosspaste.app.AppFileType
import com.crosspaste.path.AppPathProvider
import com.crosspaste.platform.macos.KeychainReadException
import com.crosspaste.platform.macos.MacosKeychainHelper
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

/**
 * The key may still exist but could not be read, e.g. because keychain access was denied.
 * Nothing encrypted with it may be thrown away.
 */
class SecretKeyUnavailableException(
    message: String,
    cause: Throwable,
) : Exception(message, cause)

/**
 * Holds the AES key that encrypts `secure.data` on macOS.
 */
interface MacosSecretKeyStore {

    /**
     * Returns null only when no key is stored.
     *
     * @throws SecretKeyUnavailableException when a key may be stored but could not be read.
     */
    fun read(): String?

    fun write(secretKey: String): Boolean

    companion object {

        /**
         * Opt-in switch for local, self-signed builds (set by scripts/install-local-macos.sh).
         *
         * Without an Apple Team ID the keychain partition list identifies the app by its
         * cdhash, which changes on every rebuild, so every local reinstall would prompt for
         * keychain access again. With `file` the key lives in a 0600 file instead, readable
         * by any process running as this user. Official builds never set it.
         */
        const val LOCAL_SECRET_STORE_PROPERTY = "crosspaste.localSecretStore"

        const val FILE_SECRET_STORE = "file"

        const val SECRET_KEY_FILE_NAME = "secure.key"

        fun create(
            service: String,
            account: String,
            appPathProvider: AppPathProvider,
            storeMode: String? = System.getProperty(LOCAL_SECRET_STORE_PROPERTY),
        ): MacosSecretKeyStore {
            val keychain = KeychainSecretKeyStore(service, account)
            return if (storeMode == FILE_SECRET_STORE) {
                FileSecretKeyStore(
                    appPathProvider.resolve(SECRET_KEY_FILE_NAME, AppFileType.ENCRYPT).toNioPath(),
                    legacy = keychain,
                )
            } else {
                keychain
            }
        }
    }
}

class KeychainSecretKeyStore(
    private val service: String,
    private val account: String,
) : MacosSecretKeyStore {

    override fun read(): String? =
        try {
            MacosKeychainHelper.getPassword(service, account)
        } catch (e: KeychainReadException) {
            throw SecretKeyUnavailableException(
                "CrossPaste could not read its encryption key from the macOS keychain. " +
                    "Your paired devices were kept. " +
                    "Start CrossPaste again, unlock the keychain if asked, and allow access.",
                e,
            )
        }

    override fun write(secretKey: String): Boolean = MacosKeychainHelper.setPassword(service, account, secretKey)
}

/**
 * Keeps the key in an owner-only file. When the file is missing, the key is read once
 * from [legacy] (the keychain) and copied into the file, so an existing key pair survives
 * the switch. The keychain item is left in place.
 */
class FileSecretKeyStore(
    private val path: Path,
    private val legacy: MacosSecretKeyStore,
) : MacosSecretKeyStore {

    private val logger = KotlinLogging.logger {}

    override fun read(): String? {
        readFile()?.let { return it }
        val migrated = legacy.read() ?: return null
        if (write(migrated)) {
            logger.info { "Migrated secret key from keychain to $path" }
        }
        return migrated
    }

    override fun write(secretKey: String): Boolean =
        runCatching {
            val dir = path.parent
            Files.createDirectories(dir)
            val temp =
                Files.createTempFile(
                    dir,
                    "${path.fileName}.",
                    ".tmp",
                    PosixFilePermissions.asFileAttribute(OWNER_ONLY),
                )
            try {
                Files.writeString(temp, secretKey)
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(temp)
            }
            Files.setPosixFilePermissions(path, OWNER_ONLY)
        }.onFailure { e ->
            logger.error(e) { "Failed to write secret key to $path" }
        }.isSuccess

    private fun readFile(): String? =
        try {
            if (Files.isRegularFile(path)) {
                Files.readString(path).trim().ifEmpty { null }
            } else {
                null
            }
        } catch (e: IOException) {
            throw SecretKeyUnavailableException(
                "CrossPaste could not read its encryption key from $path. Your paired devices were kept.",
                e,
            )
        }

    companion object {
        private val OWNER_ONLY = PosixFilePermissions.fromString("rw-------")
    }
}
