/*
 * The local Premium+ override follows the Enable Premium+ patch of KnownnPatches (GPL-3.0).
 */
package app.mtndaleaccuweather.patches.accuweather

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private object SubscriptionCombineClass : Fingerprint(
    strings = listOf("Reconciliation requested: conclusive="),
)

private object SubscriptionCombine : Fingerprint(
    classFingerprint = SubscriptionCombineClass,
    name = "invokeSuspend",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
)

@Suppress("unused")
val accuWeatherEnablePremium = bytecodePatch(
    name = "Enable Premium+",
    description = "Unlocks AccuWeather's Premium+ features locally inside the app. " +
        "Server-checked weather content still requires a subscription.",
    default = true,
) {
    compatibleWith(ACCUWEATHER)
    dependsOn(storedDex)

    execute {
        val combine = SubscriptionCombine.only("subscription combine method").method
        val instructions = combine.implementation?.instructions
            ?: throw PatchException("The AccuWeather subscription combine lambda has no body")

        val branchIndices = instructions.indices.filter { index ->
            val instruction = instructions[index]
            val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            reference != null &&
                (instruction.opcode == Opcode.INVOKE_STATIC ||
                    instruction.opcode == Opcode.INVOKE_STATIC_RANGE) &&
                reference.parameterTypes.map { it.toString() } == listOf("Ljava/lang/CharSequence;") &&
                reference.returnType.toString() == "Z"
        }

        if (branchIndices.size != 1) {
            throw PatchException(
                "Expected one isNullOrBlank(CharSequence):Z branch in subscription combine, found ${branchIndices.size}",
            )
        }
        val branchIndex = branchIndices.single()

        val register = when (val branchInstruction = instructions[branchIndex]) {
            is FiveRegisterInstruction -> branchInstruction.registerC
            is RegisterRangeInstruction -> branchInstruction.startRegister
            else -> throw PatchException("Could not read the subscription override register")
        }
        if (register > 0xFF) {
            throw PatchException("Subscription override register v$register exceeds 8-bit const-string range")
        }

        combine.addInstruction(branchIndex, "const-string v$register, \"PREMIUM_PLUS\"")
    }
}
