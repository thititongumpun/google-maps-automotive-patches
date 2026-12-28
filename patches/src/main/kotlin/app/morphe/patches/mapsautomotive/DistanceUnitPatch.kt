package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction

// C5 (not in upstream; added 2026-12-13). Maps takes its distance unit from the car's
// DISTANCE_DISPLAY_UNITS property: METER and KILOMETER give kilometres, MILE gives miles. The Omoda C5
// head unit gave feet and miles in Thailand (car log 2026-12-13 12:18: "0 ฟุต", "13 ไมล์"). The value the
// car gives passes through BydBatteryPatch.distanceUnit, which answers KILOMETER on a car that is not a BYD.
private const val DISTANCE_DISPLAY_UNITS = 0x11400600
private const val KILOMETER = 0x23
private const val MILE = 0x24

private fun Method.literals() =
    implementation?.instructions?.mapNotNullTo(HashSet()) { (it as? NarrowLiteralInstruction)?.narrowLiteral } ?: emptySet()

internal fun BytecodePatchContext.useCarDistanceUnit() {
    requireExtensionMethod(BYD_BATTERY_CLASS, "distanceUnit", listOf("I"), "I")
    val readers = mutableListOf<ClassDef>()
    classDefForEach { classDef ->
        if (!classDef.type.startsWith("Lapp/morphe/extension/") && classDef.methods.any { DISTANCE_DISPLAY_UNITS in it.literals() }) readers += classDef
    }
    val reader = readers.singleOrNull()
        ?: throw PatchException("Expected one class reading DISTANCE_DISPLAY_UNITS, found ${readers.map { it.type }}")
    // The one method both the first read and the change callback hand the unit to.
    val units = reader.methods.filter {
        it.returnType == "V" && it.parameterTypes.map { type -> type.toString() } == listOf("I") &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.literals().containsAll(listOf(KILOMETER, MILE))
    }
    val unit = units.singleOrNull() ?: throw PatchException("Expected one unit method in ${reader.type}, found ${units.size}")
    mutableMethodOf(unit).addInstructions(
        0,
        """
            invoke-static { p1 }, $BYD_BATTERY_CLASS->distanceUnit(I)I
            move-result p1
        """.trimIndent(),
    )
}
