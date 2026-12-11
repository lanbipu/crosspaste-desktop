package com.crosspaste.secure

import com.crosspaste.app.AppFileType
import com.crosspaste.app.AppInfo
import com.crosspaste.db.secure.MemorySecureIO
import com.crosspaste.path.FakeAppPathProvider
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@DisabledOnOs(OS.WINDOWS, disabledReason = "the key file is created with POSIX owner-only permissions")
class MacosSecureStoreFactoryTest {

    private val serializer = SecureKeyPairSerializer()

    private val appInfo =
        AppInfo(
            appInstanceId = "test-instance",
            appVersion = "0.0.1",
            appRevision = "1",
            userName = "test-user",
        )

    private val appPathProvider = FakeAppPathProvider()

    private val keyFile =
        appPathProvider
            .resolve(
                MacosSecretKeyStore.SECRET_KEY_FILE_NAME,
                AppFileType.ENCRYPT,
            ).toNioPath()

    /** Stands in for the macOS keychain, counting reads so a test can tell whether it was consulted. */
    private class FakeKeychain(
        var key: String? = null,
    ) : MacosSecretKeyStore {
        var reads = 0
        var writes = 0

        override fun read(): String? {
            reads++
            return key
        }

        override fun write(secretKey: String): Boolean {
            writes++
            key = secretKey
            return true
        }
    }

    private fun createStore(secretKeyStore: MacosSecretKeyStore): SecureStore =
        MacosSecureStoreFactory(appInfo, appPathProvider, serializer, MemorySecureIO(), secretKeyStore)
            .createSecureStore()

    private fun SecureStore.encoded(): ByteArray = runBlocking { serializer.encodeSecureKeyPair(secureKeyPair) }

    @Test
    fun `file store keeps the key in an owner-only file and reuses it without the keychain`() {
        val keychain = FakeKeychain()

        val first = createStore(FileSecretKeyStore(keyFile, keychain))

        assertEquals(0, keychain.writes)
        assertNull(keychain.key)
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keyFile)))

        val readsAfterFirst = keychain.reads
        val second = createStore(FileSecretKeyStore(keyFile, keychain))

        assertContentEquals(first.encoded(), second.encoded())
        assertEquals(readsAfterFirst, keychain.reads)
    }

    @Test
    fun `switching to the file store migrates the keychain key and keeps the key pair`() {
        val keychain = FakeKeychain()
        val keychainStore = createStore(keychain)
        val keychainKey = keychain.key!!

        val migrated = createStore(FileSecretKeyStore(keyFile, keychain))

        assertContentEquals(keychainStore.encoded(), migrated.encoded())
        assertEquals(keychainKey, Files.readString(keyFile))
        assertEquals(1, keychain.writes)

        val unreachableKeychain = FakeKeychain(key = "not-a-valid-key")
        val afterMigration = createStore(FileSecretKeyStore(keyFile, unreachableKeychain))

        assertContentEquals(keychainStore.encoded(), afterMigration.encoded())
        assertEquals(0, unreachableKeychain.reads)
    }

    @Test
    fun `local secret store switch selects the file store only when set to file`() {
        assertIs<FileSecretKeyStore>(
            MacosSecretKeyStore.create("service", "account", appPathProvider, storeMode = "file"),
        )
        assertIs<KeychainSecretKeyStore>(
            MacosSecretKeyStore.create("service", "account", appPathProvider, storeMode = null),
        )
        assertIs<KeychainSecretKeyStore>(
            MacosSecretKeyStore.create("service", "account", appPathProvider, storeMode = "keychain"),
        )
    }
}
