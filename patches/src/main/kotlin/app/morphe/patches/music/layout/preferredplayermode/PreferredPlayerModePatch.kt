/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.music.layout.preferredplayermode

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addPatchInterface
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.settings.PreferenceScreen
import app.morphe.patches.music.misc.settings.settingsPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.music.video.information.musicVideoInformationPatch
import app.morphe.patches.shared.misc.settings.preference.ListPreference

private const val TOGGLE = "Lcom/google/android/apps/youtube/music/player/audiovideoswitcher/ui/AudioVideoSwitcherToggleView;"
private const val EXTENSION = "Lapp/morphe/extension/music/patches/PreferredPlayerModePatch;"
private const val SELECTION = "Lapp/morphe/extension/music/patches/PreferredPlayerModePatch\$SongSelection;"

@Suppress("unused")
val preferredPlayerModePatch = patch(
    name = "Preferred playback mode",
    description = "Adds an option to prefer audio or video when the native player switch is available."
) {
    dependsOn(sharedExtensionPatch, settingsPatch, musicVideoInformationPatch)
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        PreferenceScreen.PLAYER.addPreferences(ListPreference("morphe_music_preferred_player_mode"))

        val selected = Fingerprint(
            definingClass = TOGGLE,
            parameters = emptyList(),
            returnType = "Z",
            filters = listOf(methodCall(definingClass = "Landroid/view/View;", name = "getId"))
        ).method
        mutableClassDefBy(TOGGLE).addPatchInterface(SELECTION, "patch_isSongSelected", selected)
        Fingerprint(
            definingClass = TOGGLE,
            parameters = listOf("Z"),
            returnType = "V",
            filters = listOf(methodCall(name = "setImageDrawable"), methodCall(name = "setImageTintList"))
        ).method.addInstruction(
            0,
            "invoke-static/range { p0 .. p0 }, $EXTENSION->onModeBound(Landroid/view/View;)V"
        )
    }
}
