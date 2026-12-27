package io.legado.app.ui.config

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.R
import io.legado.app.help.book.ContentCacheGuard
import io.legado.app.help.config.AppConfig
import io.legado.app.ui.theme.AppDimens
import io.legado.app.ui.widget.components.AppPageTopBar
import io.legado.app.ui.widget.components.AppScaffold

/**
 * 正文校验页（入口：我的 - 正文校验）。
 *
 * 页面结构（自上而下）：
 * 1. 两个开关行：「正文缓存防覆盖校验」「看过的章节命中跳过规则也缓存」，样式与规则行一致；
 * 2. 「内置规则」文件夹：内置校验规则统一收在文件夹里，点进去是子页面（标题「内置规则」），
 *    里面的开关、编辑、单条菜单行为与原来一致；
 * 3. 自定义跳过规则列表（平铺），支持多选/全选/反选/批量删除（只作用于自定义规则，不碰内置文件夹）。
 *
 * 顶部「已配置 N 条」计数口径：每条自定义规则算 1 条，内置规则整个文件夹算 1 条。
 * 规则持久化在 [ContentCacheGuard.getSkipRules] / [ContentCacheGuard.saveSkipRules]（内置、自定义仍在同一个存储里）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentGuardSkipRuleScreen(onBackClick: () -> Unit) {
    val rules = remember { ContentCacheGuard.getSkipRules().toMutableStateList() }
    // 正文缓存防覆盖校验总开关（和阅读页/书架菜单里的「正文校验」共用 AppConfig.contentCacheGuard 同一个值）
    var guardEnabled by remember { mutableStateOf(AppConfig.contentCacheGuard) }
    // 看过的章节命中跳过规则也缓存（和阅读页共用 AppConfig.contentGuardCacheOnRead 同一个值）
    var cacheOnRead by remember { mutableStateOf(AppConfig.contentGuardCacheOnRead) }
    // 是否在「内置规则」文件夹子页面里
    var inBuiltinFolder by remember { mutableStateOf(false) }
    // null：无弹窗；-1：新增；>=0：编辑对应下标的规则（下标是 rules 全量列表里的下标）
    var editIndex by remember { mutableStateOf<Int?>(null) }
    var deleteIndex by remember { mutableStateOf<Int?>(null) }
    // 多选只针对自定义规则：用「内置类型|规则内容」做稳定 key，规则开关变化不会丢选中
    val selectedKeys = remember { mutableStateListOf<String>() }
    var menuIndex by remember { mutableStateOf<Int?>(null) }
    var deleteSelected by remember { mutableStateOf(false) }
    val ruleKey: (ContentCacheGuard.SkipRule) -> String = { "${it.builtin}|${it.pattern}" }

    // 内置规则（文件夹里的条目）与自定义规则（主页平铺）在同一个 rules 列表里的下标
    val builtinIndices = rules.indices.filter { rules[it].builtin.isNotEmpty() }
    val customIndices = rules.indices.filter { rules[it].builtin.isEmpty() }
    val customKeys = customIndices.map { ruleKey(rules[it]) }

    fun persist() {
        ContentCacheGuard.saveSkipRules(rules.toList())
    }

    // 文件夹子页面按返回键回主页
    BackHandler(enabled = inBuiltinFolder) {
        menuIndex = null
        inBuiltinFolder = false
    }

    AppScaffold(
        topBar = {
            if (inBuiltinFolder) {
                AppPageTopBar(
                    title = stringResource(R.string.content_guard_rule_folder_name),
                    subtitle = stringResource(
                        R.string.content_guard_rule_folder_count,
                        builtinIndices.size,
                    ),
                    onBackClick = {
                        menuIndex = null
                        inBuiltinFolder = false
                    },
                )
            } else {
                AppPageTopBar(
                    title = stringResource(R.string.content_guard_skip_rules_title),
                    // 计数口径：自定义规则每条算 1 条，内置规则整个文件夹算 1 条
                    subtitle = stringResource(
                        R.string.content_guard_skip_rules_count,
                        customIndices.size + 1,
                    ),
                    onBackClick = onBackClick,
                    actions = {
                        IconButton(onClick = { editIndex = -1 }) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.add),
                            )
                        }
                    },
                )
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
            ) {
                if (inBuiltinFolder) {
                    // ---------- 内置规则文件夹子页面 ----------
                    items(builtinIndices) { index ->
                        val rule = rules[index]
                        SkipRuleRow(
                            rule = rule,
                            // 内置规则只读：只能看、只能开关（停用/启用），不能编辑也不能删除
                            editable = false,
                            selectable = false,
                            checked = false,
                            onCheckedChange = {},
                            menuExpanded = false,
                            onMenuClick = {},
                            onMenuDismiss = {},
                            onEdit = {},
                            onEnabledChange = { on ->
                                rules[index] = rule.copy(enabled = on)
                                persist()
                            },
                            onDelete = { deleteIndex = index },
                        )
                    }
                } else {
                    // ---------- 主页 ----------
                    // 两个开关：与下面规则行同款扁平行样式（左侧对勾 + 标题/副标题 + 右侧开关），不做圆角卡片
                    item {
                        GuardSwitchRow(
                            title = stringResource(R.string.pt_content_cache_guard),
                            checked = guardEnabled,
                            onCheckedChange = { checked ->
                                guardEnabled = checked
                                AppConfig.contentCacheGuard = checked
                            },
                        )
                    }
                    item {
                        GuardSwitchRow(
                            title = stringResource(R.string.content_guard_cache_on_read),
                            summary = stringResource(R.string.content_guard_cache_on_read_summary),
                            checked = cacheOnRead,
                            onCheckedChange = { checked ->
                                cacheOnRead = checked
                                AppConfig.contentGuardCacheOnRead = checked
                            },
                        )
                    }
                    item {
                        Text(
                            text = stringResource(R.string.content_guard_skip_rules_desc),
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(
                                start = AppDimens.screenPadding + 4.dp,
                                end = AppDimens.screenPadding + 4.dp,
                                top = 8.dp,
                                bottom = 4.dp,
                            ),
                        )
                    }
                    // 内置规则文件夹：五条内置规则收在这里，点进去看/改
                    item {
                        BuiltinFolderRow(
                            count = builtinIndices.size,
                            onClick = {
                                menuIndex = null
                                inBuiltinFolder = true
                            },
                        )
                    }
                    if (customIndices.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = AppDimens.screenPadding),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = stringResource(R.string.content_guard_skip_rules_empty),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 15.sp,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.content_guard_skip_rules_empty_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    } else {
                        items(customIndices) { index ->
                            val rule = rules[index]
                            SkipRuleRow(
                                rule = rule,
                                editable = true,
                                selectable = true,
                                checked = ruleKey(rule) in selectedKeys,
                                onCheckedChange = { on ->
                                    if (on) {
                                        if (ruleKey(rule) !in selectedKeys) {
                                            selectedKeys.add(ruleKey(rule))
                                        }
                                    } else {
                                        selectedKeys.remove(ruleKey(rule))
                                    }
                                },
                                menuExpanded = menuIndex == index,
                                onMenuClick = { menuIndex = index },
                                onMenuDismiss = { menuIndex = null },
                                onEdit = { editIndex = index },
                                onEnabledChange = { on ->
                                    rules[index] = rule.copy(enabled = on)
                                    persist()
                                },
                                onDelete = { deleteIndex = index },
                            )
                        }
                    }
                }
            }
            // 底部多选操作栏（仅主页、仅自定义规则；内置文件夹及其条目不参与批量操作）
            if (!inBuiltinFolder && customIndices.isNotEmpty()) {
                val allSelected = customKeys.isNotEmpty() && customKeys.all { it in selectedKeys }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = allSelected,
                        onCheckedChange = { on ->
                            selectedKeys.clear()
                            if (on) selectedKeys.addAll(customKeys)
                        },
                    )
                    Text(
                        text = stringResource(R.string.select_all) +
                            " (${selectedKeys.count { it in customKeys }}/${customKeys.size})",
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(
                        onClick = {
                            val inverted = customKeys.filter { it !in selectedKeys }
                            selectedKeys.clear()
                            selectedKeys.addAll(inverted)
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Text(stringResource(R.string.revert_selection), fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { deleteSelected = true },
                        enabled = selectedKeys.count { it in customKeys } > 0,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Text(stringResource(R.string.delete), fontSize = 13.sp)
                    }
                }
            }
        }
    }

    editIndex?.let { index ->
        SkipRuleEditDialog(
            initial = if (index >= 0) rules.getOrNull(index) else null,
            onDismiss = { editIndex = null },
            onConfirm = { rule ->
                if (index in rules.indices) {
                    rules[index] = rule
                } else {
                    rules.add(rule)
                }
                persist()
                editIndex = null
            },
        )
    }

    val deleteIdx = deleteIndex
    if (deleteIdx != null) {
        val rule = rules.getOrNull(deleteIdx)
        if (rule != null) {
            AlertDialog(
                onDismissRequest = { deleteIndex = null },
                title = { Text(stringResource(R.string.content_guard_skip_rule_delete_title)) },
                text = {
                    Text(stringResource(R.string.content_guard_skip_rule_delete_message, rule.pattern))
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (deleteIdx in rules.indices) {
                            selectedKeys.remove(ruleKey(rule))
                            rules.removeAt(deleteIdx)
                        }
                        persist()
                        deleteIndex = null
                    }) {
                        Text(stringResource(R.string.delete))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { deleteIndex = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
    }

    if (deleteSelected) {
        val count = selectedKeys.count { it in customKeys }
        AlertDialog(
            onDismissRequest = { deleteSelected = false },
            title = { Text(stringResource(R.string.content_guard_skip_rule_delete_title)) },
            text = { Text("确定删除选中的 $count 条规则？") },
            confirmButton = {
                TextButton(onClick = {
                    val toRemove = selectedKeys.toSet()
                    // 只删自定义规则；内置规则在文件夹里，不参与批量删除
                    rules.removeAll { it.builtin.isEmpty() && ruleKey(it) in toRemove }
                    selectedKeys.clear()
                    persist()
                    deleteSelected = false
                }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteSelected = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/** 一条校验规则行：复选框（仅自定义规则有）、标题/副标题、开关、（仅自定义规则）铅笔和三点菜单，行尾细分隔线 */
