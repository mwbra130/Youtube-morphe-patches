package app.morphe.patches.music.misc.androidauto

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import com.android.tools.smali.dexlib2.AccessFlags

private const val DESKCLOCK_PACKAGE = "com.google.android.deskclock"
private const val HOME_MEDIA_ID = "morphe:aa:home"
private const val PIVOT_HOME_RESOURCE = "pivot_home"
private const val HOME_TITLE_FALLBACK = "Home"
private const val CONTENT_STYLE_SINGLE_ITEM_HINT =
    "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT"
private const val BROWSE_REQUEST_CLASS =
    $$"Lapp/morphe/extension/music/patches/AndroidAutoPatch$BrowseRequest;"
private const val ANDROID_AUTO_PATCH_CLASS =
    "Lapp/morphe/extension/music/patches/AndroidAutoPatch;"
private const val THIRD_PARTY_PATCH_CLASS =
    "Lapp/morphe/extension/music/patches/AndroidAutoThirdPartyAppsPatch;"
private const val RESOURCE_UTILS_CLASS = "Lapp/morphe/extension/shared/ResourceUtils;"
private const val BUG_LOG_CLASS =
    "Lapp/morphe/extension/music/patches/ClockAlarmBugLog;"

/**
 * The load-children request stores the caller package in a nested object.
 * Check every nested String field so the intercept does not depend on one
 * obfuscated field name.
 */
private fun deskclockIdentityChecks(
    requestType: String,
    deskclockLabel: String,
    nextLabelPrefix: String,
): String {
    val requestFields = classDefBy(requestType).instanceFields
        .filter {
            it.type.startsWith("L") &&
                it.type != "Ljava/lang/String;" &&
                it.type != "Landroid/os/Bundle;" &&
                it.accessFlags and AccessFlags.STATIC.value == 0
        }
        .map { field -> field.name to field.type }
    if (requestFields.isEmpty()) {
        throw PatchException("YouTube Music: browse request shape was not found.")
    }
    val checks = requestFields.flatMap { field ->
        val stringFields = try {
            classDefBy(field.second).instanceFields
                .filter {
                    it.type == "Ljava/lang/String;" &&
                        it.accessFlags and AccessFlags.STATIC.value == 0
                }
                .map { it.name }
        } catch (_: Exception) {
            emptyList()
        }
        stringFields.map { subField -> field to subField }
    }
    if (checks.isEmpty()) {
        throw PatchException("YouTube Music: browse request identity was not found.")
    }
    return checks.mapIndexed { index, (field, subField) ->
        """
            iget-object v2, v0, $requestType->${field.first}:${field.second}
            if-eqz v2, :${nextLabelPrefix}_$index
            iget-object v2, v2, ${field.second}->$subField:Ljava/lang/String;
            invoke-virtual {v1, v2}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
            move-result v2
            if-nez v2, :$deskclockLabel
            :${nextLabelPrefix}_$index
        """.trimIndent()
    }.joinToString("\n")
}

private fun bugEventSmali(prefix: String, suffix: String): String = """
    const-string v0, "$prefix$suffix"
    invoke-static {v0}, $BUG_LOG_CLASS->event(Ljava/lang/String;)V
""".trimIndent()

private fun bugEventBoolSmali(prefix: String, suffix: String): String = """
    move-result v3
    const-string v0, "$prefix$suffix"
    invoke-static {v0, v3}, $BUG_LOG_CLASS->eventBool(Ljava/lang/String;Z)V
""".trimIndent()

