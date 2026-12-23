/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.music.layout.disableupdates

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.morphe.patches.shared.misc.settings.preference.SwitchPreference
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.settings.PreferenceScreen
import app.morphe.patches.music.misc.settings.settingsPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.youtube.layout.disableupdates.CronetHeaderFingerprint

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/DisableLayoutUpdatesPatch;"

@Suppress("unused")
val disableLayoutUpdatesPatch = patch(
    name = "Disable layout updates",
    description = "Adds an option to disable server side layout updates and use an older UI.",
) {
    dependsOn(sharedExtensionPatch, settingsPatch)

    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        PreferenceScreen.MISC.addPreferences(
            SwitchPreference("morphe_music_disable_layout_updates", summary = true)
        )

        CronetHeaderFingerprint.clearMatch()
        CronetHeaderFingerprint.let {
            it.method.addInstructions(
                it.instructionMatches.first().index,
                """
                    invoke-static { p1, p2 }, $EXTENSION_CLASS->disableLayoutUpdates(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
                    move-result-object p2
                """
            )
        }
    }
}
