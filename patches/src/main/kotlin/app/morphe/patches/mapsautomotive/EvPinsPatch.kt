package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException

// Omoda C5 (not in upstream; added 2026-12-13): hands the map camera to C5EvPins, which draws C5 App's charging stations
// over the map. Does nothing without C5 App.
// shortcut: the camera class is named as in Maps 26.10.120003.E, the only version this bundle supports; its shape is
// checked here so another version fails the build instead of the car. Move to a fingerprint with a second version.
internal fun BytecodePatchContext.drawChargerPins() {
    var done = 0
    classDefForEach { classDef ->
        if (classDef.type != "Lvwo;") return@classDefForEach
        classDef.methods.filter { it.name == "<init>" && "Landroid/view/View;" in it.parameterTypes.map(CharSequence::toString) }.forEach {
            // Index 1 = right after Object.<init>; the extension only reads the object later, on the main thread.
            mutableMethodOf(it).addInstructions(1, "invoke-static/range { p0 .. p0 }, Lapp/morphe/extension/mapsautomotive/patches/C5EvPins;->camera(Ljava/lang/Object;)V")
            done++
        }
    }
    if (done != 1) throw PatchException("map camera: expected 1 constructor taking a View, found $done")
}
