package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

// C5 (not in upstream; added 2026-12-13). C5 App draws the route on the car's gauge map and needs the
// destination Maps really guides to. Maps' navigation state listener (found by its trace string) hands
// its aggregated navigation state to C5GuideDest.onState, which finds the destination and Maps' route
// line by shape on its own thread and broadcasts them to app.ojapp only. The same idea as GuideDest in
// C5 App's phone Maps build; nothing is sent when C5 App is not installed (a package-targeted broadcast).
private const val GUIDE_DEST_CLASS = "Lapp/morphe/extension/mapsautomotive/patches/C5GuideDest;"
private const val STATE_LISTENER_TRACE = "NavStateManager.AggregatedNavigationStateMonitorListener.onNavigationStateChanged"

internal fun BytecodePatchContext.sendGuideDestination() {
    requireExtensionMethod(GUIDE_DEST_CLASS, "onState", listOf("Ljava/lang/Object;"), "V")
    val listeners = mutableListOf<Method>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/morphe/extension/")) return@classDefForEach
        classDef.methods.filterTo(listeners) { method ->
            method.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == STATE_LISTENER_TRACE
            } == true
        }
    }
    val listener = listeners.singleOrNull()
        ?: throw PatchException("Expected one navigation state listener, found ${listeners.map { "${it.definingClass}->${it.name}" }}")
    // One object argument, the aggregated navigation state, on an instance method: p1.
    if (listener.parameterTypes.size != 1 || !listener.parameterTypes[0].startsWith("L") || AccessFlags.STATIC.isSet(listener.accessFlags)) {
        throw PatchException("Unexpected navigation state listener: ${listener.definingClass}->${listener.name}${listener.parameterTypes}")
    }
    mutableMethodOf(listener).addInstructions(0, "invoke-static/range { p1 .. p1 }, $GUIDE_DEST_CLASS->onState(Ljava/lang/Object;)V")
}
