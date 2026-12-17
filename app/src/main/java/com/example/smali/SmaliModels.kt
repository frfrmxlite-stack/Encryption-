package com.example.smali

enum class DiagnosticSeverity {
    PATTERN,
    INFO,
    WARNING
}

data class AnalysisDiagnostic(
    val severity: DiagnosticSeverity,
    val title: String,
    val detail: String
)

data class ReferencedComponent(
    val role: String,
    val classDescriptor: String,
    val memberCount: Int,
    val sampleMember: String
)

data class KeyGroup(
    val key: String,
    val methodCount: Int,
    val isHex16: Boolean,
    val entropyLabel: String,
    val methodIndices: List<Int>
)

data class SmaliMethodEntry(
    val index: Int,
    val aliasName: String,
    val rawName: String,
    val shortAsciiTag: String,
    val modifiers: String,
    val returnType: String,
    val registersCount: Int,
    val keyLiteral: String?,
    val keyVarHint: String?,
    val sgetClass: String?,
    val sgetField: String?,
    val invokeClass: String?,
    val invokeMethod: String?,
    val invokeSignature: String?,
    val constStrings: List<String>,
    val rawSnippet: String,
    val javaEquivalent: String,
    val isConstructor: Boolean,
    val isComplete: Boolean
)

data class SmaliClassReport(
    val className: String,
    val readableClassName: String,
    val superClass: String,
    val sourceFile: String?,
    val isObfuscatedUnicode: Boolean,
    val isTruncated: Boolean,
    val methods: List<SmaliMethodEntry>,
    val keyGroups: List<KeyGroup>,
    val referencedPools: List<ReferencedComponent>,
    val diagnostics: List<AnalysisDiagnostic>
)
