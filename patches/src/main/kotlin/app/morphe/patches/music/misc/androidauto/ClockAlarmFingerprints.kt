package app.morphe.patches.music.misc.androidauto

import app.morphe.patcher.Fingerprint
import com.android.tools.smali.dexlib2.AccessFlags

/** MusicBrowserService.onCreate, the earliest browse-service hook. */
internal object MusicBrowserServiceOnCreateFingerprint : Fingerprint(
    returnType = "V",
    parameters = emptyList(),
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    strings = listOf(
        "The session token has already been set",
        "Session token may not be null",
    ),
)

/** MusicBrowserService.onLoadChildren, before the load-children result is built. */
internal object MusicBrowserOnLoadChildrenFingerprint : Fingerprint(
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    strings = listOf(
        "MBS: onLoadChildren() threw an NPE.",
        "com.google.android.apps.youtube.music.mediabrowser.locale",
    ),
    custom = { method, _ ->
        method.parameterTypes.size == 3 &&
            method.parameterTypes[0] == "Ljava/lang/String;" &&
            method.parameterTypes[2] == "Landroid/os/Bundle;"
    },
)

/**
 * The browse controller that gates a load-children request before the content
 * supplier runs. A Premium-error empty list can be sent from here, so the
 * Google Clock intercept has to sit at this entry point as well.
 */
internal object BrowseControllerFingerprint : Fingerprint(
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    strings = listOf(
        "MBS: onLoadChildren() failed. Client not allowlisted for browsing: %s",
        "__EMPTY_ROOT_ID__",
    ),
    custom = { method, _ ->
        method.parameterTypes.size == 1 &&
            method.parameterTypes.single().startsWith("L")
    },
)

/** Receives the browse response that can carry the Premium-required error. */
internal object PremiumErrorResponseFingerprint : Fingerprint(
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    strings = listOf(
        "MBS: Online tree loaded with error message for client %s",
        "MBS: Empty tree received for client %s",
    ),
    custom = { method, _ ->
        method.parameterTypes.size == 1 &&
            method.parameterTypes.single().startsWith("L")
    },
)
