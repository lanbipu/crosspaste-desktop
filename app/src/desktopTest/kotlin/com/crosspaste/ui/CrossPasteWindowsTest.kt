package com.crosspaste.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrossPasteWindowsTest {

    @Test
    fun firstLaunch_showsMainWindowBeforeMarkingLaunchCompleted() {
        val actions = mutableListOf<String>()

        handleFirstLaunch(
            firstLaunch = true,
            firstLaunchCompleted = false,
            showMainWindow = { actions += "show" },
            markFirstLaunchCompleted = { actions += "complete" },
        )

        assertEquals(listOf("show", "complete"), actions)
    }

    @Test
    fun nonFirstLaunch_keepsMainWindowHidden() {
        val actions = mutableListOf<String>()

        handleFirstLaunch(
            firstLaunch = false,
            firstLaunchCompleted = false,
            showMainWindow = { actions += "show" },
            markFirstLaunchCompleted = { actions += "complete" },
        )

        assertEquals(emptyList(), actions)
    }

    @Test
    fun completedFirstLaunch_doesNotShowMainWindowAgain() {
        val actions = mutableListOf<String>()

        handleFirstLaunch(
            firstLaunch = true,
            firstLaunchCompleted = true,
            showMainWindow = { actions += "show" },
            markFirstLaunchCompleted = { actions += "complete" },
        )

        assertEquals(emptyList(), actions)
    }

    @Test
    fun shouldShowTray_respectsShowMenuBarIconOnMacos() {
        assertTrue(shouldShowTray(exiting = false, isMacos = true, showMenuBarIcon = true))
        assertFalse(shouldShowTray(exiting = false, isMacos = true, showMenuBarIcon = false))
    }

    @Test
    fun shouldShowTray_keepsTrayVisibleOnNonMacosRegardlessOfShowMenuBarIcon() {
        assertTrue(shouldShowTray(exiting = false, isMacos = false, showMenuBarIcon = true))
        assertTrue(shouldShowTray(exiting = false, isMacos = false, showMenuBarIcon = false))
    }

    @Test
    fun shouldShowTray_hidesTrayWhileExiting() {
        assertFalse(shouldShowTray(exiting = true, isMacos = true, showMenuBarIcon = true))
        assertFalse(shouldShowTray(exiting = true, isMacos = false, showMenuBarIcon = true))
    }

    @Test
    fun handleMacAppReopen_hidesSearchWindowBeforeShowingMainWindow() {
        val actions = mutableListOf<String>()

        handleMacAppReopen(
            hideSearchWindow = { actions += "hideSearch" },
            showMainWindow = { actions += "showMain" },
        )

        assertEquals(listOf("hideSearch", "showMain"), actions)
    }
}
