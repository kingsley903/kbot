package com.kbot.app

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kbot.app.ai.ChatMessage
import com.kbot.app.ai.OpenAiCompatibleClient
import com.kbot.app.ai.ProviderConfigStore
import com.kbot.app.data.*
import com.kbot.app.domain.PromptBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val vm by viewModels<KbotViewModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KbotTheme { KbotApp(vm) } }
    }
}

private val MODE_ORDER = listOf("automatic", "ask_me_first", "mention_only", "ignore")
private fun modeLabel(mode: String): String = when (mode) {
    "ask_me_first" -> "Ask Me First"
    "mention_only" -> "Mention Only"
    "ignore" -> "Ignore"
    else -> "Automatic"
}
private fun nextMode(mode: String): String = MODE_ORDER[(MODE_ORDER.indexOf(mode).coerceAtLeast(0) + 1) % MODE_ORDER.size]

class KbotViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = KbotDatabase.get(application).dao()
    private val secure = ProviderConfigStore(application)
    private val automation = AutomationState(application)
    private val client = OpenAiCompatibleClient(secure)
    val conversations = dao.observeConversations()
    val conversationsWithContacts = dao.observeConversationsWithContacts()
    val contacts = dao.observeContacts()
    val memories = dao.observeMemories()
    val approvals = dao.observeApprovals()
    val circles = dao.observeCircles()
    val circleMembers = dao.observeCircleMembers()
    val groups = dao.observeGroups()
    val takeovers = dao.observeTakeovers()
    val ownerProfile = dao.observeOwnerProfile()
    val processingCount = dao.observeProcessingCount()
    val processingRecords = dao.observeProcessingRecords()
    val automationRules = dao.observeAutomationRules()
    private val _baseUrl = MutableStateFlow(secure.baseUrl()); val baseUrl = _baseUrl.asStateFlow()
    private val _model = MutableStateFlow(secure.model()); val model = _model.asStateFlow()
    private val _apiKey = MutableStateFlow(secure.apiKey()); val apiKey = _apiKey.asStateFlow()
    private val _paused = MutableStateFlow(automation.paused); val paused = _paused.asStateFlow()
    private val _autoReply = MutableStateFlow(automation.autoReplyEnabled); val autoReply = _autoReply.asStateFlow()
    private val _busy = MutableStateFlow(false); val busy = _busy.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null); val notice = _notice.asStateFlow()
    private val _chat = MutableStateFlow<List<Pair<String, String>>>(emptyList()); val chat = _chat.asStateFlow()
    private val _models = MutableStateFlow<List<String>>(emptyList()); val models = _models.asStateFlow()

    fun updateProvider(url: String, modelName: String, key: String) {
        _baseUrl.value = url; _model.value = modelName; _apiKey.value = key
    }
    fun saveProvider() {
        runCatching { secure.save(_baseUrl.value, _model.value, _apiKey.value) }
            .onSuccess { _notice.value = "Provider settings saved securely on this device." }
            .onFailure { _notice.value = "Could not save provider settings: ${it.message}" }
    }
    fun fetchModels() {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            runCatching { client.listModels() }
                .onSuccess { _models.value = it; _notice.value = if (it.isEmpty()) "Provider returned no models." else "Loaded ${it.size} model(s) from the provider." }
                .onFailure { _notice.value = "Could not list models (provider may not support GET /models): ${it.message}" }
            _busy.value = false
        }
    }
    fun pause() {
        _paused.value = !_paused.value
        automation.paused = _paused.value
        _notice.value = if (_paused.value) "Automation paused." else "Automation resumed."
    }
    fun setAutoReply(enabled: Boolean) {
        _autoReply.value = enabled
        automation.autoReplyEnabled = enabled
        _notice.value = if (enabled) "Automatic replies ON. Kbot will send only when policy allows and the source app exposes a reply action."
        else "Automatic replies OFF. Kbot will store and decide, but will not send."
    }
    fun addMemory(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch { dao.upsertMemory(MemoryEntity(UUID.randomUUID().toString(), "global", text.trim())); _notice.value = "Memory saved." }
    }
    fun deleteMemory(id: String) { viewModelScope.launch { dao.deleteMemory(id); _notice.value = "Memory deleted." } }
    fun ignoreContact(contact: ContactEntity, ignored: Boolean) { viewModelScope.launch { dao.setIgnored(contact.id, ignored) } }
    fun cycleContactMode(contact: ContactEntity) {
        viewModelScope.launch { dao.setContactMode(contact.id, nextMode(contact.replyMode)) }
    }
    fun decideApproval(item: ApprovalEntity, approve: Boolean) {
        viewModelScope.launch { dao.updateApproval(item.id, if (approve) "approved" else "rejected"); _notice.value = if (approve) "Approval marked approved. Sending still requires a supported live reply action." else "Suggestion rejected." }
    }
    fun createCircle(name: String, instructions: String, mode: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            dao.upsertCircle(CircleEntity(UUID.randomUUID().toString(), name.trim(), instructions.trim(), mode))
            _notice.value = "Circle saved."
        }
    }
    fun deleteCircle(circle: CircleEntity) {
        viewModelScope.launch { dao.deleteCircleMembers(circle.id); dao.deleteCircle(circle.id); _notice.value = "Circle deleted." }
    }
    fun toggleCircleMember(circleId: String, contactId: String, isMember: Boolean) {
        viewModelScope.launch {
            if (isMember) dao.removeCircleMember(circleId, contactId)
            else dao.addCircleMember(CircleMemberEntity(circleId, contactId))
        }
    }
    fun createGroup(name: String, platform: String, mode: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            dao.upsertGroup(GroupChatEntity(UUID.randomUUID().toString(), platform.trim().uppercase().ifBlank { "WHATSAPP" }, name.trim(), mode))
            _notice.value = "Group saved."
        }
    }
    fun deleteGroup(group: GroupChatEntity) { viewModelScope.launch { dao.deleteGroup(group.id); _notice.value = "Group deleted." } }
    fun setGroupEnabled(group: GroupChatEntity, enabled: Boolean) { viewModelScope.launch { dao.setGroupEnabled(group.id, enabled) } }
    fun cycleGroupMode(group: GroupChatEntity) { viewModelScope.launch { dao.setGroupMode(group.id, nextMode(group.replyMode)) } }
    fun saveOwnerProfile(profile: OwnerProfileEntity) {
        viewModelScope.launch { dao.upsertOwnerProfile(profile); _notice.value = "Owner profile saved." }
    }
    fun setTakeover(conversation: ConversationEntity, enabled: Boolean) {
        viewModelScope.launch {
            dao.upsertTakeover(ManualTakeoverEntity(conversation.id, enabled))
            _notice.value = if (enabled) "Manual takeover ON for ${conversation.displayName}." else "Manual takeover OFF for ${conversation.displayName}."
        }
    }
    fun createAutomationRule(scopeType: String, scopeId: String, replyMode: String, enabled: Boolean) {
        viewModelScope.launch {
            dao.upsertAutomationRule(AutomationRuleEntity(UUID.randomUUID().toString(), scopeType, scopeId, replyMode, enabled))
            _notice.value = "Automation rule created."
        }
    }
    fun deleteAutomationRule(id: String) {
        viewModelScope.launch { dao.deleteAutomationRule(id); _notice.value = "Rule deleted." }
    }
    fun exportData() {
        viewModelScope.launch {
            runCatching {
                val sb = StringBuilder("Kbot local export\n\n")
                sb.appendLine("== Conversations =="); dao.getConversationsList().forEach { sb.appendLine("${it.id}\t${it.platform}\t${it.displayName}\tgroup=${it.isGroup}") }
                sb.appendLine("\n== Messages =="); dao.getAllMessages().forEach { sb.appendLine("${it.conversationId}\t${it.direction}\t${it.status}\t${it.body}") }
                sb.appendLine("\n== Contacts =="); dao.getContactsList().forEach { sb.appendLine("${it.displayName}\t${it.platform}\tmode=${it.replyMode}\tignored=${it.ignored}") }
                sb.appendLine("\n== Memories =="); dao.getMemoriesList().forEach { sb.appendLine(it.content) }
                sb.appendLine("\n== Approvals =="); dao.getApprovalsList().forEach { sb.appendLine("${it.state}\t${it.reason}\t${it.incomingText}\t-> ${it.suggestedReply}") }
                val dir = getApplication<Application>().getExternalFilesDir(null) ?: getApplication<Application>().cacheDir
                File(dir, "kbot-export.txt").writeText(sb.toString())
            }.onSuccess { _notice.value = "Export written to app storage (kbot-export.txt). Provider credentials are not included." }
             .onFailure { _notice.value = "Export failed: ${it.message}" }
        }
    }
    fun clearAllData() {
        viewModelScope.launch {
            dao.deleteAllMessages(); dao.deleteAllConversations(); dao.deleteAllContacts(); dao.deleteAllApprovals()
            dao.deleteAllMemories(); dao.deleteAllCircles(); dao.deleteAllCircleMembers(); dao.deleteAllGroups()
            dao.deleteAllAutomationRules(); dao.deleteAllPlatformConfigurations(); dao.deleteAllProcessingRecords()
            dao.deleteAllTakeovers(); dao.deleteAllOwnerProfiles()
            secure.clear()
            automation.paused = false; automation.autoReplyEnabled = false
            _paused.value = false; _autoReply.value = false
            _baseUrl.value = secure.baseUrl(); _model.value = secure.model(); _apiKey.value = secure.apiKey()
            _chat.value = emptyList(); _models.value = emptyList()
            _notice.value = "All local Kbot data and provider credentials were deleted from this device."
        }
    }
    fun clearProcessingRecords() {
        viewModelScope.launch { dao.deleteAllProcessingRecords(); _notice.value = "Processing logs cleared." }
    }
    fun sendTestMessage(text: String) {
        if (text.isBlank() || _busy.value) return
        _chat.value = _chat.value + ("You" to text)
        _busy.value = true
        viewModelScope.launch {
            val conversationId = "local-playground"
            dao.upsertConversation(ConversationEntity(conversationId, "local-owner", "AI Playground", "local", false))
            dao.insertMessage(MessageEntity(UUID.randomUUID().toString(), UUID.randomUUID().toString(), conversationId, text, "incoming", "stored"))
            try {
                val profile = dao.getOwnerProfile()
                val ownerName = profile?.preferredName?.takeIf { it.isNotBlank() } ?: profile?.fullName?.takeIf { it.isNotBlank() } ?: "the account owner"
                val profileText = profile?.let { p ->
                    listOf(p.occupation, p.businessDescription, p.servicesAndPrices, p.availability, p.preferredLanguage, p.preferredTone, p.instructions, p.boundaries)
                        .filter { it.isNotBlank() }.joinToString("\n")
                }.orEmpty()
                val history = _chat.value.dropLast(1).takeLast(50).map { ChatMessage(if (it.first == "Kbot") "assistant" else "user", it.second) } + ChatMessage("user", text)
                val prompt = PromptBuilder.build(ownerName, profileText, "", dao.getMemoriesList().take(20).map { it.content })
                val reply = client.reply(prompt, history)
                _chat.value = _chat.value + ("Kbot" to reply)
                dao.insertMessage(MessageEntity(UUID.randomUUID().toString(), UUID.randomUUID().toString(), conversationId, reply, "outgoing", "generated"))
            } catch (e: Exception) {
                _notice.value = e.message ?: "AI request failed. Check provider settings and connection."
                _chat.value = _chat.value + ("System" to "I couldn't reach the configured AI provider. Check Settings.")
            } finally { _busy.value = false }
        }
    }
    fun dismissNotice() { _notice.value = null }
}

