package com.example.smali

object SmaliParser {

    private val classRegex = Regex("""\.class\s+([^\n]*?(L[^;\s]+;))""")
    private val superRegex = Regex("""\.super\s+(L[^;\s]+;)""")
    private val sourceRegex = Regex("""\.source\s+"([^"]+)"""")
    private val methodHeaderRegex = Regex("""\.method\s+(.*?)\s+([^\s(]+)\(([^)]*)\)([^\s.]+)""")
    private val registersRegex = Regex("""\.(?:registers|locals)\s+(\d+)""")
    private val constStringRegex = Regex("""const-string(?:/jumbo)?\s+([vp]\d+),\s*"((?:\\.|[^"\\])*)"""")
    private val localHintRegex = Regex("""#\.local\s+([vp]\d+),\s*"([^"]+)"""")
    private val sgetRegex = Regex("""sget(?:-object)?\s+[vp]\d+,\s*(L[^;\s]+;)->([^\s:]+):([^\s.]+)""")
    private val invokeRegex = Regex("""invoke-(?:static|virtual|direct|interface)\s+\{[^}]*\},\s*(L[^;\s]+;)->([^\s(]+)(\([^)]*\)[^\s.]+)""")
    private val hex16Regex = Regex("""^[0-9a-fA-F]{16}$""")

    fun parse(rawInput: String): SmaliClassReport {
        val normalized = normalizeSmali(rawInput)

        val classMatch = classRegex.find(normalized)
        val className = classMatch?.groupValues?.getOrNull(2) ?: "Lunknown/Class;"
        val superClass = superRegex.find(normalized)?.groupValues?.getOrNull(1) ?: "Ljava/lang/Object;"
        val sourceFile = sourceRegex.find(normalized)?.groupValues?.getOrNull(1)

        val methodBlocks = extractMethodBlocks(normalized)
        val entries = methodBlocks.mapIndexed { idx, block ->
            parseMethodBlock(idx + 1, block.content, block.isComplete)
        }

        val isTruncated = methodBlocks.any { !it.isComplete }
        val nonConstructorMethods = entries.filter { !it.isConstructor }
        val hasUnicodeObf = hasNonAscii(className) || entries.any { hasNonAscii(it.rawName) }

        val keyGroups = nonConstructorMethods
            .mapNotNull { m -> m.keyLiteral?.let { it to m.index } }
            .groupBy({ it.first }, { it.second })
            .entries
            .sortedByDescending { it.value.size }
            .map { (key, indices) ->
                val isHex16 = hex16Regex.matches(key)
                KeyGroup(
                    key = key,
                    methodCount = indices.size,
                    isHex16 = isHex16,
                    entropyLabel = if (isHex16) "16-char Hex (64/128-bit)" else "${key.length} chars",
                    methodIndices = indices
                )
            }

        val sgetRefs = nonConstructorMethods.mapNotNull { m ->
            m.sgetClass?.let { cls -> cls to (m.sgetField ?: "") }
        }.groupBy({ it.first }, { it.second })

        val invokeRefs = nonConstructorMethods.mapNotNull { m ->
            m.invokeClass?.let { cls -> cls to "${m.invokeMethod.orEmpty()}${m.invokeSignature.orEmpty()}" }
        }.groupBy({ it.first }, { it.second })

        val referencedPools = buildList {
            sgetRefs.forEach { (cls, members) ->
                add(
                    ReferencedComponent(
                        role = "Encrypted String Pool",
                        classDescriptor = cls,
                        memberCount = members.size,
                        sampleMember = members.firstOrNull().orEmpty()
                    )
                )
            }
            invokeRefs.forEach { (cls, members) ->
                add(
                    ReferencedComponent(
                        role = "Decryptor Helper",
                        classDescriptor = cls,
                        memberCount = members.size,
                        sampleMember = members.firstOrNull().orEmpty()
                    )
                )
            }
        }

        val diagnostics = buildDiagnostics(
            className = className,
            sourceFile = sourceFile,
            hasUnicodeObf = hasUnicodeObf,
            isTruncated = isTruncated,
            methods = entries,
            keyGroups = keyGroups,
            referencedPools = referencedPools
        )

        return SmaliClassReport(
            className = className,
            readableClassName = formatReadableClass(className, sourceFile),
            superClass = superClass,
            sourceFile = sourceFile,
            isObfuscatedUnicode = hasUnicodeObf,
            isTruncated = isTruncated,
            methods = entries,
            keyGroups = keyGroups,
            referencedPools = referencedPools,
            diagnostics = diagnostics
        )
    }

    private fun normalizeSmali(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace(".end method.method", ".end method\n\n.method")
            .replace(".super ", "\n.super ")
            .replace(".source ", "\n.source ")
            .replace("# direct methods", "\n# direct methods\n")
            .replace(".method ", "\n.method ")
            .replace(".end method", "\n.end method\n")
            .replace("    .", "\n    .")
            .replace("    const-string", "\n    const-string")
            .replace("    sget-", "\n    sget-")
            .replace("    invoke-", "\n    invoke-")
            .replace("    move-result", "\n    move-result")
            .replace("    return-", "\n    return-")
            .replace("    #.", "\n    #.")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private data class MethodBlock(val content: String, val isComplete: Boolean)

    private fun extractMethodBlocks(normalized: String): List<MethodBlock> {
        val results = mutableListOf<MethodBlock>()
        var cursor = 0
        while (true) {
            val start = normalized.indexOf(".method ", cursor)
            if (start == -1) break
            val end = normalized.indexOf(".end method", start)
            if (end != -1) {
                val block = normalized.substring(start, end + ".end method".length).trim()
                results.add(MethodBlock(block, isComplete = true))
                cursor = end + ".end method".length
            } else {
                val block = normalized.substring(start).trim()
                results.add(MethodBlock(block, isComplete = false))
                break
            }
        }
        return results
    }

    private fun parseMethodBlock(index: Int, block: String, isComplete: Boolean): SmaliMethodEntry {
        val header = methodHeaderRegex.find(block)
        val modifiers = header?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val rawName = header?.groupValues?.getOrNull(2)?.trim().orEmpty()
        val returnType = header?.groupValues?.getOrNull(4)?.trim().orEmpty()
        val isConstructor = rawName == "<init>" || rawName == "<clinit>"

        val registers = registersRegex.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        val localHints = localHintRegex.findAll(block)
            .associate { it.groupValues[1] to it.groupValues[2] }

        val constList = constStringRegex.findAll(block).toList()
        val constStrings = constList.map { it.groupValues[2] }

        val nonEmptyConst = constList.firstOrNull { it.groupValues[2].isNotEmpty() }
        val keyLiteral = nonEmptyConst?.groupValues?.getOrNull(2)
        val keyVarHint = nonEmptyConst?.groupValues?.getOrNull(1)?.let { reg -> localHints[reg] }

        val sgetMatch = sgetRegex.find(block)
        val sgetClass = sgetMatch?.groupValues?.getOrNull(1)
        val sgetField = sgetMatch?.groupValues?.getOrNull(2)

        val invokeMatch = invokeRegex.find(block)
        val invokeClass = invokeMatch?.groupValues?.getOrNull(1)
        val invokeMethod = invokeMatch?.groupValues?.getOrNull(2)
        val invokeSignature = invokeMatch?.groupValues?.getOrNull(3)

        val asciiTag = extractAsciiTag(rawName, index)
        val aliasName = if (isConstructor) "constructor" else "str_${index.toString().padStart(2, '0')}_$asciiTag"

        val readableRet = simplifyType(returnType)
        val javaEquiv = buildString {
            if (isConstructor) {
                append("public MethodPool() {\n    super();\n}")
            } else {
                append("public static ")
                append(readableRet)
                append(" ")
                append(aliasName)
                append("() {\n")
                val encRef = sgetField?.let { extractAsciiTag(it, index) } ?: "encryptedField"
                val decName = invokeMethod?.let { "decrypt" } ?: "decode"
                if (keyLiteral != null) {
                    append("    String pass = \"$keyLiteral\";\n")
                    append("    String text = StringPool.$encRef;\n")
                    append("    return Decryptor.$decName(text, pass);\n")
                } else {
                    append("    return \"$readableRet\";\n")
                }
                append("}")
            }
        }

        return SmaliMethodEntry(
            index = index,
            aliasName = aliasName,
            rawName = rawName,
            shortAsciiTag = asciiTag,
            modifiers = modifiers,
            returnType = returnType,
            registersCount = registers,
            keyLiteral = keyLiteral,
            keyVarHint = keyVarHint,
            sgetClass = sgetClass,
            sgetField = sgetField,
            invokeClass = invokeClass,
            invokeMethod = invokeMethod,
            invokeSignature = invokeSignature,
            constStrings = constStrings,
            rawSnippet = block,
            javaEquivalent = javaEquiv,
            isConstructor = isConstructor,
            isComplete = isComplete
        )
    }

    private fun buildDiagnostics(
        className: String,
        sourceFile: String?,
        hasUnicodeObf: Boolean,
        isTruncated: Boolean,
        methods: List<SmaliMethodEntry>,
        keyGroups: List<KeyGroup>,
        referencedPools: List<ReferencedComponent>
    ): List<AnalysisDiagnostic> = buildList {
        val stringGetters = methods.count { !it.isConstructor && it.invokeClass != null }
        if (stringGetters > 0) {
            add(
                AnalysisDiagnostic(
                    severity = DiagnosticSeverity.PATTERN,
                    title = "MethodPool String Encryption Pattern",
                    detail = "Identified $stringGetters zero-arg static getters that pair an inline 16-char hex pass key with an external encrypted string field and pass both to a static decryptor."
                )
            )
        }
        if (hasUnicodeObf) {
            add(
                AnalysisDiagnostic(
                    severity = DiagnosticSeverity.INFO,
                    title = "Non-ASCII Unicode Obfuscation",
                    detail = "Class, field, and method names use Arabic/modifier-letter Unicode glyphs around ASCII prefix/suffix tags to defeat naive static decompilers."
                )
            )
        }
        if (referencedPools.isNotEmpty()) {
            add(
                AnalysisDiagnostic(
                    severity = DiagnosticSeverity.WARNING,
                    title = "External Dependencies Required for Full Decryption",
                    detail = "This file only holds the ${keyGroups.size} decryption pass keys. To recover actual plaintext strings, also inspect the referenced String Pool and Decryptor classes from the APK."
                )
            )
        }
        if (isTruncated) {
            add(
                AnalysisDiagnostic(
                    severity = DiagnosticSeverity.WARNING,
                    title = "Truncated Smali Input Detected",
                    detail = "The final method block ends mid-instruction before .end method. All ${methods.size} parsed entries remain inspectable."
                )
            )
        }
        if (sourceFile == null && className == "Lunknown/Class;") {
            add(
                AnalysisDiagnostic(
                    severity = DiagnosticSeverity.INFO,
                    title = "Partial Snippet Mode",
                    detail = "No .class header detected; parsed method directives directly."
                )
            )
        }
    }

    private fun extractAsciiTag(raw: String, fallbackIndex: Int): String {
        val prefix = raw.takeWhile { it.isLetterOrDigit() && it.code < 128 }
        val suffix = raw.takeLastWhile { it.isLetterOrDigit() && it.code < 128 }
        return when {
            prefix.isNotEmpty() && suffix.isNotEmpty() && prefix != raw -> "${prefix}_$suffix"
            prefix.isNotEmpty() -> prefix
            suffix.isNotEmpty() -> suffix
            else -> "m$fallbackIndex"
        }
    }

    private fun hasNonAscii(value: String): Boolean = value.any { it.code > 127 }

    private fun simplifyType(descriptor: String): String = when (descriptor) {
        "Ljava/lang/String;" -> "String"
        "V" -> "void"
        "I" -> "int"
        "Z" -> "boolean"
        "J" -> "long"
        else -> descriptor.removePrefix("L").removeSuffix(";").substringAfterLast('/')
    }

    private fun formatReadableClass(descriptor: String, sourceFile: String?): String {
        val cleanSource = sourceFile?.substringBeforeLast('.')
        return if (!cleanSource.isNullOrBlank()) {
            cleanSource
        } else {
            descriptor.removePrefix("L").removeSuffix(";").substringAfterLast('/')
        }
    }
}
