/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.music.layout.compactplayer

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patches.music.misc.command.commandResolverHookPatch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.playservice.is_9_39_or_greater
import app.morphe.patches.music.misc.playservice.versionCheckPatch
import app.morphe.patches.music.misc.proto.elementProtoParserHookPatch
import app.morphe.patches.music.misc.settings.PreferenceScreen
import app.morphe.patches.music.misc.settings.settingsPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.music.video.information.musicVideoInformationPatch
import app.morphe.patches.shared.misc.fix.proto.fixProtoLibraryPatch
import app.morphe.patches.shared.misc.proto.hookElement
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference.Sorting
import app.morphe.patches.shared.misc.settings.preference.SwitchPreference

private const val PREFIX = "morphe_music_compact_player"
private const val EXTENSION_CLASS = "app.morphe.extension.music.patches.CompactPlayerLayoutView"

@Suppress("unused")
val compactPlayerLayoutPatch = patch(
    name = "Custom player layout",
    description = "Adds independent options to reposition player actions, show a playlist button by the song title, and preview lyrics below the controls."
) {
    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
        versionCheckPatch,
        elementProtoParserHookPatch,
        commandResolverHookPatch,
        musicVideoInformationPatch,
        fixProtoLibraryPatch
    )

    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        PreferenceScreen.PLAYER.addPreferences(
            PreferenceScreenPreference(
                key = "${PREFIX}_screen",
                summaryKey = "${PREFIX}_screen_summary",
                sorting = Sorting.UNSORTED,
                preferences = setOf(
                    SwitchPreference("${PREFIX}_share", summary = true),
                    SwitchPreference("${PREFIX}_queue", summary = true),
                    SwitchPreference("${PREFIX}_devices", summary = true),
                    SwitchPreference("${PREFIX}_playlist", summary = true),
                    SwitchPreference("${PREFIX}_lyrics", summary = true)
                )
            )
        )

        hookElement("L${EXTENSION_CLASS.replace('.', '/')};->captureActionTitles")

        val layouts = mutableListOf("res/layout/watch_while_layout.xml")
        if (is_9_39_or_greater) layouts += "res/layout/watch_while_layout_player.xml"

        layouts.forEach { playerLayout ->
            resourceXml(playerLayout).use { layout ->
                val actionBar = layout.elementByAttribute("android:id", "@id/video_action_bar")
                actionBar.parent!!.insertChild(actionBar.index + 1, EXTENSION_CLASS) {
                    setAttribute("android:layout_width", "0dp")
                    setAttribute("android:layout_height", "0dp")
                    setAttribute("android:visibility", "gone")
                }
            }
        }
    }
}