private val Ink = Color(0xFF0A0A0C)
private val Panel = Color(0xFF17171B)
private val Red = Color(0xFFE53935)
private val Soft = Color(0xFFB8B8C2)

@Composable fun KbotTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Red, secondary = Color(0xFFFF7772), background = Ink, surface = Panel, onBackground = Color.White, onSurface = Color.White), content = content)
}

private enum class Page(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Home("Home", Icons.Default.Home), Conversations("Conversations", Icons.AutoMirrored.Filled.Chat), Circles("Circles", Icons.Default.Groups), Settings("Settings", Icons.Default.Settings),
    Groups("Groups", Icons.Default.GroupWork), Memory("Memory", Icons.Default.Psychology), Approvals("Approvals", Icons.AutoMirrored.Filled.Rule), Rules("Rules", Icons.Default.Build), Logs("Logs", Icons.Default.History)
}

@Composable fun KbotApp(vm: KbotViewModel) {
    var page by remember { mutableStateOf(Page.Home) }
    val conversationsWithContacts by vm.conversationsWithContacts.collectAsStateWithLifecycle(emptyList())
    val memories by vm.memories.collectAsStateWithLifecycle(emptyList())
    val approvals by vm.approvals.collectAsStateWithLifecycle(emptyList())
    val circles by vm.circles.collectAsStateWithLifecycle(emptyList())
    val circleMembers by vm.circleMembers.collectAsStateWithLifecycle(emptyList())
    val groups by vm.groups.collectAsStateWithLifecycle(emptyList())
    val takeovers by vm.takeovers.collectAsStateWithLifecycle(emptyList())
    val ownerProfile by vm.ownerProfile.collectAsStateWithLifecycle(null)
    val processingCount by vm.processingCount.collectAsStateWithLifecycle(0)
    val processingRecords by vm.processingRecords.collectAsStateWithLifecycle(emptyList())
    val automationRules by vm.automationRules.collectAsStateWithLifecycle(emptyList())
    val paused by vm.paused.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    Scaffold(containerColor = Ink, bottomBar = {
        NavigationBar(containerColor = Color(0xFF111115)) {
            listOf(Page.Home, Page.Conversations, Page.Circles, Page.Settings, Page.Logs).forEach { item ->
                NavigationBarItem(selected = page == item, onClick = { page = item }, icon = { Icon(item.icon, null) }, label = { Text(item.label) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Red, selectedTextColor = Color.White, indicatorColor = Color(0xFF3B1717), unselectedIconColor = Soft, unselectedTextColor = Soft))
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().background(Ink).padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column { Text("K.BOT", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black); Text("PERSONAL AI ASSISTANT", color = Soft, style = MaterialTheme.typography.labelSmall) }
                Surface(color = if (paused) Color(0xFF4A2424) else Color(0xFF183B2A), shape = RoundedCornerShape(50)) { Text(if (paused) "PAUSED" else "READY", Modifier.padding(horizontal = 12.dp, vertical = 7.dp), color = if (paused) Color(0xFFFF8A80) else Color(0xFF7CE0A0), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
            }
            if (notice != null) { Surface(color = Color(0xFF3A2020), modifier = Modifier.fillMaxWidth().clickable { vm.dismissNotice() }.padding(horizontal = 16.dp), shape = RoundedCornerShape(12.dp)) { Text(notice!!, Modifier.padding(12.dp), color = Color.White) } }
            when (page) {
                Page.Home -> HomePage(conversationsWithContacts.size, approvals.size, memories.size, paused, { vm.pause() }, { page = it })
                Page.Conversations -> ConversationsPage(conversationsWithContacts, takeovers, vm)
                Page.Circles -> CirclesPage(circles, circleMembers, conversationsWithContacts.map { it.conversation.contactKey }.distinct().mapNotNull { key -> conversationsWithContacts.find { it.conversation.contactKey == key }?.contact }.filterNotNull(), vm)
                Page.Settings -> SettingsPage(vm, ownerProfile, processingCount, { page = it })
                Page.Groups -> GroupsPage(groups, vm)
                Page.Memory -> MemoryPage(memories, vm)
                Page.Approvals -> ApprovalsPage(approvals, vm)
                Page.Rules -> RulesPage(automationRules, vm)
                Page.Logs -> ProcessingRecordsPage(processingRecords, vm)
            }
        }
    }
}

@Composable private fun HomePage(chats: Int, approvals: Int, memories: Int, paused: Boolean, onPause: () -> Unit, navigate: (Page) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Your command overview", color = Soft) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatCard("CONVERSATIONS", chats.toString(), Modifier.weight(1f)); StatCard("APPROVALS", approvals.toString(), Modifier.weight(1f)) } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatCard("MEMORIES", memories.toString(), Modifier.weight(1f)); StatCard("RULES", "0", Modifier.weight(1f)) } }
        item { Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("AUTOMATION CONTROL", color = Soft, style = MaterialTheme.typography.labelSmall); Text(if (paused) "Kbot is paused" else "Kbot is ready", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Pause disables automated processing. No messages are sent from this dashboard.", color = Soft); Button(onClick = onPause, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text(if (paused) "Resume Kbot" else "Emergency pause") } } } }
        item { Text("WORKSPACES", color = Soft, style = MaterialTheme.typography.labelSmall) }
        items(listOf(Page.Groups, Page.Memory, Page.Approvals, Page.Rules)) { item -> Card(Modifier.fillMaxWidth().clickable { navigate(item) }, colors = CardDefaults.cardColors(containerColor = Panel)) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(item.icon, null, tint = Red); Spacer(Modifier.width(12.dp)); Text(item.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Icon(Icons.Default.ChevronRight, null, tint = Soft) } } }
        item { Text("Messaging integrations require explicit notification access. Availability of message content and reply actions varies by app and notification.", color = Soft, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 12.dp)) }
    }
}

@Composable private fun StatCard(label: String, value: String, modifier: Modifier) { Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) { Column(Modifier.padding(14.dp)) { Text(label, color = Soft, style = MaterialTheme.typography.labelSmall); Text(value, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) } } }

@Composable private fun ConversationsPage(
    conversations: List<ConversationWithContact>,
    takeovers: List<ManualTakeoverEntity>,
    vm: KbotViewModel
) {
    var searchQuery by remember { mutableStateOf("") }
    var filterIgnored by remember { mutableStateOf(false) }
    var filterTakeover by remember { mutableStateOf(false) }
    var filterMode by remember { mutableStateOf<String?>(null) }
    val takeoverById = takeovers.associateBy { it.conversationId }
    val filtered = conversations.filter { cwc ->
        val c = cwc.conversation
        val contact = cwc.contact
        val matchesSearch = searchQuery.isBlank() ||
            c.displayName.contains(searchQuery, ignoreCase = true) ||
            c.platform.contains(searchQuery, ignoreCase = true)
        val matchesIgnored = !filterIgnored || cwc.isIgnored
        val matchesTakeover = !filterTakeover || (takeoverById[c.id]?.enabled == true)
        val matchesMode = filterMode == null || cwc.replyMode == filterMode
        matchesSearch && matchesIgnored && matchesTakeover && matchesMode
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Conversations", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Unified view: ignore, reply mode, and takeover per conversation. Contacts are created from notifications.", color = Soft, style = MaterialTheme.typography.bodySmall)
        // Search + filter bar
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.Start) {
            OutlinedTextField(
                value = searchQuery, onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search name or platform") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search", tint = Soft) }
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filterIgnored, onClick = { filterIgnored = !filterIgnored }, label = { Text("Ignored", style = MaterialTheme.typography.labelSmall) })
                FilterChip(selected = filterTakeover, onClick = { filterTakeover = !filterTakeover }, label = { Text("Takeover ON", style = MaterialTheme.typography.labelSmall) })
                FilterChip(selected = filterMode != null, onClick = { filterMode = if (filterMode == "automatic") "ask_me_first" else if (filterMode == "ask_me_first") "mention_only" else if (filterMode == "mention_only") "ignore" else null }, label = { Text("Mode: ${filterMode?.let { modeLabel(it) } ?: "All"}", style = MaterialTheme.typography.labelSmall) })
            }
        }
        if (filtered.isEmpty()) {
            EmptyState(if (searchQuery.isNotBlank() || filterIgnored || filterTakeover || filterMode != null) "No conversations match the filters" else "No conversations captured yet")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered) { cwc ->
                    val c = cwc.conversation
                    val contact = cwc.contact
                    val takeoverEnabled = takeoverById[c.id]?.enabled == true
                    Card(colors = CardDefaults.cardColors(containerColor = if (takeoverEnabled) Color(0xFF3B1717) else Panel), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.displayName, fontWeight = FontWeight.Bold)
                                    Text("${c.platform}${if (c.isGroup) " · group" else ""} · ${cwc.contactPlatform}", color = Soft, style = MaterialTheme.typography.labelSmall)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(modeLabel(cwc.replyMode), color = Red, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                        if (cwc.isIgnored) Text("IGNORED", color = Color(0xFFFF8A80), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                    if (takeoverEnabled) Text("MANUAL TAKEOVER ACTIVE", color = Color(0xFFFF8A80), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { vm.ignoreContact(contact!!, !cwc.isIgnored) }, contentPadding = PaddingValues(0.dp)) { Text(if (cwc.isIgnored) "Unignore" else "Ignore", style = MaterialTheme.typography.labelSmall, color = if (cwc.isIgnored) Color(0xFF7CE0A0) else Red) }
                                TextButton(onClick = { vm.cycleContactMode(contact!!) }, contentPadding = PaddingValues(0.dp)) { Text("Cycle mode", style = MaterialTheme.typography.labelSmall, color = Red) }
                                Spacer(Modifier.weight(1f))
                                Switch(checked = takeoverEnabled, onCheckedChange = { vm.setTakeover(c, it) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun RulesPage(rules: List<AutomationRuleEntity>, vm: KbotViewModel) {
    var scopeType by remember { mutableStateOf("contact") }
    var scopeId by remember { mutableStateOf("") }
    var replyMode by remember { mutableStateOf("automatic") }
    var enabled by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Automation Rules", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Create rules that override contact/circle/group defaults. Scope types: contact, circle, group, platform. Rules are evaluated in priority order.", color = Soft, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(scopeId, { scopeId = it }, Modifier.fillMaxWidth(), label = { Text("Scope ID (contactKey, circleId, groupId, or platform name)") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(selected = scopeType == "contact", onClick = { scopeType = "contact" }, label = { Text("Contact", style = MaterialTheme.typography.labelSmall) })
            FilterChip(selected = scopeType == "circle", onClick = { scopeType = "circle" }, label = { Text("Circle", style = MaterialTheme.typography.labelSmall) })
            FilterChip(selected = scopeType == "group", onClick = { scopeType = "group" }, label = { Text("Group", style = MaterialTheme.typography.labelSmall) })
            FilterChip(selected = scopeType == "platform", onClick = { scopeType = "platform" }, label = { Text("Platform", style = MaterialTheme.typography.labelSmall) })
        }
        ModePicker(replyMode) { replyMode = it }
        Row(Modifier.fillMaxWidth()) {
            Switch(checked = enabled, onCheckedChange = { enabled = it })
            Text("Enabled", color = Soft, style = MaterialTheme.typography.labelSmall)
        }
        Button(onClick = {
            if (scopeId.isNotBlank()) {
                vm.createAutomationRule(scopeType, scopeId, replyMode, enabled)
                scopeId = ""
            }
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Create rule") }
        if (rules.isEmpty()) EmptyState("No automation rules yet")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rules) { rule ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${rule.scopeType}: ${rule.scopeId}", fontWeight = FontWeight.Bold)
                            Text("Mode: ${modeLabel(rule.replyMode)} · ${if (rule.enabled) "ON" else "OFF"}", color = Soft, style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = { vm.deleteAutomationRule(rule.id) }) { Icon(Icons.Default.Delete, "Delete rule", tint = Red) }
                    }
                }
            }
        }
    }
}

@Composable private fun ModePicker(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        MODE_ORDER.forEach { mode ->
            FilterChip(selected = selected == mode, onClick = { onSelect(mode) }, label = { Text(modeLabel(mode), style = MaterialTheme.typography.labelSmall) })
        }
    }
}

@Composable private fun CirclesPage(circles: List<CircleEntity>, members: List<CircleMemberEntity>, contacts: List<ContactEntity>, vm: KbotViewModel) {
    var name by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("automatic") }
    val memberIdsByCircle = members.groupBy({ it.circleId }, { it.contactId })
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Circles", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Group contacts under shared instructions and a reply mode. A contact's own non-Automatic mode wins over its circle.", color = Soft)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Circle name") }, singleLine = true)
        OutlinedTextField(instructions, { instructions = it }, Modifier.fillMaxWidth(), label = { Text("Instructions for Kbot in this circle") }, maxLines = 2)
        ModePicker(mode) { mode = it }
        Button(onClick = { vm.createCircle(name, instructions, mode); name = ""; instructions = "" }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Create circle") }
        if (circles.isEmpty()) EmptyState("No circles yet")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(circles) { circle ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(circle.name, fontWeight = FontWeight.Bold)
                                Text(modeLabel(circle.replyMode), color = Red, style = MaterialTheme.typography.labelSmall)
                                if (circle.instructions.isNotBlank()) Text(circle.instructions, color = Soft, style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { vm.deleteCircle(circle) }) { Icon(Icons.Default.Delete, "Delete circle", tint = Red) }
                        }
                        Text("Members (tap to toggle):", color = Soft, style = MaterialTheme.typography.labelSmall)
                        if (contacts.isEmpty()) Text("No contacts captured yet — members appear after a supported notification.", color = Soft, style = MaterialTheme.typography.bodySmall)
                        else contacts.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { contact ->
                                    val isMember = memberIdsByCircle[circle.id]?.contains(contact.id) == true
                                    FilterChip(selected = isMember, onClick = { vm.toggleCircleMember(circle.id, contact.id, isMember) }, label = { Text(contact.displayName, style = MaterialTheme.typography.labelSmall, maxLines = 1) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun GroupsPage(groups: List<GroupChatEntity>, vm: KbotViewModel) {
    var name by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("WHATSAPP") }
    var mode by remember { mutableStateOf("mention_only") }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Groups", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Per-group policy, matched by platform + group name from notifications. Tap a group's mode to cycle it; disable a group to silence it.", color = Soft)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Group name (as shown in notifications)") }, singleLine = true)
        OutlinedTextField(platform, { platform = it }, Modifier.fillMaxWidth(), label = { Text("Platform") }, singleLine = true)
        ModePicker(mode) { mode = it }
        Button(onClick = { vm.createGroup(name, platform, mode); name = "" }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Add group") }
        if (groups.isEmpty()) EmptyState("No group policies yet")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(groups) { group ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(group.displayName, fontWeight = FontWeight.Bold)
                            Text(group.platform, color = Soft, style = MaterialTheme.typography.labelSmall)
                            TextButton(onClick = { vm.cycleGroupMode(group) }, contentPadding = PaddingValues(0.dp)) { Text("Mode: ${modeLabel(group.replyMode)}", color = Red, style = MaterialTheme.typography.labelSmall) }
                        }
                        Switch(checked = group.enabled, onCheckedChange = { vm.setGroupEnabled(group, it) })
                        IconButton(onClick = { vm.deleteGroup(group) }) { Icon(Icons.Default.Delete, "Delete group", tint = Red) }
                    }
                }
            }
        }
    }
}

