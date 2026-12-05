package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.agent.privacy.PrivacyMaskingDryRun
import io.github.mangi.eta.agent.privacy.PrivacyMaskingOptions
import io.github.mangi.eta.agent.privacy.PrivacyMaskingSession
import io.github.mangi.eta.agent.privacy.PrivacyMaskingRecordRepository
import io.github.mangi.eta.agent.privacy.PrivacyMaskingRecordUi
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.state.EnhancementSettingsHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * 独立脱敏配置页。
 *
 * 由 [SettingsScreen] 的“脱敏规则”入口导航进入，是原 SettingsScreen 内联
 * PrivacyMaskingSettingsDialog 的等价功能迁移：开关、自定义词/正则/例外词编辑、
 * 本地预览保持一致；Debug wire 预览仍仅在 BuildConfig.DEBUG 生效。
 *
 * Prefs 键保持与旧对话框完全一致，不改既有键名/语义，旧配置可继续读取。
 */
@Composable
internal fun PrivacyMaskingScreen(
    context: Context,
    onBack: () -> Unit,
) {
    val prefs = remember { Prefs.localAgentPreferences() }
    val history = remember(context.applicationContext) { EnhancementSettingsHistory(context) }

    ScaffoldPage(
        title = stringResource(R.string.privacy_screen_title),
        onBack = onBack,
    ) {
        item(key = "privacy_settings") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                PrivacyMaskingSettingsContent(
                    context = context,
                    prefs = prefs,
                    history = history,
                    onBack = onBack,
                )
            }
        }
        item(key = "privacy_records") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                PrivacyMaskingRecordsSection(context = context)
            }
        }
    }
}

/**
 * 脱敏记录区：只展示安全聚合元数据（时间/用途/类别计数/结果），不含任何原文。
 * 支持一键清空；数据由 [PrivacyMaskingRecordRepository] 提供，TTL/上限在其内部维护。
 */