@Composable
private fun SkipRuleRow(
    rule: ContentCacheGuard.SkipRule,
    editable: Boolean,
    selectable: Boolean,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    menuExpanded: Boolean,
    onMenuClick: () -> Unit,
    onMenuDismiss: () -> Unit,
    onEdit: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val builtin = rule.builtin.isNotEmpty()
    val toggleOnly = ContentCacheGuard.isToggleOnlyRule(rule)
    val title = if (builtin) {
        stringResource(
            R.string.content_guard_rule_builtin_name,
            builtinRuleName(rule),
        )
    } else {
        rule.pattern
    }
    val subtitle = if (toggleOnly) {
        stringResource(R.string.content_guard_rule_type_builtin_toggle)
    } else {
        val type = stringResource(
            if (rule.isRegex) {
                R.string.content_guard_skip_rule_type_regex
            } else {
                R.string.content_guard_skip_rule_type_text
            }
        )
        if (builtin) "$type · ${rule.pattern}" else type
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(enabled = editable && !toggleOnly) { onEdit() }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectable) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                )
                Spacer(Modifier.width(4.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Switch(
                checked = rule.enabled,
                onCheckedChange = onEnabledChange,
            )
            // 铅笔编辑和三点菜单只在可编辑的行（自定义规则）出现；
            // 内置规则只保留开关，不提供编辑/删除入口
            if (editable) {
                IconButton(
                    onClick = onEdit,
                    enabled = !toggleOnly,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.edit),
                        modifier = Modifier.size(21.dp),
                        tint = if (toggleOnly) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                Box {
                    IconButton(
                        onClick = onMenuClick,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.more_menu),
                            modifier = Modifier.size(21.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = onMenuDismiss,
                    ) {
                        if (!toggleOnly) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.edit)) },
                                onClick = {
                                    onMenuDismiss()
                                    onEdit()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete)) },
                            onClick = {
                                onMenuDismiss()
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        )
    }
}

