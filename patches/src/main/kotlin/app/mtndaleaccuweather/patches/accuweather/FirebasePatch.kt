/*
 * Morphe signs the patched app with its own key. Google's servers compare the X-Android-Cert header with the
 * certificate the app's API key is restricted to, so Firebase Installations, Remote Config, and other Google clients
 * are refused once the app is re-signed. Here every place that sets the header sends the original fingerprint, and
 * Firebase's own readers of the certificate answer with it too.
 */
package app.mtndaleaccuweather.patches.accuweather

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/**
 * SHA-1 of AccuWeather's own signing certificate, the one whose SHA-256 is in [ACCUWEATHER]. Written the way Firebase
 * sends it: uppercase hex without colons.
 */
private const val ORIGINAL_CERTIFICATE_SHA1 = "9474BD7F671C570CA60BDEA2E5AE794FA05AEB86"

private const val CERTIFICATE_HEADER = "X-Android-Cert"

/** Every method that names the header. */
private object CertificateHeader : Fingerprint(strings = listOf(CERTIFICATE_HEADER))

/**
 * Firebase's reader of the app's certificate fingerprint, in Installations and Remote Config. It is only found where
 * the app's minifier kept it apart; where it was folded into its caller, the header fix covers it.
 */
private object CertificateReader : Fingerprint(
    returnType = "Ljava/lang/String;",
    parameters = listOf(),
    strings = listOf("Could not get fingerprint hash for package: "),
)

private val TEXT_TYPES = setOf("Ljava/lang/String;", "Ljava/lang/Object;")

private fun Instruction.headerName() = (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) &&
    ((this as ReferenceInstruction).reference as StringReference).string == CERTIFICATE_HEADER

/** The registers of a call, each with the type it is passed as. A wide value is listed by its first register. */
private fun Instruction.arguments(): List<Pair<Int, String>>? {
    val call = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    val registers = when (this) {
        is FiveRegisterInstruction ->
            listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        else -> return null
    }
    val types = buildList {
        val static = opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE
        if (!static) add(call.definingClass)
        call.parameterTypes.forEach { type ->
            add(type.toString())
            if (type.toString() == "J" || type.toString() == "D") add("")
        }
    }
    if (types.size != registers.size) return null
    return registers.zip(types).filter { it.second.isNotEmpty() }
}

/**
 * Where [method] passes the header's name to a call, the index of that call and the register of the value passed
 * right after the name. A name used any other way is not a header being set, and is left alone.
 */
private fun headerValues(method: MutableMethod): List<Pair<Int, Int>> {
    val body = method.instructions.toList()
    return body.withIndex().filter { it.value.headerName() }.mapNotNull { (at, name) ->
        val nameRegister = (name as OneRegisterInstruction).registerA
        val callAt = (at + 1 until body.size).firstOrNull { body[it].arguments()?.any { arg -> arg.first == nameRegister } == true }
            ?: return@mapNotNull null
        // The name must still be in its register when the call is made.
        if ((at + 1 until callAt).any { (body[it] as? OneRegisterInstruction)?.registerA == nameRegister }) return@mapNotNull null
        val arguments = body[callAt].arguments()!!
        val nameAt = arguments.indexOfFirst { it.first == nameRegister }
        val value = arguments.getOrNull(nameAt + 1) ?: return@mapNotNull null
        if (arguments[nameAt].second !in TEXT_TYPES || value.second !in TEXT_TYPES || value.first > 0xFF) {
            return@mapNotNull null
        }
        callAt to value.first
    }
}

@Suppress("unused")
val accuWeatherFirebaseCertificate = bytecodePatch(
    name = "Fix Firebase after re-signing",
    description = "Lets Firebase, Remote Config, and other Google APIs that check the app's certificate header accept it after Morphe re-signs it, by sending AccuWeather's original certificate fingerprint.",
    default = true,
) {
    compatibleWith(ACCUWEATHER)
    dependsOn(storedDex)

    execute {
        CertificateReader.matchAllOrNull().orEmpty().forEach { match ->
            match.method.addInstructions(
                0,
                """
                    const-string v0, "$ORIGINAL_CERTIFICATE_SHA1"
                    return-object v0
                """,
            )
        }

        var fixed = 0
        CertificateHeader.matchAllOrNull().orEmpty().forEach { match ->
            // From the last call back, so each insertion leaves the earlier indexes where they were.
            headerValues(match.method).sortedByDescending { it.first }.forEach { (callAt, value) ->
                match.method.addInstruction(callAt, "const-string v$value, \"$ORIGINAL_CERTIFICATE_SHA1\"")
                fixed++
            }
        }
        if (fixed == 0) throw PatchException("Expected the app to set the $CERTIFICATE_HEADER header, found no place")
    }
}