@Composable
private fun PrivacyMaskingRecordsSection(context: Context) {
    val records by PrivacyMaskingRecordRepository.observeRecent(context = context)
        .collectAsState(initial = emptyList())
    val coroutineScope = rememberCoroutineScope()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = stringResource(R.string.privacy_records_title),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        if (records.isEmpty()) {
            Text(
                text = stringResource(R.string.privacy_records_empty),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        } else {
            records.forEach { record ->
                PrivacyMaskingRecordUi.render(record, context).forEach { line ->
                    Text(
                        text = line,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Row {
            TextButton(
                text = stringResource(R.string.privacy_records_clear),
                onClick = {
                    coroutineScope.launch { PrivacyMaskingRecordRepository.clearAll(context = context) }
                },
            )
        }
    }
}

@Composable
private fun PrivacyMaskingSettingsContent(
    context: Context,
    prefs: SharedPreferences?,
    history: EnhancementSettingsHistory,
    onBack: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val rawTerms = prefs?.getString(Prefs.Keys.AGENT_PRIVACY_MASKING_TERMS_JSON, "[]").orEmpty()
    val rawRegex = prefs?.getString(Prefs.Keys.AGENT_PRIVACY_MASKING_REGEX_JSON, "[]").orEmpty()
    val rawAllow = prefs?.getString(Prefs.Keys.AGENT_PRIVACY_MASKING_ALLOW_JSON, "[]").orEmpty()
    fun decode(raw: String): String = runCatching {
        val array = JSONArray(raw)
        List(array.length()) { array.getString(it) }.joinToString("\n")
    }.getOrDefault("")
    val terms = remember(prefs) { TextFieldState(decode(rawTerms)) }
    val regex = remember(prefs) { TextFieldState(decode(rawRegex)) }
    val allow = remember(prefs) { TextFieldState(decode(rawAllow)) }
    val sample = remember { TextFieldState("") }
    var preview by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var maskingEnabled by remember(prefs) {
        mutableStateOf(
            prefs?.getBoolean(
                Prefs.Keys.AGENT_PRIVACY_MASKING_ENABLED,
                Prefs.Keys.BOOLEAN_DEFAULTS[Prefs.Keys.AGENT_PRIVACY_MASKING_ENABLED] ?: true,
            ) ?: true,
        )
    }
    var personalDataEnabled by remember(prefs) {
        mutableStateOf(
            prefs?.getBoolean(Prefs.Keys.AGENT_PRIVACY_PERSONAL_DATA_ENABLED, false) ?: false,
        )
    }

    fun commitBoolean(key: String, value: Boolean) {
        val target = prefs ?: return
        val ok = runCatching { target.edit().putBoolean(key, value).commit() }.getOrDefault(false)
        if (ok) {
            history.recordCommittedBoolean(key, value)
            if (key in Prefs.Keys.LOCAL_AGENT_KEYS) {
                Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 640.dp)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
    ) {
        SwitchPreference(
            title = stringResource(R.string.privacy_masking_enabled),
            summary = stringResource(R.string.privacy_masking_scope),
            checked = maskingEnabled,
            onCheckedChange = { value ->
                maskingEnabled = value
                commitBoolean(Prefs.Keys.AGENT_PRIVACY_MASKING_ENABLED, value)
            },
        )
        SwitchPreference(
            title = stringResource(R.string.privacy_personal_enabled),
            summary = stringResource(R.string.privacy_personal_scope),
            checked = personalDataEnabled,
            onCheckedChange = { value ->
                personalDataEnabled = value
                commitBoolean(Prefs.Keys.AGENT_PRIVACY_PERSONAL_DATA_ENABLED, value)
            },
        )
        Spacer(Modifier.height(8.dp))
        GlassTextField(
            state = terms,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
            label = stringResource(R.string.privacy_terms_label),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        GlassTextField(
            state = regex,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
            label = stringResource(R.string.privacy_regex_label),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        GlassTextField(
            state = allow,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
            label = stringResource(R.string.privacy_allow_label),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        GlassTextField(
            state = sample,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
            label = stringResource(R.string.privacy_preview_input),
            modifier = Modifier.fillMaxWidth(),
        )
        if (preview.isNotBlank()) Text(preview, modifier = Modifier.padding(top = 8.dp))
        if (error.isNotBlank()) Text(error, modifier = Modifier.padding(top = 8.dp), color = StatusError)
        Spacer(Modifier.height(8.dp))
        DialogActions(
            confirmText = stringResource(R.string.action_save),
            onCancel = onBack,
            onConfirm = {
                val target = prefs
                if (target == null) {
                    error = context.getString(R.string.settings_write_failed)
                } else {
                    fun encode(state: TextFieldState) = JSONArray().apply {
                        state.text.lines().map(String::trim).filter(String::isNotEmpty).forEach(::put)
                    }.toString()
                    val saved = runCatching {
                        target.edit()
                            .putString(Prefs.Keys.AGENT_PRIVACY_MASKING_TERMS_JSON, encode(terms))
                            .putString(Prefs.Keys.AGENT_PRIVACY_MASKING_REGEX_JSON, encode(regex))
                            .putString(Prefs.Keys.AGENT_PRIVACY_MASKING_ALLOW_JSON, encode(allow))
                            .commit()
                    }.getOrDefault(false)
                    if (saved) onBack() else error = context.getString(R.string.settings_write_failed)
                }
            },
        )
        // Debug-only：wire 预览必须编译门禁在 BuildConfig.DEBUG，Release 不产出该入口。
        if (BuildConfig.DEBUG) {
            TextButton(
                text = stringResource(R.string.privacy_wire_preview_action_debug),
                onClick = {
                    preview = ""
                    error = ""
                    coroutineScope.launch {
                        try {
                            val config = withContext(Dispatchers.IO) {
                                RuntimeConfigRepository.currentRuntimeConfig()
                            }
                            val report = PrivacyMaskingDryRun.buildReport(
                                config = config,
                                sample = sample.text.toString(),
                                options = PrivacyMaskingOptions(
                                    credentialsEnabled = true,
                                    personalDataEnabled = personalDataEnabled,
                                    customTerms = terms.text.lines().map(String::trim).filter(String::isNotEmpty),
                                    customRegexes = regex.text.lines().map(String::trim).filter(String::isNotEmpty),
                                    allowTerms = allow.text.lines().map(String::trim).filter(String::isNotEmpty),
                                ),
                            )
                            preview = report.note + "\n\n" + report.wireJson
                        } catch (failure: Exception) {
                            preview = ""
                            error = failure.message ?: context.getString(R.string.privacy_preview_failed)
                        }
                    }
                },
            )
        }
        TextButton(
            text = stringResource(R.string.privacy_preview_action),
            onClick = {
                try {
                    val session = PrivacyMaskingSession("local-preview")
                    val result = session.redactText(
                        sample.text.toString(),
                        PrivacyMaskingOptions(
                            credentialsEnabled = true,
                            personalDataEnabled = personalDataEnabled,
                            customTerms = terms.text.lines().map(String::trim).filter(String::isNotEmpty),
                            customRegexes = regex.text.lines().map(String::trim).filter(String::isNotEmpty),
                            allowTerms = allow.text.lines().map(String::trim).filter(String::isNotEmpty),
                        ),
                    )
                    preview = result.text
                    error = ""
                } catch (failure: Exception) {
                    preview = ""
                    error = failure.message ?: context.getString(R.string.privacy_preview_failed)
                }
            },
        )
    }
}