/** 开关行（正文缓存防覆盖校验 / 看过的章节命中跳过规则也缓存）：与规则行同款扁平样式，无铅笔和三点菜单 */
@Composable
private fun GuardSwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧对勾占位与规则行的复选框同宽，标题列上下对齐
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = if (checked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                    },
                )
            }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!summary.isNullOrEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    // 和下面规则行的副标题同一尺寸：12sp/16sp、单行，两行开关高度一致、也与规则行同高
                    Text(
                        text = summary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        )
    }
}

/** 「内置规则」文件夹条目：像文件管理里的文件夹，点进去是内置规则子页面 */
@Composable
private fun BuiltinFolderRow(
    count: Int,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.content_guard_rule_folder_name),
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.content_guard_rule_folder_count, count),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.content_guard_rule_folder_name),
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        )
    }
}

/** 内置校验规则的中文名（不同内置类型对应不同判断） */
@Composable
private fun builtinRuleName(rule: ContentCacheGuard.SkipRule): String {
    return stringResource(
        when (rule.builtin) {
            ContentCacheGuard.BUILTIN_PAYWALL -> R.string.content_guard_rule_paywall
            ContentCacheGuard.BUILTIN_ABNORMAL -> R.string.content_guard_rule_abnormal
            ContentCacheGuard.BUILTIN_SHORT -> R.string.content_guard_rule_short
            ContentCacheGuard.BUILTIN_SHRINK -> R.string.content_guard_rule_shrink
            ContentCacheGuard.BUILTIN_CHAPTER -> R.string.content_guard_rule_chapter
            else -> R.string.content_guard_rule_builtin_name_unknown
        }
    )
}

