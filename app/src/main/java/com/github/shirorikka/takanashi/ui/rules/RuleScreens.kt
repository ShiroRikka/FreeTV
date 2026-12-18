package com.github.shirorikka.takanashi.ui.rules

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.shirorikka.takanashi.data.rule.InstalledRule
import com.github.shirorikka.takanashi.data.rule.RuleIndexEntry
import com.github.shirorikka.takanashi.data.source.apiHost
import com.github.shirorikka.takanashi.ui.theme.TakanashiTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun ScreenHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBack != null) {
            TextButton(onClick = onBack) { Text("返回") }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

@Composable
private fun MessageBanner(text: String, isError: Boolean = false) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
fun RuleManagementScreen(
    controller: RuleManagementController,
    onBack: () -> Unit,
    onOpenRepository: () -> Unit,
    onOpenRepositorySettings: () -> Unit,
    onOpenImport: () -> Unit,
) {
    val state by controller.state.collectAsState()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            ScreenHeader(title = "规则管理", onBack = onBack) {
                TextButton(onClick = onOpenRepository) { Text("规则仓库") }
                TextButton(onClick = onOpenRepositorySettings) { Text("规则仓库设置") }
            }
        }
        item {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = controller::checkAllUpdates, enabled = !state.checkingUpdates) {
                        Text("检查更新")
                    }
                    TextButton(onClick = controller::checkAllUpdates, enabled = !state.checkingUpdates) {
                        Text("全部更新")
                    }
                    TextButton(onClick = onOpenImport) { Text("导入规则") }
                }
                if (state.checkingUpdates) {
                    Text(
                        text = "正在检查更新…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.updateNotice?.let { notice ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) { MessageBanner(notice, isError = false) }
                        TextButton(onClick = controller::checkAllUpdates) { Text("全部更新") }
                    }
                }
                state.message?.let { MessageBanner(it) }
                state.error?.let { MessageBanner(it, isError = true) }
            }
        }
        if (state.loaded && state.rules.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(TakanashiTokens.CARD_CORNER.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("还没有已安装规则", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "从规则仓库一键安装，或导入单条规则 JSON。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onOpenRepository) { Text("去规则仓库") }
                            TextButton(onClick = onOpenImport) { Text("导入规则") }
                        }
                    }
                }
            }
        }
        items(state.rules, key = { it.id }) { rule ->
            RuleManagementRow(
                rule = rule,
                enabled = state.isEnabled(rule.id),
                deprecated = state.deprecatedById[rule.id],
                updatable = state.isUpdatable(rule.id),
                canMoveUp = state.rules.firstOrNull()?.id != rule.id,
                canMoveDown = state.rules.lastOrNull()?.id != rule.id,
                onToggle = { controller.toggleRule(rule.id, it) },
                onMoveUp = { controller.moveRule(rule.id, -1) },
                onMoveDown = { controller.moveRule(rule.id, 1) },
                onCheckUpdate = { controller.checkUpdate(rule.id) },
                onDelete = { controller.requestDelete(rule.id) },
            )
        }
    }
    state.pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = controller::cancelDelete,
            title = { Text("删除规则？") },
            text = { Text("将删除规则「${target.name}」（${target.id}），该规则的播放源将不再参与搜索。") },
            confirmButton = {
                TextButton(onClick = controller::confirmDelete) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = controller::cancelDelete) { Text("取消") }
            },
        )
    }
}

