package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException

// Omoda C5 (not in upstream; added 2026-12-13): hands the map camera to C5EvPins, which draws C5 App's charging stations
// over the map. Does nothing without C5 App. Two cameras: Lvwo; (shared renderer) holds its map view; Lvwf; (legacy
// renderer, used while a vehicle icon is chosen) has only a Context, from which C5EvPins finds the view.
// shortcut: the camera class is named as in Maps 26.10.120003.E, the only version this bundle supports; its shape is
// checked here so another version fails the build instead of the car. Move to a fingerprint with a second version.
internal fun BytecodePatchContext.drawChargerPins() {
    val c5 = "Lapp/morphe/extension/mapsautomotive/patches/C5EvPins;->camera"
    val hooks = mapOf(
        "Lvwo;" to ("Landroid/view/View;" to "invoke-static/range { p0 .. p0 }, $c5(Ljava/lang/Object;)V"),
        "Lvwf;" to ("Lusy;Luge;Landroid/content/Context;Lalmf;" to "invoke-static { p0, p3 }, $c5(Ljava/lang/Object;Landroid/content/Context;)V"),
    )
    val done = mutableListOf<String>()
    classDefForEach { classDef ->
        val (params, call) = hooks[classDef.type] ?: return@classDefForEach
        classDef.methods.filter { it.name == "<init>" && params in it.parameterTypes.joinToString("") }.forEach {
            // Index 1 = right after Object.<init>; the extension only reads the object later, on the main thread.
            mutableMethodOf(it).addInstructions(1, call)
            done += classDef.type
        }
    }
    if (done.sorted() != hooks.keys.sorted()) throw PatchException("map cameras: expected one constructor each of ${hooks.keys}, found $done")
}