/** 单条跳过规则编辑弹窗：匹配内容 + 是否正则（非法正则不允许保存） */
@Composable
private fun SkipRuleEditDialog(
    initial: ContentCacheGuard.SkipRule?,
    onDismiss: () -> Unit,
    onConfirm: (ContentCacheGuard.SkipRule) -> Unit,
) {
    var pattern by remember { mutableStateOf(initial?.pattern.orEmpty()) }
    var isRegex by remember { mutableStateOf(initial?.isRegex ?: false) }
    val patternTrim = pattern.trim()
    val regexError = isRegex && patternTrim.isNotEmpty() &&
        runCatching { Regex(patternTrim) }.isFailure

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial == null) R.string.content_guard_skip_rule_add
                    else R.string.content_guard_skip_rule_edit
                )
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text(stringResource(R.string.content_guard_skip_rule_pattern)) },
                    placeholder = { Text(stringResource(R.string.content_guard_skip_rule_pattern_hint)) },
                    isError = regexError,
                    supportingText = if (regexError) {
                        { Text(stringResource(R.string.content_guard_skip_rule_regex_invalid)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = isRegex, onCheckedChange = { isRegex = it })
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.content_guard_skip_rule_regex),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        ContentCacheGuard.SkipRule(
                            pattern = patternTrim,
                            isRegex = isRegex,
                            builtin = initial?.builtin.orEmpty(),
                            enabled = initial?.enabled ?: true,
                        )
                    )
                },
                enabled = patternTrim.isNotEmpty() && !regexError,
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
