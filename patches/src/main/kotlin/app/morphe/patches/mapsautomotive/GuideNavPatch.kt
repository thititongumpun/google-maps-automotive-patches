package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

// C5 (not in upstream; added 2026-12-13). Maps builds the cluster navigation state (steps, distances,
// maneuvers, lanes; bundle key "navstate2") for the car's CarNavigationStatusManager. On the Omoda C5
// nothing consumes it and Maps has no permission to send it. The task that builds it (found by the
// bundle key) hands the bytes to C5GuideNav.onNavState, which broadcasts them to app.ojapp only, and
// its "may I send" check passes through C5GuideNav.gate, which answers yes on the C5.
// Maps starts that task only with the CAR_NAVIGATION_MANAGER permission (signature / privileged, not granted
// on the C5): the permission check also passes through gate, and the car_navigation_service lookup that
// follows it goes through C5GuideNav.carManager, which answers null on the C5 (Maps then builds the state
// and sends nothing to the car; asking car_service without the permission would throw).
private const val GUIDE_NAV_CLASS = "Lapp/morphe/extension/mapsautomotive/patches/C5GuideNav;"
private const val NAV_STATE_KEY = "navstate2"
private const val NAV_PERMISSION = "android.car.permission.CAR_NAVIGATION_MANAGER"
private const val NAV_SERVICE = "car_navigation_service"

private fun Method.hasString(value: String) = implementation?.instructions?.any {
    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == value
} == true

private fun BytecodePatchContext.oneMethodWith(value: String): Method {
    val found = mutableListOf<Method>()
    classDefForEach { classDef ->
        if (!classDef.type.startsWith("Lapp/morphe/extension/")) classDef.methods.filterTo(found) { it.hasString(value) }
    }
    return found.singleOrNull() ?: throw PatchException("Expected one method with \"$value\", found ${found.map { "${it.definingClass}->${it.name}" }}")
}

internal fun BytecodePatchContext.sendGuideNavState() {
    requireExtensionMethod(GUIDE_NAV_CLASS, "onNavState", listOf("[B"), "V")
    requireExtensionMethod(GUIDE_NAV_CLASS, "gate", listOf("Z"), "Z")
    requireExtensionMethod(GUIDE_NAV_CLASS, "carManager", listOf("Ljava/lang/Object;", "Ljava/lang/String;"), "Ljava/lang/Object;")
    val tasks = mutableListOf<Method>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/morphe/extension/")) return@classDefForEach
        classDef.methods.filterTo(tasks) { method ->
            method.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == NAV_STATE_KEY
            } == true
        }
    }
    val task = tasks.singleOrNull()
        ?: throw PatchException("Expected one cluster navigation state task, found ${tasks.map { "${it.definingClass}->${it.name}" }}")
    val code = task.implementation!!.instructions.toList()
    val key = code.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == NAV_STATE_KEY }
    // The serialized state: the byte array cast right before the key is loaded.
    val cast = (key - 1 downTo maxOf(0, key - 3)).firstOrNull {
        code[it].opcode == Opcode.CHECK_CAST && ((code[it] as ReferenceInstruction).reference as TypeReference).type == "[B"
    } ?: throw PatchException("No byte array before \"$NAV_STATE_KEY\" in ${task.definingClass}->${task.name}")
    val bytes = (code[cast] as OneRegisterInstruction).registerA
    // The check before it: the first Boolean.booleanValue() in the method, its result in the next instruction.
    val check = code.indexOfFirst {
        val m = (it as? ReferenceInstruction)?.reference as? MethodReference
        m?.definingClass == "Ljava/lang/Boolean;" && m.name == "booleanValue"
    }
    if (check < 0 || check >= cast || code[check + 1].opcode != Opcode.MOVE_RESULT) {
        throw PatchException("No send check before \"$NAV_STATE_KEY\" in ${task.definingClass}->${task.name}")
    }
    val flag = (code[check + 1] as OneRegisterInstruction).registerA
    // The permission check: the (String)Z call at most two instructions after the permission name is loaded (26.11 copies
    // the checker into a low register in between).
    val granted = oneMethodWith(NAV_PERMISSION)
    val grantedCode = granted.implementation!!.instructions.toList()
    val name = grantedCode.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == NAV_PERMISSION }
    val asked = (name + 1..name + 2).firstOrNull {
        val m = (grantedCode[it] as? ReferenceInstruction)?.reference as? MethodReference
        m?.returnType == "Z" && m.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;")
    }
    if (asked == null || grantedCode[asked + 1].opcode != Opcode.MOVE_RESULT) {
        throw PatchException("No permission check after \"$NAV_PERMISSION\" in ${granted.definingClass}->${granted.name}")
    }
    val grantedFlag = (grantedCode[asked + 1] as OneRegisterInstruction).registerA
    // The manager lookup: Car.getCarManager(String) right after the service name is loaded.
    val lookup = oneMethodWith(NAV_SERVICE)
    val lookupCode = lookup.implementation!!.instructions.toList()
    val service = lookupCode.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == NAV_SERVICE }
    val call = lookupCode[service + 1]
    val callRef = (call as? ReferenceInstruction)?.reference as? MethodReference
    if (call.opcode != Opcode.INVOKE_VIRTUAL || callRef?.definingClass != "Landroid/car/Car;" || callRef.name != "getCarManager") {
        throw PatchException("No getCarManager after \"$NAV_SERVICE\" in ${lookup.definingClass}->${lookup.name}")
    }
    val five = call as FiveRegisterInstruction
    mutableMethodOf(lookup).replaceInstruction(
        service + 1,
        "invoke-static { v${five.registerC}, v${five.registerD} }, $GUIDE_NAV_CLASS->carManager(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;",
    )
    mutableMethodOf(granted).addInstructions(
        asked + 2,
        """
            invoke-static/range { v$grantedFlag .. v$grantedFlag }, $GUIDE_NAV_CLASS->gate(Z)Z
            move-result v$grantedFlag
        """.trimIndent(),
    )
    val method = mutableMethodOf(task)
    // Later index first, so the earlier one stays valid.
    method.addInstructions(key, "invoke-static/range { v$bytes .. v$bytes }, $GUIDE_NAV_CLASS->onNavState([B)V")
    method.addInstructions(
        check + 2,
        """
            invoke-static/range { v$flag .. v$flag }, $GUIDE_NAV_CLASS->gate(Z)Z
            move-result v$flag
        """.trimIndent(),
    )
}
