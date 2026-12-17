package com.example.smali

enum class ExportFormat(val label: String, val extension: String) {
    KOTLIN_STUB("Kotlin Stub", "kt"),
    JAVA_STUB("Java Class", "java"),
    FRIDA_HOOK("Frida Hook", "js"),
    JSON_REPORT("JSON Map", "json")
}

object ExportGenerator {

    fun generate(report: SmaliClassReport, format: ExportFormat): String {
        val methods = report.methods.filter { !it.isConstructor }
        return when (format) {
            ExportFormat.KOTLIN_STUB -> buildKotlinStub(report, methods)
            ExportFormat.JAVA_STUB -> buildJavaStub(report, methods)
            ExportFormat.FRIDA_HOOK -> buildFridaHook(report, methods)
            ExportFormat.JSON_REPORT -> buildJsonReport(report, methods)
        }
    }

    private fun buildKotlinStub(report: SmaliClassReport, methods: List<SmaliMethodEntry>): String = buildString {
        appendLine("// Deobfuscated Kotlin mapping for ${report.readableClassName}")
        appendLine("// Original class: ${report.className}")
        appendLine("object ${report.readableClassName}Clean {")
        appendLine()
        methods.forEach { m ->
            val fieldTag = m.sgetField?.let { cleanTag(it, m.index) } ?: "field_${m.index}"
            appendLine("    // Raw: ${m.rawName}")
            appendLine("    fun ${m.aliasName}(): String {")
            appendLine("        val pass = \"${m.keyLiteral.orEmpty()}\"")
            appendLine("        val text = EncryptedPool.$fieldTag")
            appendLine("        return StringDecryptor.decode(text, pass)")
            appendLine("    }")
            appendLine()
        }
        appendLine("}")
    }

    private fun buildJavaStub(report: SmaliClassReport, methods: List<SmaliMethodEntry>): String = buildString {
        appendLine("// Deobfuscated Java mapping for ${report.readableClassName}")
        appendLine("// Original class: ${report.className}")
        appendLine("public final class ${report.readableClassName}Clean {")
        appendLine()
        methods.forEach { m ->
            val fieldTag = m.sgetField?.let { cleanTag(it, m.index) } ?: "field_${m.index}"
            appendLine("    // Raw: ${m.rawName}")
            appendLine("    public static String ${m.aliasName}() {")
            appendLine("        String pass = \"${m.keyLiteral.orEmpty()}\";")
            appendLine("        String text = EncryptedPool.$fieldTag;")
            appendLine("        return StringDecryptor.decode(text, pass);")
            appendLine("    }")
            appendLine()
        }
        appendLine("}")
    }

    private fun buildFridaHook(report: SmaliClassReport, methods: List<SmaliMethodEntry>): String {
        val decryptorRef = report.referencedPools.firstOrNull { it.role == "Decryptor Helper" }
        val decClassJava = decryptorRef?.classDescriptor
            ?.removePrefix("L")
            ?.removeSuffix(";")
            ?.replace('/', '.')
            ?: "com.example.Decryptor"
        val decMethod = methods.firstOrNull()?.invokeMethod ?: "decode"
        val poolClassJava = report.className
            .removePrefix("L")
            .removeSuffix(";")
            .replace('/', '.')

        return buildString {
            appendLine("// Frida Runtime String Dump Script")
            appendLine("// Hooks the referenced decryptor and logs every key + plaintext pair")
            appendLine("Java.perform(function () {")
            appendLine("    const decClassName = \"$decClassJava\";")
            appendLine("    const decMethodName = \"$decMethod\";")
            appendLine("    const poolClassName = \"$poolClassJava\";")
            appendLine()
            appendLine("    try {")
            appendLine("        const Decryptor = Java.use(decClassName);")
            appendLine("        Decryptor[decMethodName].overload('java.lang.String', 'java.lang.String').implementation = function (cipherText, passKey) {")
            appendLine("            const plain = this[decMethodName](cipherText, passKey);")
            appendLine("            console.log(\"[SmaliForge] key=\" + passKey + \" -> \" + plain);")
            appendLine("            return plain;")
            appendLine("        };")
            appendLine("        console.log(\"[+] Hooked decryptor: \" + decClassName);")
            appendLine("    } catch (err) {")
            appendLine("        console.error(\"[-] Hook failed: \" + err);")
            appendLine("    }")
            appendLine()
            appendLine("    // Optional: trigger all ${methods.size} MethodPool getters")
            appendLine("    // const Pool = Java.use(poolClassName);")
            methods.take(5).forEach { m ->
                appendLine("    // console.log(\"${m.aliasName}: \" + Pool[\"${m.rawName}\"]());")
            }
            appendLine("});")
        }
    }

    private fun buildJsonReport(report: SmaliClassReport, methods: List<SmaliMethodEntry>): String = buildString {
        appendLine("{")
        appendLine("  \"classDescriptor\": \"${escapeJson(report.className)}\",")
        appendLine("  \"sourceFile\": \"${escapeJson(report.sourceFile.orEmpty())}\",")
        appendLine("  \"methodCount\": ${methods.size},")
        appendLine("  \"uniqueKeyCount\": ${report.keyGroups.size},")
        appendLine("  \"truncated\": ${report.isTruncated},")
        appendLine("  \"methods\": [")
        methods.forEachIndexed { i, m ->
            val comma = if (i < methods.lastIndex) "," else ""
            appendLine("    {")
            appendLine("      \"index\": ${m.index},")
            appendLine("      \"alias\": \"${escapeJson(m.aliasName)}\",")
            appendLine("      \"key\": \"${escapeJson(m.keyLiteral.orEmpty())}\",")
            appendLine("      \"field\": \"${escapeJson(m.sgetField.orEmpty())}\",")
            appendLine("      \"complete\": ${m.isComplete}")
            appendLine("    }$comma")
        }
        appendLine("  ]")
        appendLine("}")
    }

    private fun cleanTag(raw: String, index: Int): String {
        val prefix = raw.takeWhile { it.isLetterOrDigit() && it.code < 128 }
        val suffix = raw.takeLastWhile { it.isLetterOrDigit() && it.code < 128 }
        return if (prefix.isNotEmpty() && suffix.isNotEmpty() && prefix != raw) {
            "${prefix}_$suffix"
        } else {
            prefix.ifEmpty { "field_$index" }
        }
    }

    private fun escapeJson(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
}
