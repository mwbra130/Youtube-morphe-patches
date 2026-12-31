/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.music.layout.compactplayer

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.string
import app.morphe.patcher.util.addPatchInterface
import app.morphe.patches.music.misc.command.commandResolverHookPatch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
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
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PREFIX = "morphe_music_compact_player"
private const val EXTENSION_CLASS = "app.morphe.extension.music.patches.CompactPlayerLayoutView"
private val EXTENSION_TYPE = "L${EXTENSION_CLASS.replace('.', '/')};"
private const val BOTTOM_SHEET_BEHAVIOR = "Lcom/google/android/material/bottomsheet/BottomSheetBehavior;"
private const val WATCH_LAYOUT = "Lcom/google/android/apps/youtube/music/watchpage/ui/WatchWhileLayout;"
private val QUEUE_INTERFACE = "${EXTENSION_TYPE.removeSuffix(";")}\$QueueBehavior;"

@Suppress("unused")
val compactPlayerLayoutPatch = patch(
    name = "Custom player layout",
    description = "Repositions player actions and adds a scrollable portrait player with inline lyrics and a queue shortcut."
) {
    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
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
                    SwitchPreference("${PREFIX}_lyrics", summary = true),
                    SwitchPreference("${PREFIX}_collapse_empty", summary = true),
                    SwitchPreference("morphe_music_spotify_player", summary = true),
                    SwitchPreference("morphe_music_scrollable_player_lyric_preview", summary = true),
                    SwitchPreference("morphe_music_scrollable_player_inline_lyrics", summary = true),
                    SwitchPreference("morphe_music_scrollable_player_song_details", summary = true),
                    SwitchPreference("morphe_music_scrollable_player_lyric_stats", summary = true),
                    SwitchPreference("morphe_music_scrollable_player_artist_details", summary = true),
                    SwitchPreference("morphe_music_scrollable_player_related_tracks", summary = true),
                    SwitchPreference("morphe_music_scrollable_player_explicit_badge", summary = true)
                )
            )
        )

        hookElement("L${EXTENSION_CLASS.replace('.', '/')};->captureActionTitles")

        val from = Fingerprint(
            definingClass = BOTTOM_SHEET_BEHAVIOR,
            parameters = listOf("Landroid/view/View;"),
            returnType = BOTTOM_SHEET_BEHAVIOR
        ).method
        val setState = Fingerprint(
            definingClass = BOTTOM_SHEET_BEHAVIOR,
            parameters = listOf("I"),
            filters = listOf(string(" should not be set externally."))
        ).method
        mutableClassDefBy(BOTTOM_SHEET_BEHAVIOR).addPatchInterface(
            QUEUE_INTERFACE, "patch_setState", setState
        )
        Fingerprint(definingClass = EXTENSION_TYPE, name = "behaviorOf").method.addInstructions(
            0,
            """
                invoke-static { p0 }, $from
                move-result-object p0
                return-object p0
            """
        )

        val measure = Fingerprint(definingClass = WATCH_LAYOUT, name = "onMeasure").method
        val peekCalls = measure.implementation!!.instructions.withIndex().filter { (_, instruction) ->
            val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            ref?.definingClass == BOTTOM_SHEET_BEHAVIOR
                    && ref.parameterTypes == listOf("I") && ref.returnType == "V"
        }
        check(peekCalls.size == 2)
        val peekReadIndex = peekCalls.last().index - 2
        val peekRead = measure.getInstruction<ReferenceInstruction>(peekReadIndex)
        val peekField = peekRead.reference as FieldReference
        check(peekRead.opcode == Opcode.IGET && peekField.type == "I"
                && peekField.definingClass == WATCH_LAYOUT)
        mutableClassDefBy(WATCH_LAYOUT).methods.forEach { method ->
            val reads = method.implementation?.instructions?.withIndex()?.filter { (_, instruction) ->
                instruction.opcode == Opcode.IGET
                        && (instruction as ReferenceInstruction).reference == peekField
            }?.map { it.index }?.asReversed().orEmpty()
            reads.forEach { index ->
                val register = method.getInstruction<TwoRegisterInstruction>(index).registerA
                method.addInstructions(
                    index + 1,
                    """
                        invoke-static/range { v$register .. v$register }, $EXTENSION_TYPE->queuePeekHeight(I)I
                        move-result v$register
                    """
                )
            }
        }

        resourceXml("res/layout/playback_controls.xml").use { layout ->
            val controls = layout.elementByAttribute("android:id", "@id/controls_container")
            controls.parent!!.insertChild(controls.index + 1, EXTENSION_CLASS) {
                setAttribute("android:layout_width", "match_parent")
                setAttribute("android:layout_height", "wrap_content")
                setAttribute("android:layout_below", "@id/controls_container")
                setAttribute("android:visibility", "gone")
            }
        }
    }
}
