package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import java.util.logging.Logger

// Guidance without ducking (not in upstream): Maps' one AudioManager.requestAudioFocus(AudioFocusRequest) goes through
// GuidanceFocus, which answers "granted" itself for a spoken direction while the switch is on. In 120003.E Maps calls it
// through an R8 API outline (hd's m); the outline's callers are changed, not the outline, and abandoning stays Maps' own.
// Required: exactly one call, with two registers; else the patch fails.

private const val GUIDANCE_FOCUS_CLASS = "Lapp/morphe/extension/mapsautomotive/patches/GuidanceFocus;"
private const val FOCUS_AUDIO_MANAGER = "Landroid/media/AudioManager;"
private const val FOCUS_REQUEST = "Landroid/media/AudioFocusRequest;"
private const val REQUEST_AUDIO_FOCUS = "$FOCUS_AUDIO_MANAGER->requestAudioFocus($FOCUS_REQUEST)I"
private val guidanceFocusLogger = Logger.getLogger("app.morphe.patches.mapsautomotive.GuidanceFocusPatch")

@Suppress("unused")
val guidanceFocusPatch = bytecodePatch(
    name = "Guidance without ducking",
    description = "Omoda C5 only: keeps the music at its volume while Maps speaks a direction. Off by default: turn it on " +
        "in the Keep music volume during directions row in Settings.",
    default = true,
) {
    compatibleWith(compatibility)
    dependsOn(automotiveMicroGPatch, bydBatteryPatch) // its manifest entry lets Android 11 show C5 App

    execute {
        requireExtensionMethod(GUIDANCE_FOCUS_CLASS, "request", listOf(FOCUS_AUDIO_MANAGER, FOCUS_REQUEST), "I")
        val outlines = mutableSetOf<String>()
        val calls = mutableListOf<Pair<Method, Int>>()
        classDefForEach { classDef ->
            if (!classDef.type.contains("ExternalSyntheticApiModelOutline")) return@classDefForEach
            classDef.methods.forEach { method ->
                if (method.implementation?.instructions?.any { memberKey(it) == REQUEST_AUDIO_FOCUS } == true) {
                    outlines += "${method.definingClass}->${method.name}(${method.parameterTypes.joinToString("")})${method.returnType}"
                }
            }
        }
        classDefForEach { classDef ->
            if (classDef.type.startsWith("Lapp/morphe/extension/") || classDef.type.contains("ExternalSyntheticApiModelOutline")) {
                return@classDefForEach
            }
            classDef.methods.forEach { method ->
                method.implementation?.instructions?.forEachIndexed { index, instruction ->
                    if ((instruction as? ReferenceInstruction)?.reference !is MethodReference) return@forEachIndexed
                    val key = memberKey(instruction)
                    if (key == REQUEST_AUDIO_FOCUS || key in outlines) calls += method to index
                }
            }
        }
        val (method, index) = calls.singleOrNull()
            ?: throw PatchException("Expected one audio focus request in Maps, found ${calls.joinToString { "${it.first}" }}")
        val call = method.implementation!!.instructions.elementAt(index) as? FiveRegisterInstruction
        if (call?.registerCount != 2) throw PatchException("Unexpected audio focus request in $method")
        mutableMethodOf(method).replaceInstruction(
            index,
            "invoke-static { v${call.registerC}, v${call.registerD} }, " +
                "$GUIDANCE_FOCUS_CLASS->request($FOCUS_AUDIO_MANAGER$FOCUS_REQUEST)I",
        )
        guidanceFocusLogger.info("Guidance without ducking: the focus request in $method")
        listOf("getSettingsTitle", "getSettingsSummary").forEach {
            requireExtensionMethod(GUIDANCE_FOCUS_CLASS, it, listOf("Landroid/content/Context;"), "Ljava/lang/String;")
        }
        requireExtensionMethod(
            GUIDANCE_FOCUS_CLASS, "getSettingsAction",
            listOf("Landroid/content/Context;", "Landroid/view/View;"), "Ljava/lang/Runnable;",
        )
        IncludedFeatures.settingsRows += GUIDANCE_FOCUS_CLASS
        IncludedFeatures.features += "guidance_no_duck"
    }
}
