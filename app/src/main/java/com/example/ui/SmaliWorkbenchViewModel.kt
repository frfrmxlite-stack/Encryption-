package com.example.ui

import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smali.CipherEngine
import com.example.smali.CipherMode
import com.example.smali.DecryptionAttempt
import com.example.smali.ExportFormat
import com.example.smali.ExportGenerator
import com.example.smali.InputEncoding
import com.example.smali.SampleSmali
import com.example.smali.SmaliClassReport
import com.example.smali.SmaliMethodEntry
import com.example.smali.SmaliParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

enum class WorkbenchTab {
    INSPECTOR,
    DECRYPTOR,
    EXPORT
}

data class WorkbenchUiState(
    val activeTab: WorkbenchTab = WorkbenchTab.INSPECTOR,
    val isDarkTheme: Boolean = true,
    val rawSmali: String = SampleSmali.USER_METHOD_POOL,
    val report: SmaliClassReport = SmaliParser.parse(SampleSmali.USER_METHOD_POOL),
    val searchQuery: String = "",
    val selectedKeyFilter: String? = null,
    val selectedMethod: SmaliMethodEntry? = null,
    val showSourceEditor: Boolean = false,
    val diagnosticsExpanded: Boolean = true,

    // Decryptor state
    val cipherInput: String = "",
    val cipherKey: String = "e668abb7c2d29f76",
    val cipherMode: CipherMode = CipherMode.XOR_UTF8,
    val inputEncoding: InputEncoding = InputEncoding.AUTO,
    val singleAttempt: DecryptionAttempt? = null,
    val scanResults: List<DecryptionAttempt> = emptyList(),
    val isDecrypting: Boolean = false,

    // Export state
    val exportFormat: ExportFormat = ExportFormat.FRIDA_HOOK,
    val exportContent: String = ""
)

class SmaliWorkbenchViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(
        WorkbenchUiState().let { initial ->
            initial.copy(
                exportContent = ExportGenerator.generate(initial.report, initial.exportFormat)
            )
        }
    )
    val uiState: StateFlow<WorkbenchUiState> = _uiState.asStateFlow()

    fun selectTab(tab: WorkbenchTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun toggleTheme() {
        _uiState.update { it.copy(isDarkTheme = !it.isDarkTheme) }
    }

    fun toggleSourceEditor(show: Boolean) {
        _uiState.update { it.copy(showSourceEditor = show) }
    }

    fun toggleDiagnostics() {
        _uiState.update { it.copy(diagnosticsExpanded = !it.diagnosticsExpanded) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectKeyFilter(key: String?) {
        _uiState.update { state ->
            val next = if (state.selectedKeyFilter == key) null else key
            state.copy(selectedKeyFilter = next)
        }
    }

    fun openMethodDetail(method: SmaliMethodEntry?) {
        _uiState.update { it.copy(selectedMethod = method) }
    }

    fun analyzeSmali(input: String) {
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.Default) {
                SmaliParser.parse(input)
            }
            _uiState.update { state ->
                val defaultKey = parsed.keyGroups.firstOrNull()?.key ?: state.cipherKey
                state.copy(
                    rawSmali = input,
                    report = parsed,
                    selectedKeyFilter = null,
                    selectedMethod = null,
                    showSourceEditor = false,
                    cipherKey = defaultKey,
                    exportContent = ExportGenerator.generate(parsed, state.exportFormat)
                )
            }
        }
    }

    fun loadUserSample() {
        analyzeSmali(SampleSmali.USER_METHOD_POOL)
    }

    fun sendKeyToDecryptor(key: String) {
        _uiState.update { state ->
            state.copy(
                activeTab = WorkbenchTab.DECRYPTOR,
                selectedMethod = null,
                cipherKey = key
            )
        }
    }

    fun updateCipherInput(input: String) {
        _uiState.update { it.copy(cipherInput = input) }
    }

    fun updateCipherKey(key: String) {
        _uiState.update { it.copy(cipherKey = key) }
    }

    fun updateCipherMode(mode: CipherMode) {
        _uiState.update { it.copy(cipherMode = mode) }
    }

    fun updateInputEncoding(encoding: InputEncoding) {
        _uiState.update { it.copy(inputEncoding = encoding) }
    }

    fun runSingleDecrypt() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isDecrypting = true) }
            val result = withContext(Dispatchers.Default) {
                CipherEngine.decrypt(
                    ciphertext = state.cipherInput,
                    key = state.cipherKey,
                    mode = state.cipherMode,
                    encoding = state.inputEncoding
                )
            }
            _uiState.update {
                it.copy(
                    isDecrypting = false,
                    singleAttempt = result,
                    scanResults = emptyList()
                )
            }
        }
    }

    fun runScanAllModes() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isDecrypting = true) }
            val results = withContext(Dispatchers.Default) {
                CipherEngine.scanAllModes(
                    ciphertext = state.cipherInput,
                    key = state.cipherKey,
                    encoding = state.inputEncoding
                )
            }
            _uiState.update {
                it.copy(
                    isDecrypting = false,
                    scanResults = results,
                    singleAttempt = results.firstOrNull()
                )
            }
        }
    }

    fun loadDemoCiphertext() {
        val key = _uiState.value.cipherKey.ifBlank { "e668abb7c2d29f76" }
        val samplePlain = "https://api.example.com/v2/auth/token"
        val keyBytes = key.toByteArray(StandardCharsets.UTF_8)
        val plainBytes = samplePlain.toByteArray(StandardCharsets.UTF_8)
        val xored = ByteArray(plainBytes.size) { i ->
            (plainBytes[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte()
        }
        val b64 = Base64.encodeToString(xored, Base64.NO_WRAP)
        _uiState.update {
            it.copy(
                cipherInput = b64,
                cipherKey = key,
                cipherMode = CipherMode.XOR_UTF8,
                inputEncoding = InputEncoding.BASE64
            )
        }
        runSingleDecrypt()
    }

    fun selectExportFormat(format: ExportFormat) {
        _uiState.update { state ->
            state.copy(
                exportFormat = format,
                exportContent = ExportGenerator.generate(state.report, format)
            )
        }
    }
}
