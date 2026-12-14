package com.crosspaste.paste

import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.SystemFlavorMap
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.ByteArrayInputStream

/**
 * A received secret as an X11 selection: the text, the KDE password-manager hint
 * that makes clipboard managers skip it, and our origin marker so that we do not
 * pick up our own write and send it on.
 */
class LinuxConcealedTransferable(
    private val text: String,
) : Transferable {

    override fun getTransferDataFlavors(): Array<DataFlavor> =
        arrayOf(DataFlavor.stringFlavor, PasteDataFlavors.CROSSPASTE_ORIGIN_FLAVOR, HINT_FLAVOR)

    override fun isDataFlavorSupported(flavor: DataFlavor?): Boolean = transferDataFlavors.any { it == flavor }

    override fun getTransferData(flavor: DataFlavor?): Any =
        when (flavor) {
            DataFlavor.stringFlavor -> text
            // A fresh stream per read: AWT may convert a target more than once.
            PasteDataFlavors.CROSSPASTE_ORIGIN_FLAVOR ->
                ByteArrayInputStream(PasteDataFlavors.CROSSPASTE_ORIGIN_MARKER.encodeToByteArray())
            HINT_FLAVOR -> ByteArrayInputStream(HINT_VALUE.encodeToByteArray())
            else -> throw UnsupportedFlavorException(flavor)
        }

    companion object {
        const val HINT_VALUE = "secret"

        // The hint's target name is not a MIME type, so it cannot name a DataFlavor
        // itself: AWT exports this stand-in under the name registered here.
        val HINT_FLAVOR: DataFlavor =
            DataFlavor("application/x-crosspaste-concealed;class=java.io.InputStream").also { flavor ->
                (SystemFlavorMap.getDefaultFlavorMap() as? SystemFlavorMap)
                    ?.addUnencodedNativeForFlavor(flavor, PasswordManagerHints.LINUX_PASSWORD_MANAGER_HINT)
            }
    }
}
