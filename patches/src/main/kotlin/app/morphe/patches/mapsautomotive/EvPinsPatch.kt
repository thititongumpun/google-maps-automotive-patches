package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.iface.Method

// Omoda C5 (not in upstream; added 2026-12-13): hands the map camera to C5EvPins, which draws C5 App's charging stations
// over the map. Does nothing without C5 App. Two cameras: Lvmd; (shared renderer, only in automatic safe mode, see
// MapRendererPatch) holds its map view; Lvlu; (legacy renderer) has only a Context, from which C5EvPins finds the view.
// shortcut: the classes are named as in Maps 26.11.300005.E, the only version this bundle supports; every member C5EvPins
// reflects is checked here so another version fails the build instead of the car. Move to a fingerprint with a second version.
private const val EV_CAMERA = "Lapp/morphe/extension/mapsautomotive/patches/C5EvPins;->camera"
private const val EV_POINT = "Luar;"
private const val EV_LEGACY_MAP = "Lvrh;"

private fun BytecodePatchContext.evMethod(type: String, name: String, parameters: List<String>): Method =
    classDefByOrNull(type)?.methods?.singleOrNull { it.name == name && it.parameterTypes.map(CharSequence::toString) == parameters }
        ?: throw PatchException("charger badges: no $type->$name(${parameters.joinToString("")})")

internal fun BytecodePatchContext.drawChargerPins() {
    val hooks = mapOf(
        "Lvmd;" to ("Landroid/view/View;" to "invoke-static/range { p0 .. p0 }, $EV_CAMERA(Ljava/lang/Object;)V"),
        "Lvlu;" to ("Lulo;Ltzi;Landroid/content/Context;Lalde;" to "invoke-static { p0, p3 }, $EV_CAMERA(Ljava/lang/Object;Landroid/content/Context;)V"),
    )
    if (evMethod(EV_POINT, "E", listOf("D", "D")).returnType != EV_POINT) throw PatchException("charger badges: $EV_POINT->E makes no point")
    evMethod(EV_LEGACY_MAP, "setGlThreadPriority", listOf("I"))
    val done = mutableListOf<String>()
    classDefForEach { classDef ->
        val (params, call) = hooks[classDef.type] ?: return@classDefForEach
        evMethod(classDef.type, "c", emptyList())
        val screen = evMethod(evMethod(classDef.type, "d", emptyList()).returnType, "h", listOf(EV_POINT)).returnType
        val floats = classDefByOrNull(screen)?.fields?.filter { it.type == "F" }?.map { it.name }.orEmpty()
        if (!floats.containsAll(listOf("b", "c"))) throw PatchException("charger badges: $screen has no b and c")
        classDef.methods.filter { it.name == "<init>" && params in it.parameterTypes.joinToString("") }.forEach {
            // Index 1 = right after Object.<init>; the extension only reads the object later, on the main thread.
            mutableMethodOf(it).addInstructions(1, call)
            done += classDef.type
        }
    }
    if (done.sorted() != hooks.keys.sorted()) throw PatchException("map cameras: expected one constructor each of ${hooks.keys}, found $done")
}