@Composable private fun ProcessingRecordsPage(records: List<MessageProcessingRecordEntity>, vm: KbotViewModel) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Processing Logs", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("AI provider errors, rate limits, and processing decisions.", color = Soft, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.clearProcessingRecords() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3A2020))) {
                Text("Clear all logs", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFB4AB))
            }
            Spacer(Modifier.weight(1f))
            Text("${records.size} records kept (auto-cleaned at 1000)", color = Color(0xFF6B6B7A), style = MaterialTheme.typography.bodySmall)
        }
        if (records.isEmpty()) EmptyState("No logs yet")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(records) { record ->
                val isError = record.decision !in listOf("sent", "generated")
                Card(colors = CardDefaults.cardColors(containerColor = if (isError) Color(0xFF3A2020) else Panel), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(record.decision.toUpperCase(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (isError) Color(0xFFFFB4AB) else Red)
                            Text(record.detail, color = Soft, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                            Text(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(record.createdAt)), color = Color(0xFF6B6B7A), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun MemoryPage(memories: List<MemoryEntity>, vm: KbotViewModel) {
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) { Text("Memory", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Explicit owner-managed memory. Avoid passwords, OTPs and banking secrets.", color = Soft); Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Add a useful fact…") }); IconButton(onClick = { vm.addMemory(draft); draft = "" }, enabled = draft.isNotBlank()) { Icon(Icons.Default.Add, null, tint = Red) } }; LazyColumn { items(memories) { item -> Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Panel)) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Text(item.content, Modifier.weight(1f)); IconButton(onClick = { vm.deleteMemory(item.id) }) { Icon(Icons.Default.Delete, null, tint = Red) } } } } } }
}

