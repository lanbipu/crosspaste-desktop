package com.crosspaste.platform.macos

import com.crosspaste.platform.macos.api.MacosApi
import com.crosspaste.platform.macos.api.MacosApi.Companion.getString
import com.sun.jna.ptr.IntByReference

/** A keychain item could not be read: access denied, keychain locked, or any other OSStatus. */
class KeychainReadException(
    val status: Int,
) : Exception("Keychain read failed with OSStatus $status")

object MacosKeychainHelper {

    private const val ERR_SEC_SUCCESS = 0

    private const val ERR_SEC_ITEM_NOT_FOUND = -25300

    /**
     * Returns null only when there is no such item.
     *
     * @throws KeychainReadException when the item may exist but could not be read.
     */
    fun getPassword(
        service: String,
        account: String,
    ): String? {
        val status = IntByReference()
        val password = getString(MacosApi.INSTANCE.getPassword(service, account, status))
        return when (status.value) {
            ERR_SEC_SUCCESS, ERR_SEC_ITEM_NOT_FOUND -> password
            else -> throw KeychainReadException(status.value)
        }
    }

    fun setPassword(
        service: String,
        account: String,
        password: String,
    ): Boolean = MacosApi.INSTANCE.setPassword(service, account, password)

    fun updatePassword(
        service: String,
        account: String,
        password: String,
    ): Boolean = MacosApi.INSTANCE.updatePassword(service, account, password)

    fun deletePassword(
        service: String,
        account: String,
    ): Boolean = MacosApi.INSTANCE.deletePassword(service, account)
}
