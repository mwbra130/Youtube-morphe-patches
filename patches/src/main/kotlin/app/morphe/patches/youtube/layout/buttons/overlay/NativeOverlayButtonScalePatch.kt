package app.morphe.patches.youtube.layout.buttons.overlay

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.youtube.layout.player.icons.TOUCH_IMAGE_VIEW_CLASS
import app.morphe.patches.youtube.misc.extension.sharedExtensionPatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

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

        // Top-row autoplay and Cast buttons are not TouchImageViews and their
        // class names move between versions, so the extension scales them by
        // view id from the controls layout instead of hooking their classes.
    }
}