private fun clockAlarmInterceptSmali(checkCode: String, prefix: String): String = """
    ${bugEventSmali(prefix, "_intercept_entry")}
    move-object/from16 v0, p1
    const-string v1, "$DESKCLOCK_PACKAGE"
    $checkCode
    ${bugEventSmali(prefix, "_identity_no_match")}
    move-object/from16 v0, p1
    check-cast v0, $BROWSE_REQUEST_CLASS
    invoke-interface {v0}, $BROWSE_REQUEST_CLASS->patch_getRequestedMediaId()Ljava/lang/String;
    move-result-object v2
    const-string v1, "$DESKCLOCK_PACKAGE"
    invoke-virtual {v1, v2}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v2
    if-eqz v2, :${prefix}_check_home
    ${bugEventSmali(prefix, "_requested_deskclock_fallback")}
    goto :${prefix}_deskclock
    :${prefix}_check_home
    move-object/from16 v0, p1
    check-cast v0, $BROWSE_REQUEST_CLASS
    invoke-interface {v0}, $BROWSE_REQUEST_CLASS->patch_getRequestedMediaId()Ljava/lang/String;
    move-result-object v2
    const-string v1, "$HOME_MEDIA_ID"
    invoke-virtual {v1, v2}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v2
    if-eqz v2, :${prefix}_fallthrough
    const-string v0, "$HOME_MEDIA_ID"
    invoke-static {v0}, $THIRD_PARTY_PATCH_CLASS->allowMediaBrowser(Ljava/lang/String;)Z
    ${bugEventBoolSmali(prefix, "_allow_home")}
    goto :${prefix}_handle
    :${prefix}_fallthrough
    ${bugEventSmali(prefix, "_fallthrough_original")}
    goto :${prefix}_original
    :${prefix}_deskclock
    ${bugEventSmali(prefix, "_deskclock_branch")}
    const-string v0, "$DESKCLOCK_PACKAGE"
    invoke-static {v0}, $THIRD_PARTY_PATCH_CLASS->allowMediaBrowser(Ljava/lang/String;)Z
    ${bugEventBoolSmali(prefix, "_allow_deskclock")}
    move-object/from16 v0, p1
    check-cast v0, $BROWSE_REQUEST_CLASS
    invoke-interface {v0}, $BROWSE_REQUEST_CLASS->patch_getRequestedMediaId()Ljava/lang/String;
    move-result-object v2
    const-string v1, "$DESKCLOCK_PACKAGE"
    invoke-virtual {v1, v2}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v2
    if-eqz v2, :${prefix}_handle
    ${bugEventSmali(prefix, "_deliver_home_item")}
    const-string v9, "$PIVOT_HOME_RESOURCE"
    invoke-static {v9}, $RESOURCE_UTILS_CLASS->getString(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v9
    if-nez v9, :${prefix}_title_ready
    const-string v9, "$HOME_TITLE_FALLBACK"
    :${prefix}_title_ready
    new-instance v7, Landroid/os/Bundle;
    invoke-direct {v7}, Landroid/os/Bundle;-><init>()V
    const-string v8, "$CONTENT_STYLE_SINGLE_ITEM_HINT"
    const/4 v6, 0x1
    invoke-virtual {v7, v8, v6}, Landroid/os/BaseBundle;->putInt(Ljava/lang/String;I)V
    new-instance v0, Landroid/support/v4/media/MediaDescriptionCompat;
    const-string v1, "$HOME_MEDIA_ID"
    move-object v2, v9
    const-string v3, ""
    move-object v4, v3
    const/4 v5, 0x0
    const/4 v6, 0x0
    const/4 v8, 0x0
    invoke-direct/range {v0 .. v8}, Landroid/support/v4/media/MediaDescriptionCompat;-><init>(Ljava/lang/String;Ljava/lang/CharSequence;Ljava/lang/CharSequence;Ljava/lang/CharSequence;Landroid/graphics/Bitmap;Landroid/net/Uri;Landroid/os/Bundle;Landroid/net/Uri;)V
    new-instance v1, Landroid/support/v4/media/MediaBrowserCompat${'$'}MediaItem;
    const/4 v2, 0x1
    invoke-direct {v1, v0, v2}, Landroid/support/v4/media/MediaBrowserCompat${'$'}MediaItem;-><init>(Landroid/support/v4/media/MediaDescriptionCompat;I)V
    new-instance v3, Ljava/util/ArrayList;
    invoke-direct {v3}, Ljava/util/ArrayList;-><init>()V
    invoke-virtual {v3, v1}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
    move-object/from16 v0, p1
    check-cast v0, $BROWSE_REQUEST_CLASS
    invoke-interface {v0, v3}, $BROWSE_REQUEST_CLASS->patch_deliverBrowseItems(Ljava/util/List;)V
    ${bugEventSmali(prefix, "_delivered_home_item")}
    return-void
    :${prefix}_handle
    move-object/from16 v0, p1
    check-cast v0, $BROWSE_REQUEST_CLASS
    invoke-static {v0}, $ANDROID_AUTO_PATCH_CLASS->handleBrowseRequest($BROWSE_REQUEST_CLASS)Z
    ${bugEventBoolSmali(prefix, "_handle_browse_request")}
    if-eqz v3, :${prefix}_handle_false
    return-void
    :${prefix}_handle_false
    ${bugEventSmali(prefix, "_handle_false_original")}
    :${prefix}_original
    nop
""".trimIndent()

/**
 * Google Clock browses YouTube Music for alarm sounds through the media
 * browser service. Stock sends a Premium-required empty list for a free
 * account before the content supplier runs, so the intercept sits at the
 * browse controller entry and again at the supplier as a backup. The
 * deskclock root delivers one browsable Home item, and the Home request is
 * served by the Android Auto phone-browse path. Intercept branch logging
 * only writes when the bug file patch has enabled it.
 */
@Suppress("unused")
val clockAlarmBrowsePatch = patch(
    name = "Allow Google Clock alarm browsing",
    description = "Lets Google Clock browse YouTube Music for alarm sounds. " +
        "Use it with the Android Auto and Android Auto third-party apps patches. " +
        "It does not change Premium status.",
) {
    dependsOn(
        sharedExtensionPatch,
        androidAutoPatch,
        androidAutoThirdPartyAppsPatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        val controllerMethod = BrowseControllerFingerprint.method
        val controllerRegisters = controllerMethod.implementation?.registerCount
            ?: throw PatchException("YouTube Music: browse method has no implementation.")
        if (controllerRegisters < 10) {
            throw PatchException("YouTube Music: browse method has too few registers.")
        }
        val controllerRequestType = controllerMethod.parameterTypes.single().toString()
        controllerMethod.addInstructions(
            0,
            clockAlarmInterceptSmali(
                deskclockIdentityChecks(
                    controllerRequestType,
                    "clock_alarm_controller_deskclock",
                    "clock_alarm_controller_next",
                ),
                "clock_alarm_controller",
            ),
        )
        val method = BrowseRequestHandlerFingerprint.method
        val registerCount = method.implementation?.registerCount
            ?: throw PatchException("YouTube Music: browse method has no implementation.")
        if (registerCount < 10) {
            throw PatchException("YouTube Music: browse method has too few registers.")
        }
        val requestType = method.parameterTypes.single().toString()
        method.addInstructions(
            0,
            clockAlarmInterceptSmali(
                deskclockIdentityChecks(
                    requestType,
                    "clock_alarm_deskclock",
                    "clock_alarm_next",
                ),
                "clock_alarm",
            ),
        )
    }
}
