package com.crosspaste.secure

import com.crosspaste.app.AppFileType
import com.crosspaste.app.AppInfo
import com.crosspaste.db.secure.SecureIO
import com.crosspaste.path.AppPathProvider
import com.crosspaste.presist.FilePersist
import com.crosspaste.utils.CryptographyUtils
import com.crosspaste.utils.EncryptUtils
import com.crosspaste.utils.getAppEnvUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.runBlocking

class MacosSecureStoreFactory(
    appInfo: AppInfo,
    appPathProvider: AppPathProvider,
    private val secureKeyPairSerializer: SecureKeyPairSerializer,
    private val secureIO: SecureIO,
    private val secretKeyStore: MacosSecretKeyStore =
        MacosSecretKeyStore.create(
            service = "crosspaste-${getAppEnvUtils().getCurrentAppEnv().name}-${appInfo.appInstanceId}",
            account = appInfo.userName,
            appPathProvider = appPathProvider,
        ),
) : SecureStoreFactory {

    private val logger = KotlinLogging.logger {}

    private val filePersist =
        FilePersist.createOneFilePersist(
            appPathProvider.resolve("secure.data", AppFileType.ENCRYPT),
        )

    override fun createSecureStore(): SecureStore =
        runBlocking {
            logger.info { "Secret key store: ${secretKeyStore::class.simpleName}" }
            val file = filePersist.path.toFile()
            if (file.exists()) {
                logger.info { "Found secureKeyPair encrypt file" }
                val bytes = file.readBytes()
                // Throws when the key exists but cannot be read: keep the file then, the
                // key pair in it is what the paired devices trust
                val password = secretKeyStore.read()
                password?.let {
                    logger.info { "Found secret key" }
                    runCatching {
                        val secretKey = EncryptUtils.stringToSecretKey(it)
                        val decryptData = EncryptUtils.decryptData(secretKey, bytes)
                        val secureKeyPair = secureKeyPairSerializer.decodeSecureKeyPair(decryptData)
                        return@runBlocking GeneralSecureStore(secureKeyPair, secureKeyPairSerializer, secureIO)
                    }.onFailure { e ->
                        logger.error(e) { "Decrypt secureKeyPair error" }
                    }
                }

                if (file.delete()) {
                    logger.info { "Delete secureKeyPair encrypt file" }
                }
            } else {
                logger.info { "Not found secureKeyPair encrypt file" }
            }

            logger.info { "Generate secureKeyPair" }
            val secureKeyPair = CryptographyUtils.generateSecureKeyPair()
            val data = secureKeyPairSerializer.encodeSecureKeyPair(secureKeyPair)
            val password =
                try {
                    secretKeyStore.read()
                } catch (e: SecretKeyUnavailableException) {
                    // Nothing is encrypted with the old key any more, so replacing it loses nothing
                    logger.warn(e) { "Stored secret key is unreadable, replacing it" }
                    null
                }

            val secretKey =
                password?.let {
                    logger.info { "Found secret key" }
                    EncryptUtils.stringToSecretKey(it)
                } ?: run {
                    logger.info { "Not found secret key, generate one" }
                    val secretKey = EncryptUtils.generateAESKey()
                    secretKeyStore.write(EncryptUtils.secretKeyToString(secretKey))
                    secretKey
                }
            val encryptData = EncryptUtils.encryptData(secretKey, data)
            filePersist.saveBytes(encryptData)
            GeneralSecureStore(secureKeyPair, secureKeyPairSerializer, secureIO)
        }
}