@Composable
private fun RuleManagementRow(
    rule: InstalledRule,
    enabled: Boolean,
    deprecated: com.github.shirorikka.takanashi.data.rule.DeprecatedRuleEntry?,
    updatable: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        shape = RoundedCornerShape(TakanashiTokens.CARD_CORNER.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${apiHost(rule.api)} · v${rule.version}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = enabled, onCheckedChange = onToggle)
            }
            if (updatable) {
                Text(
                    text = "可更新",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (deprecated != null) {
                Text(
                    text = "已下架 · ${deprecated.since}" + (deprecated.reason?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onMoveUp, enabled = canMoveUp) { Text("上移") }
                TextButton(onClick = onMoveDown, enabled = canMoveDown) { Text("下移") }
                TextButton(onClick = onCheckUpdate) { Text("检查更新") }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

@Composable
fun RuleRepositoryScreen(
    controller: RuleRepositoryController,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by controller.state.collectAsState()
    LaunchedEffect(Unit) { controller.load() }
    RuleRepositoryContent(
        state = state,
        controller = controller,
        onBack = onBack,
        onOpenSettings = onOpenSettings,
    )
}

@Composable
fun RuleRepositoryContent(
    state: RuleRepositoryUiState,
    controller: RuleRepositoryController,
    onBack: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    footer: (@Composable () -> Unit)? = null,
    headerTitle: String = "规则仓库",
) {
    val entries = state.visibleEntries
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            ScreenHeader(title = headerTitle, onBack = onBack) {
                TextButton(onClick = onOpenSettings) { Text("规则仓库设置") }
            }
        }
        item {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.stale) MessageBanner("刷新失败，正在显示上次结果")
                state.errorKind?.let { kind ->
                    val title = when (kind) {
                        RuleRepositoryErrorKind.DefaultUnavailable -> "无法访问规则仓库"
                        RuleRepositoryErrorKind.CustomUnavailable -> "无法访问自定义规则仓库，请检查地址与网络"
                        RuleRepositoryErrorKind.Incompatible -> "规则索引不兼容/损坏"
                    }
                    MessageBanner(title, isError = true)
                }
                if (state.errorKind == RuleRepositoryErrorKind.DefaultUnavailable ||
                    state.errorKind == RuleRepositoryErrorKind.CustomUnavailable ||
                    state.errorKind == RuleRepositoryErrorKind.Incompatible
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = controller::refresh) { Text("重新加载") }
                    }
                }
                state.message?.let { MessageBanner(it) }
                if (state.loading) {
                    Text("正在加载规则仓库…", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = state.query,
                    onValueChange = controller::setQuery,
                    singleLine = true,
                    placeholder = { Text("搜索规则名称或作者") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.filter == RuleFilter.All,
                        onClick = { controller.setFilter(RuleFilter.All) },
                        label = { Text("全部 ${state.allCount}") },
                    )
                    FilterChip(
                        selected = state.filter == RuleFilter.Installed,
                        onClick = { controller.setFilter(RuleFilter.Installed) },
                        label = { Text("已安装 ${state.installedCount}") },
                    )
                    FilterChip(
                        selected = state.filter == RuleFilter.Updatable,
                        onClick = { controller.setFilter(RuleFilter.Updatable) },
                        label = { Text("可更新 ${state.updatableCount}") },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.sort == RuleSort.Recent,
                        onClick = { controller.setSort(RuleSort.Recent) },
                        label = { Text("最近更新") },
                    )
                    FilterChip(
                        selected = state.sort == RuleSort.Name,
                        onClick = { controller.setSort(RuleSort.Name) },
                        label = { Text("名称") },
                    )
                    TextButton(onClick = controller::refresh) { Text("刷新") }
                    if (state.updatableCount > 0) {
                        TextButton(onClick = controller::updateAll) { Text("全部更新") }
                    }
                }
            }
        }
        if (entries.isEmpty() && !state.loading && state.errorKind == null) {
            item {
                Text(
                    text = "暂无规则",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }
        items(entries, key = { it.id }) { entry ->
            RuleRepositoryRow(
                entry = entry,
                installed = state.isInstalled(entry),
                updatable = state.isUpdatable(entry),
                installing = entry.id in state.installingIds,
                onInstall = { controller.install(entry) },
            )
        }
        if (footer != null) {
            item { footer() }
        }
    }
}

@Composable
private fun RuleRepositoryRow(
    entry: RuleIndexEntry,
    installed: Boolean,
    updatable: Boolean,
    installing: Boolean,
    onInstall: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        shape = RoundedCornerShape(TakanashiTokens.CARD_CORNER.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (entry.author.isNotBlank()) {
                    Text(
                        text = entry.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${apiHost(entry.api)} · v${entry.version} · 更新 ${entry.lastUpdate}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                installing -> Button(onClick = {}, enabled = false) { Text("安装中…") }
                updatable -> Button(onClick = onInstall) { Text("更新") }
                installed -> Button(onClick = {}, enabled = false) { Text("已安装") }
                else -> Button(onClick = onInstall) { Text("安装") }
            }
        }
    }
}

@Composable
fun OnboardingScreen(
    repositoryController: RuleRepositoryController,
    managementController: RuleManagementController,
    onboardingController: OnboardingController,
    onOpenSettings: () -> Unit,
) {
    val state by repositoryController.state.collectAsState()
    val onboarding by onboardingController.state.collectAsState()
    LaunchedEffect(Unit) {
        onboardingController.start()
        repositoryController.load()
    }
    RuleRepositoryContent(
        state = state,
        controller = repositoryController,
        onBack = null,
        onOpenSettings = onOpenSettings,
        headerTitle = "先挑几个播放源",
        footer = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "应用不内置任何规则。下面的规则来自 TakanashiRules 规则仓库，点「安装」即可加入，之后随时可增删或更新。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onboardingController::requestLeave) { Text("继续") }
                    TextButton(onClick = onboardingController::requestLeave) { Text("跳过") }
                }
            }
        },
    )
    if (onboarding.pendingSkipConfirm) {
        AlertDialog(
            onDismissRequest = onboardingController::cancelSkip,
            title = { Text("暂不添加规则？") },
            text = { Text("不安装任何规则也可以进入应用，但无法搜索影片；随时可在规则管理里添加。") },
            confirmButton = {
                TextButton(onClick = onboardingController::confirmSkip) { Text("继续") }
            },
            dismissButton = {
                TextButton(onClick = onboardingController::cancelSkip) { Text("返回添加") }
            },
        )
    }
}