@Composable private fun ApprovalsPage(items: List<ApprovalEntity>, vm: KbotViewModel) {
    Column(Modifier.fillMaxSize().padding(16.dp)) { Text("Approval center", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Only review items that genuinely require owner approval.", color = Soft); if (items.isEmpty()) EmptyState("Nothing waiting for approval") else LazyColumn { items(items) { item -> Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = Panel)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(item.reason, color = Red, style = MaterialTheme.typography.labelSmall); Text(item.incomingText); Text(item.suggestedReply, color = Soft); Row { TextButton(onClick = { vm.decideApproval(item, false) }) { Text("Reject") }; Spacer(Modifier.weight(1f)); Button(onClick = { vm.decideApproval(item, true) }, colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Approve") } } } } } } }
}

@Composable private fun SettingsPage(vm: KbotViewModel, profile: OwnerProfileEntity?, processingCount: Int, navigate: (Page) -> Unit) {
    val url by vm.baseUrl.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val key by vm.apiKey.collectAsStateWithLifecycle()
    val autoReply by vm.autoReply.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var urlText by remember(url) { mutableStateOf(url) }
    var modelText by remember(model) { mutableStateOf(model) }
    var keyText by remember(key) { mutableStateOf(key) }
    var fullName by remember(profile) { mutableStateOf(profile?.fullName ?: "") }
    var preferredName by remember(profile) { mutableStateOf(profile?.preferredName ?: "") }
    var occupation by remember(profile) { mutableStateOf(profile?.occupation ?: "") }
    var business by remember(profile) { mutableStateOf(profile?.businessDescription ?: "") }
    var services by remember(profile) { mutableStateOf(profile?.servicesAndPrices ?: "") }
    var availability by remember(profile) { mutableStateOf(profile?.availability ?: "") }
    var language by remember(profile) { mutableStateOf(profile?.preferredLanguage ?: "") }
    var tone by remember(profile) { mutableStateOf(profile?.preferredTone ?: "") }
    var instructions by remember(profile) { mutableStateOf(profile?.instructions ?: "") }
    var boundaries by remember(profile) { mutableStateOf(profile?.boundaries ?: "") }
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Delete all Kbot data?") },
            text = { Text("This permanently deletes conversations, messages, contacts, memories, approvals, circles, groups and the saved provider credentials from this device. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { vm.clearAllData(); confirmClear = false }) { Text("Delete everything", color = Red) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("AI provider", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Any compatible chat-completions endpoint. Credentials are encrypted on-device.", color = Soft) }
        item { OutlinedTextField(urlText, { urlText = it }, Modifier.fillMaxWidth(), label = { Text("Base URL") }, singleLine = true) }
        item { OutlinedTextField(modelText, { modelText = it }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true) }
        item { OutlinedTextField(keyText, { keyText = it }, Modifier.fillMaxWidth(), label = { Text("API key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true) }
        item { Button(onClick = { vm.updateProvider(urlText, modelText, keyText); vm.saveProvider() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Save provider") } }
        item {
            OutlinedButton(onClick = { vm.updateProvider(urlText, modelText, keyText); vm.saveProvider(); vm.fetchModels() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Loading models…" else "Save & load available models")
            }
        }
        if (models.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Available models (tap to use):", color = Soft, style = MaterialTheme.typography.labelSmall)
                models.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { m -> FilterChip(selected = modelText == m, onClick = { modelText = m }, label = { Text(m, style = MaterialTheme.typography.labelSmall, maxLines = 1) }) }
                    }
                }
            }
        }
        item { Text("Examples: https://api.openai.com/v1, https://api.deepseek.com/v1, or your chosen OpenAI-compatible endpoint. Check the provider's current API documentation for its exact base URL and model name.", color = Soft, style = MaterialTheme.typography.bodySmall) }
        item {
            HorizontalDivider(color = Color.DarkGray)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Automatic replies", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("When ON, Kbot sends AI replies through a source app's notification reply action whenever policy allows, a provider is configured, and Kbot is not paused. When OFF it only stores and decides.", color = Soft, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = autoReply, onCheckedChange = { vm.setAutoReply(it) })
            }
        }
        item {
            Text("Owner profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Facts Kbot may use about you. Keep secrets out of this profile.", color = Soft, style = MaterialTheme.typography.bodySmall)
        }
        item { OutlinedTextField(fullName, { fullName = it }, Modifier.fillMaxWidth(), label = { Text("Full name") }, singleLine = true) }
        item { OutlinedTextField(preferredName, { preferredName = it }, Modifier.fillMaxWidth(), label = { Text("Preferred name (used for mention detection)") }, singleLine = true) }
        item { OutlinedTextField(occupation, { occupation = it }, Modifier.fillMaxWidth(), label = { Text("Occupation") }, singleLine = true) }
        item { OutlinedTextField(business, { business = it }, Modifier.fillMaxWidth(), label = { Text("Business / services description") }, maxLines = 2) }
        item { OutlinedTextField(services, { services = it }, Modifier.fillMaxWidth(), label = { Text("Services and prices") }, maxLines = 2) }
        item { OutlinedTextField(availability, { availability = it }, Modifier.fillMaxWidth(), label = { Text("Availability") }, singleLine = true) }
        item { OutlinedTextField(language, { language = it }, Modifier.fillMaxWidth(), label = { Text("Preferred language") }, singleLine = true) }
        item { OutlinedTextField(tone, { tone = it }, Modifier.fillMaxWidth(), label = { Text("Preferred tone") }, singleLine = true) }
        item { OutlinedTextField(instructions, { instructions = it }, Modifier.fillMaxWidth(), label = { Text("General instructions for Kbot") }, maxLines = 2) }
        item { OutlinedTextField(boundaries, { boundaries = it }, Modifier.fillMaxWidth(), label = { Text("Boundaries (things Kbot must never commit to)") }, maxLines = 2) }
        item {
            Button(
                onClick = {
                    vm.saveOwnerProfile(
                        OwnerProfileEntity(1, fullName, preferredName, occupation, business, services, availability, language, tone, instructions, boundaries)
                    )
                },
                modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)
            ) { Text("Save owner profile") }
        }
        item { HorizontalDivider(color = Color.DarkGray); Text("Messaging access", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("Enable Kbot under Android Settings → Special app access → Notification access. Kbot only reads supported notification data and available reply actions. Each platform may expose different capabilities.", color = Soft); Text("Processed notifications so far: $processingCount", color = Soft, style = MaterialTheme.typography.bodySmall) }
        item { Button(onClick = { navigate(Page.Logs) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B1B20))) { Text("View processing logs (AI errors & rate limits)", style = MaterialTheme.typography.labelSmall) } }
        item { Text("Privacy notice: message content sent to an AI provider leaves the device and is handled under that provider's policies. Configure only a provider you trust.", color = Color(0xFFFFB4AB), style = MaterialTheme.typography.bodySmall) }
        item {
            HorizontalDivider(color = Color.DarkGray)
            Text("Your data", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Export everything Kbot stored locally (provider credentials are never included), or delete it all from this device.", color = Soft, style = MaterialTheme.typography.bodySmall)
        }
        item { OutlinedButton(onClick = { vm.exportData() }, modifier = Modifier.fillMaxWidth()) { Text("Export local data") } }
        item { OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete all local data…", color = Red) } }
    }
}

@Composable private fun ConversationDetailSheet(
    cwc: ConversationWithContact,
    takeovers: List<ManualTakeoverEntity>,
    circles: List<CircleEntity>,
    circleMembers: List<CircleMemberEntity>,
    groups: List<GroupChatEntity>,
    messages: List<MessageEntity>,
    vm: KbotViewModel,
    onDismiss: () -> Unit
) {
    val c = cwc.conversation
    val contact = cwc.contact
    val takeover = takeovers.firstOrNull { it.conversationId == c.id }
    val takeoverEnabled = takeover?.enabled == true
    val circle = if (contact != null) circleMembers.firstOrNull { it.contactId == contact.id }?.let { cm -> circles.firstOrNull { it.id == cm.circleId } } else null
    val group = groups.firstOrNull { it.platform == c.platform && it.displayName == c.displayName && c.isGroup }
    val memberIdsByCircle = circleMembers.groupBy({ it.circleId }, { it.contactId })
    var testMessage by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${c.platform}${if (c.isGroup) " · group" else ""}", color = Soft, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close", tint = Soft) }
        }
        HorizontalDivider()
        // Quick actions row
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { vm.ignoreContact(contact!!, !cwc.isIgnored) }, contentPadding = PaddingValues(0.dp)) {
                Text(if (cwc.isIgnored) "Unignore" else "Ignore", color = if (cwc.isIgnored) Color(0xFF7CE0A0) else Red, style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = { vm.cycleContactMode(contact!!) }, contentPadding = PaddingValues(0.dp)) {
                Text("Mode: ${modeLabel(cwc.replyMode)}", color = Red, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.weight(1f))
            Switch(checked = takeoverEnabled, onCheckedChange = { vm.setTakeover(c, it) })
            Text("Takeover", color = Soft, style = MaterialTheme.typography.labelSmall)
        }
        // Circle / Group membership
        if (circle != null) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1A2B1A)), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row { Icon(Icons.Default.Groups, "Circle", tint = Color(0xFF7CE0A0)); Spacer(Modifier.width(8.dp)); Text("Circle: ${circle.name}", color = Color(0xFF7CE0A0), fontWeight = FontWeight.Bold) }
                    Text("Mode: ${modeLabel(circle.replyMode)}", color = Soft, style = MaterialTheme.typography.labelSmall)
                    if (circle.instructions.isNotBlank()) Text(circle.instructions, color = Soft, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (group != null) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1A2B)), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row { Icon(Icons.Default.GroupWork, "Group", tint = Color(0xFF7CA0FF)); Spacer(Modifier.width(8.dp)); Text("Group: ${group.displayName}", color = Color(0xFF7CA0FF), fontWeight = FontWeight.Bold) }
                    Text("Mode: ${modeLabel(group.replyMode)} · ${if (group.enabled) "Enabled" else "Disabled"}", color = Soft, style = MaterialTheme.typography.labelSmall)
                    if (group.instructions.isNotBlank()) Text(group.instructions, color = Soft, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        // Message history
        HorizontalDivider()
        Text("Message history (latest 20)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (messages.isEmpty()) {
            Text("No messages yet", color = Soft)
        } else {
            LazyColumn(Modifier.height(200.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(messages.reversed().take(20)) { msg ->
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = if (msg.direction == "outgoing") Arrangement.End else Arrangement.Start) {
                        Surface(
                            color = if (msg.direction == "outgoing") Color(0xFF3B1B1B) else Panel,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(0.7f)
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(msg.body, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                                Text("${msg.direction} · ${java.text.SimpleDateFormat("MM/dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(msg.createdAt))}", color = Soft, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        // Test reply
        HorizontalDivider()
        Text("Test reply (fires pipeline)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Sends a fake incoming message through the full policy → AI → approval pipeline (no actual send).", color = Soft, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = testMessage, onValueChange = { testMessage = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Test message text") },
            singleLine = false,
            maxLines = 3
        )
        Row(Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (testMessage.isNotBlank() && !busy) {
                        busy = true
                        testResult = null
                        vm.testPipelineReply(c, contact, testMessage) {
                            testResult = it
                            busy = false
                        }
                    }
                },
                enabled = testMessage.isNotBlank() && !busy,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Red)
            ) { Text(if (busy) "Running…" else "Run test") }
            if (testResult != null) {
                Spacer(Modifier.width(8.dp))
                Text(testResult!!, color = if (testResult!!.startsWith("Error")) Red else Color(0xFF7CE0A0), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable private fun SimplePage(title: String, body: String) { Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text(body, color = Soft); EmptyState("Feature workspace") } }
@Composable private fun EmptyState(text: String) { Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { Text(text, color = Soft) } }
