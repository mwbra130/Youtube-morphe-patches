package app.morphe.patches.youtube.layout.buttons.overlay

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.youtube.layout.player.icons.TOUCH_IMAGE_VIEW_CLASS
import app.morphe.patches.youtube.misc.extension.sharedExtensionPatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.Opcode

private const val NATIVE_SCALE_EXTENSION =
    "Lapp/morphe/extension/youtube/videoplayer/NativeOverlayButtonScale;"
private const val CANVAS = "Landroid/graphics/Canvas;"
private const val IMAGE_VIEW = "Landroid/widget/ImageView;"
private const val VIEW = "Landroid/view/View;"

internal val nativeOverlayButtonScalePatch = patch {
    dependsOn(sharedExtensionPatch)

    execute {
        // YouTube 21.50.524: the native top, middle and bottom player icons
        // use TouchImageView, which directly extends ImageView and does not
        // override draw or onDraw. Validate these facts before adding hooks.
        val imageClass = mutableClassDefBy(TOUCH_IMAGE_VIEW_CLASS)
        val superType = imageClass.superclass
        check(superType == IMAGE_VIEW) { "Unexpected TouchImageView superclass: $superType" }

        fun addDrawOverride(name: String, access: AccessFlags, instructions: String) {
            check(imageClass.methods.none {
                it.name == name && it.parameterTypes.map { parameter -> parameter.toString() } == listOf(CANVAS)
            }) { "TouchImageView already overrides $name" }
            val method = ImmutableMethod(
                imageClass.type, name,
                listOf(ImmutableMethodParameter(CANVAS, null, null)),
                "V", access.value, null, null, MutableMethodImplementation(3)
            ).toMutable()
            method.addInstructions(0, instructions)
            imageClass.methods.add(method)
        }

        addDrawOverride("draw", AccessFlags.PUBLIC, """
            invoke-static { p0, p1 }, $NATIVE_SCALE_EXTENSION->beginDraw($VIEW$CANVAS)I
            move-result v0
            invoke-super { p0, p1 }, $IMAGE_VIEW->draw(${CANVAS})V
            invoke-static { p0, p1, v0 }, $NATIVE_SCALE_EXTENSION->endDraw($VIEW${CANVAS}I)V
            return-void
        """)
        addDrawOverride("onDraw", AccessFlags.PROTECTED, """
            invoke-static { p0, p1 }, $NATIVE_SCALE_EXTENSION->beginContent($IMAGE_VIEW$CANVAS)I
            move-result v0
            invoke-super { p0, p1 }, $IMAGE_VIEW->onDraw(${CANVAS})V
            invoke-static { p1, v0 }, $NATIVE_SCALE_EXTENSION->endContent(${CANVAS}I)V
            return-void
        """)

        // Top-row buttons are not TouchImageViews: autoplay is a
        // SwipeDisabledSwitch, Cast is a MediaRouteButton / MdxEntryPointButton.
        // Hook their draw methods; the extension gates by view id and a
        // player/overlay ancestor, so other uses of these classes are untouched.
        listOf(
            "Lcom/google/android/apps/youtube/app/common/ui/SwipeDisabledSwitch;",
            "Landroidx/mediarouter/app/MediaRouteButton;",
            "Lcom/google/android/libraries/youtube/mdx/mediaroute/entrypoint/MdxEntryPointButton;"
        ).forEach { classType ->
            // Class names move between app versions; a missing one must not fail the patch.
            if (classDefByOrNull(classType) == null) return@forEach
            val classDef = mutableClassDefBy(classType)
            val existing = classDef.methods.firstOrNull {
                it.name == "draw" && it.parameterTypes.map { parameter -> parameter.toString() } == listOf(CANVAS)
            }
            if (existing == null) {
                val method = ImmutableMethod(
                    classDef.type, "draw",
                    listOf(ImmutableMethodParameter(CANVAS, null, null)),
                    "V", AccessFlags.PUBLIC.value, null, null, MutableMethodImplementation(3)
                ).toMutable()
                method.addInstructions(0, """
                    invoke-static { p0, p1 }, $NATIVE_SCALE_EXTENSION->beginTopDraw($VIEW$CANVAS)V
                    invoke-super { p0, p1 }, ${classDef.superclass}->draw(${CANVAS})V
                    invoke-static { p0, p1 }, $NATIVE_SCALE_EXTENSION->endTopDraw($VIEW${CANVAS})V
                    return-void
                """)
                classDef.methods.add(method)
            } else {
                existing.addInstructions(0,
                    "invoke-static { p0, p1 }, $NATIVE_SCALE_EXTENSION->beginTopDraw($VIEW$CANVAS)V")
                val returns = existing.implementation!!.instructions
                    .mapIndexedNotNull { index, instruction ->
                        if (instruction.opcode == Opcode.RETURN_VOID) index else null
                    }
                returns.reversed().forEach { index ->
                    existing.addInstructions(index,
                        "invoke-static { p0, p1 }, $NATIVE_SCALE_EXTENSION->endTopDraw($VIEW${CANVAS})V")
                }
            }
        }
    }
}