@Composable
fun RuleRepositorySettingsScreen(
    controller: RuleRepositoryController,
    onBack: () -> Unit,
) {
    val state by controller.state.collectAsState()
    var input by remember { mutableStateOf(state.customRepositoryUrl.orEmpty()) }
    var info by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    LaunchedEffect(Unit) {
        info = Triple(
            state.effectiveRepositoryUrl.ifEmpty { controller.state.value.effectiveRepositoryUrl },
            "",
            state.activeMirror,
        )
        controller.load()
    }
    val latest = controller.state.collectAsState().value
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(title = "规则仓库设置", onBack = onBack)
        Column(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "当前生效地址：${latest.effectiveRepositoryUrl.ifEmpty { "默认仓库" }}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "默认仓库：${controller.let { com.github.shirorikka.takanashi.data.rule.RuleRepositoryClient.DEFAULT_BASE_URL }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "当前可用镜像：${latest.activeMirror.ifEmpty { "gh-proxy" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    controller.clearSettingsError()
                },
                singleLine = true,
                label = { Text("自定义仓库地址（留空恢复默认）") },
                placeholder = { Text("https://raw.githubusercontent.com/user/repo/main/") },
                modifier = Modifier.fillMaxWidth(),
            )
            latest.settingsError?.let { MessageBanner(it, isError = true) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { controller.applyRepositorySettings(input) }) { Text("保存并生效") }
                TextButton(onClick = { controller.applyRepositorySettings("") }) { Text("恢复默认") }
            }
        }
    }
}

@Composable
fun RuleImportScreen(
    controller: RuleManagementController,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var errors by remember { mutableStateOf<List<com.github.shirorikka.takanashi.data.rule.RuleFieldError>>(emptyList()) }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var doneMessage by remember { mutableStateOf<String?>(null) }
    var origin by remember { mutableStateOf("paste") }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (content != null) {
                text = content
                origin = "file"
                errors = emptyList()
                preview = null
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(title = "规则导入", onBack = onBack)
        Column(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    errors = emptyList()
                    preview = null
                    doneMessage = null
                },
                minLines = 6,
                label = { Text("粘贴单条规则 JSON 文本") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (!clip.isNullOrBlank()) {
                        text = clip
                        origin = "paste"
                        errors = emptyList()
                        preview = null
                    }
                }) { Text("从剪贴板粘贴") }
                TextButton(onClick = { fileLauncher.launch(arrayOf("application/json", "*/*")) }) {
                    Text("选择 .json 文件")
                }
            }
            Button(onClick = {
                doneMessage = null
                when (val result = controller.prepareImport(text, origin)) {
                    is ImportPrepareResult.Invalid -> {
                        errors = result.errors
                        preview = null
                    }
                    is ImportPrepareResult.Preview -> {
                        errors = emptyList()
                        preview = result.preview
                    }
                }
            }) { Text("校验") }
            if (errors.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        errors.forEach { error ->
                            Text(
                                text = "${error.field}: ${error.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }
            preview?.let { p ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(TakanashiTokens.CARD_CORNER.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("确认安装", style = MaterialTheme.typography.titleMedium)
                        Text("名称：${p.summary.name}", style = MaterialTheme.typography.bodyMedium)
                        Text("规则标识：${p.summary.id}", style = MaterialTheme.typography.bodyMedium)
                        Text("API 主机：${p.summary.apiHost}", style = MaterialTheme.typography.bodyMedium)
                        Text("版本：v${p.summary.version}", style = MaterialTheme.typography.bodyMedium)
                        if (p.conflict.message.isNotBlank()) {
                            Text(
                                text = p.conflict.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (p.conflict.kind == com.github.shirorikka.takanashi.data.rule.RuleUpdatePolicy.ConflictKind.DuplicateApiDifferentId) {
                            Text(
                                text = "警告：相同 API 已存在其他规则，仍可继续",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                doneMessage = controller.confirmImport(p)
                                preview = null
                            }) { Text("确认导入") }
                            TextButton(onClick = { preview = null }) { Text("取消") }
                        }
                    }
                }
            }
            doneMessage?.let { MessageBanner(it) }
        }
    }
}

/** 当前时间戳（供 UI 初始化用；真实安装时间由控制器写入）。 */
internal fun nowMillis(): Long = System.currentTimeMillis()

internal fun formatDate(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
