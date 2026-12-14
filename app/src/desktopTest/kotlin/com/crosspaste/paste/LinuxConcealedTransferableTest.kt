package com.crosspaste.paste

import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.SystemFlavorMap
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class LinuxConcealedTransferableTest {

    @Test
    fun `carries the text, our origin marker and the hint under its X11 target name`() {
        val transferable = LinuxConcealedTransferable("hunter2")

        assertEquals("hunter2", transferable.getTransferData(DataFlavor.stringFlavor))
        assertContains(transferable.transferDataFlavors, PasteDataFlavors.CROSSPASTE_ORIGIN_FLAVOR)

        val hint = LinuxConcealedTransferable.HINT_FLAVOR
        assertContains(transferable.transferDataFlavors, hint)
        assertEquals("secret", (transferable.getTransferData(hint) as InputStream).readBytes().decodeToString())
        assertContains(
            (SystemFlavorMap.getDefaultFlavorMap() as SystemFlavorMap).getNativesForFlavor(hint),
            PasswordManagerHints.LINUX_PASSWORD_MANAGER_HINT,
        )
    }

    @Test
    fun `the cleared clipboard still offers an empty text so Wayland accepts the selection`() {
        val contents = WaylandClipboardContents.create(LinuxConcealedTransferable(""))

        assertEquals("", contents.getValue("text/plain")()?.decodeToString())
        assertContains(contents.keys, PasteDataFlavors.CROSSPASTE_ORIGIN_MIME)
    }
}
