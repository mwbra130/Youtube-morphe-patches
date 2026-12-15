package app.morphe.patches.music.misc.androidauto

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val BUG_LOG_CLASS =
    "Lapp/morphe/extension/music/patches/ClockAlarmBugLog;"

/**
 * Writes the shared clock-ytm-bug file to Downloads so one upload shows
 * whether the Google Clock browse intercept ran, which branch it took, and
 * what was sent back. Depends on the browse patch so these hooks insert in
 * front of the intercept.
 */
@Suppress("unused")
val clockAlarmBugFilePatch = patch(
    name = "YouTube Music bug file (test)",
    description = "Saves a bug file to Downloads for Google Clock alarm browsing. " +
        "Leave it off for normal use.",
    default = false,
) {
    dependsOn(
        sharedExtensionPatch,
        clockAlarmBrowsePatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {

        val onCreateMethod = MusicBrowserServiceOnCreateFingerprint.method
        if (onCreateMethod.implementation?.registerCount != 17) {
            throw PatchException(
                "YouTube Music: diagnostic target was not found: MusicBrowserServiceOnCreateFingerprint",
            )
        }
        onCreateMethod.addInstructions(
            0,
            """
                move-object/from16 v0, p0
                check-cast v0, Landroid/content/Context;
                invoke-static {v0}, $BUG_LOG_CLASS->serviceOnCreate(Landroid/content/Context;)V
            """.trimIndent(),
        )

        val getRootMethod = MediaBrowserGetRootFingerprint.method
        if (getRootMethod.implementation?.registerCount != 20) {
            throw PatchException("YouTube Music: diagnostic target was not found: MediaBrowserGetRootFingerprint")
        }
        val returnIndices = getRootMethod.instructions.indices.filter { index ->
            getRootMethod.instructions[index].opcode == Opcode.RETURN_OBJECT
        }
        if (returnIndices.isEmpty()) {
            throw PatchException("YouTube Music: diagnostic target was not found: MediaBrowserGetRootFingerprint")
        }
        for (index in returnIndices.sortedDescending()) {
            val returnRegister =
                (getRootMethod.instructions[index] as OneRegisterInstruction).registerA
            val loadRoot = if (returnRegister == 1) {
                "nop"
            } else {
                "move-object/from16 v1, v$returnRegister"
            }
            getRootMethod.addInstructions(
                index,
                """
                    $loadRoot
                    move-object/from16 v0, p0
                    check-cast v0, Landroid/content/Context;
                    invoke-static {v0, v1}, $BUG_LOG_CLASS->getRootExit(Landroid/content/Context;Ljava/lang/Object;)V
                """.trimIndent(),
            )
        }
        getRootMethod.addInstructions(
            0,
            """
                move-object/from16 v0, p0
                check-cast v0, Landroid/content/Context;
                move-object/from16 v1, p1
                move/from16 v2, p2
                move-object/from16 v3, p3
                invoke-static/range {v0 .. v3}, $BUG_LOG_CLASS->getRootEntry(Landroid/content/Context;Ljava/lang/String;ILandroid/os/Bundle;)V
            """.trimIndent(),
        )

        val loadChildrenMethod = MusicBrowserOnLoadChildrenFingerprint.method
        if (loadChildrenMethod.implementation?.registerCount != 23) {
            throw PatchException("YouTube Music: diagnostic target was not found: MusicBrowserOnLoadChildrenFingerprint")
        }
        loadChildrenMethod.addInstructions(
            0,
            """
                move-object/from16 v0, p0
                check-cast v0, Landroid/content/Context;
                move-object/from16 v1, p1
                invoke-static {v0, v1}, $BUG_LOG_CLASS->loadChildrenEntry(Landroid/content/Context;Ljava/lang/String;)V
            """.trimIndent(),
        )

        val controllerMethod = BrowseControllerFingerprint.method
        if (controllerMethod.implementation?.registerCount != 13) {
            throw PatchException("YouTube Music: diagnostic target was not found: BrowseControllerFingerprint")
        }
        val controllerReturnIndices = controllerMethod.instructions.indices.filter { index ->
            controllerMethod.instructions[index].opcode == Opcode.RETURN_VOID
        }
        for (index in controllerReturnIndices.sortedDescending()) {
            controllerMethod.addInstructions(
                index,
                """
                    const-string v0, "controller_exit"
                    move-object/from16 v1, p1
                    invoke-static {v0, v1}, $BUG_LOG_CLASS->request(Ljava/lang/String;Ljava/lang/Object;)V
                """.trimIndent(),
            )
        }
        controllerMethod.addInstructions(
            0,
            """
                const-string v0, "controller_entry"
                move-object/from16 v1, p1
                invoke-static {v0, v1}, $BUG_LOG_CLASS->request(Ljava/lang/String;Ljava/lang/Object;)V
            """.trimIndent(),
        )

        val supplierMethod = BrowseRequestHandlerFingerprint.method
        if (supplierMethod.implementation?.registerCount != 12) {
            throw PatchException(
                "YouTube Music: diagnostic target was not found: BrowseContentSupplierFingerprint",
            )
        }
        supplierMethod.addInstructions(
            0,
            """
                const-string v0, "supplier_entry"
                move-object/from16 v1, p1
                invoke-static {v0, v1}, $BUG_LOG_CLASS->request(Ljava/lang/String;Ljava/lang/Object;)V
            """.trimIndent(),
        )

        val sendMethod = DeliverBrowseItemsFingerprint.method
        if (sendMethod.implementation?.registerCount != 16) {
            throw PatchException("YouTube Music: diagnostic target was not found: DeliverBrowseItemsFingerprint")
        }
        sendMethod.addInstructions(
            0,
            """
                move-object/from16 v0, p0
                move-object/from16 v1, p1
                invoke-static {v0, v1}, $BUG_LOG_CLASS->sendResult(Ljava/lang/Object;Ljava/util/List;)V
            """.trimIndent(),
        )

        val premiumMethod = PremiumErrorResponseFingerprint.method
        if (premiumMethod.implementation?.registerCount != 14) {
            throw PatchException(
                "YouTube Music: diagnostic target was not found: PremiumErrorResponseFingerprint",
            )
        }
        premiumMethod.addInstructions(
            0,
            """
                move-object/from16 v0, p1
                invoke-static {v0}, $BUG_LOG_CLASS->premiumError(Ljava/lang/Object;)V
            """.trimIndent(),
        )

    }
}
