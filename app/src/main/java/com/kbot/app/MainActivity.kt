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
    val contacts = dao.observeContacts()
    val memories = dao.observeMemories()
    val approvals = dao.observeApprovals()
    val circles = dao.observeCircles()
    val circleMembers = dao.observeCircleMembers()
    val groups = dao.observeGroups()
    val takeovers = dao.observeTakeovers()
    val ownerProfile = dao.observeOwnerProfile()
    val processingCount = dao.observeProcessingCount()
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
                val history = _chat.value.dropLast(1).takeLast(12).map { ChatMessage(if (it.first == "Kbot") "assistant" else "user", it.second) } + ChatMessage("user", text)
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
    Home("Home", Icons.Default.Home), Chats("Chats", Icons.AutoMirrored.Filled.Chat), Contacts("Contacts", Icons.Default.People), Circles("Circles", Icons.Default.Groups), Settings("Settings", Icons.Default.Settings),
    Groups("Groups", Icons.Default.GroupWork), Memory("Memory", Icons.Default.Psychology), Approvals("Approvals", Icons.AutoMirrored.Filled.Rule)
}

@Composable fun KbotApp(vm: KbotViewModel) {
    var page by remember { mutableStateOf(Page.Home) }
    val conversations by vm.conversations.collectAsStateWithLifecycle(emptyList())
    val contacts by vm.contacts.collectAsStateWithLifecycle(emptyList())
    val memories by vm.memories.collectAsStateWithLifecycle(emptyList())
    val approvals by vm.approvals.collectAsStateWithLifecycle(emptyList())
    val circles by vm.circles.collectAsStateWithLifecycle(emptyList())
    val circleMembers by vm.circleMembers.collectAsStateWithLifecycle(emptyList())
    val groups by vm.groups.collectAsStateWithLifecycle(emptyList())
    val takeovers by vm.takeovers.collectAsStateWithLifecycle(emptyList())
    val ownerProfile by vm.ownerProfile.collectAsStateWithLifecycle(null)
    val processingCount by vm.processingCount.collectAsStateWithLifecycle(0)
    val paused by vm.paused.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    Scaffold(containerColor = Ink, bottomBar = {
        NavigationBar(containerColor = Color(0xFF111115)) {
            listOf(Page.Home, Page.Chats, Page.Contacts, Page.Circles, Page.Settings).forEach { item ->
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
                Page.Home -> HomePage(conversations.size, contacts.size, approvals.size, memories.size, paused, { vm.pause() }, { page = it })
                Page.Chats -> ChatPage(conversations, takeovers, vm, busy)
                Page.Contacts -> ContactsPage(contacts, vm)
                Page.Circles -> CirclesPage(circles, circleMembers, contacts, vm)
                Page.Settings -> SettingsPage(vm, ownerProfile, processingCount)
                Page.Groups -> GroupsPage(groups, vm)
                Page.Memory -> MemoryPage(memories, vm)
                Page.Approvals -> ApprovalsPage(approvals, vm)
            }
        }
    }
}

@Composable private fun HomePage(chats: Int, contacts: Int, approvals: Int, memories: Int, paused: Boolean, onPause: () -> Unit, navigate: (Page) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Your command overview", color = Soft) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatCard("CONVERSATIONS", chats.toString(), Modifier.weight(1f)); StatCard("CONTACTS", contacts.toString(), Modifier.weight(1f)) } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatCard("APPROVALS", approvals.toString(), Modifier.weight(1f)); StatCard("MEMORIES", memories.toString(), Modifier.weight(1f)) } }
        item { Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("AUTOMATION CONTROL", color = Soft, style = MaterialTheme.typography.labelSmall); Text(if (paused) "Kbot is paused" else "Kbot is ready", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Pause disables automated processing. No messages are sent from this dashboard.", color = Soft); Button(onClick = onPause, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text(if (paused) "Resume Kbot" else "Emergency pause") } } } }
        item { Text("WORKSPACES", color = Soft, style = MaterialTheme.typography.labelSmall) }
        items(listOf(Page.Groups, Page.Memory, Page.Approvals)) { item -> Card(Modifier.fillMaxWidth().clickable { navigate(item) }, colors = CardDefaults.cardColors(containerColor = Panel)) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(item.icon, null, tint = Red); Spacer(Modifier.width(12.dp)); Text(item.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Icon(Icons.Default.ChevronRight, null, tint = Soft) } } }
        item { Text("Messaging integrations require explicit notification access. Availability of message content and reply actions varies by app and notification.", color = Soft, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 12.dp)) }
    }
}

@Composable private fun StatCard(label: String, value: String, modifier: Modifier) { Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) { Column(Modifier.padding(14.dp)) { Text(label, color = Soft, style = MaterialTheme.typography.labelSmall); Text(value, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) } } }

@Composable private fun ChatPage(conversations: List<ConversationEntity>, takeovers: List<ManualTakeoverEntity>, vm: KbotViewModel, busy: Boolean) {
    var draft by remember { mutableStateOf("") }
    val messages by vm.chat.collectAsStateWithLifecycle()
    val takeoverById = takeovers.associateBy { it.conversationId }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("AI playground", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Test your configured model here. This is not connected to an external messaging account.", color = Soft, style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { (speaker, body) -> Surface(color = if (speaker == "You") Color(0xFF3B1B1B) else Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { Text(speaker, color = Red, style = MaterialTheme.typography.labelSmall); Text(body, color = Color.White) } } }
            if (messages.isEmpty()) item { Text("No test messages yet. Configure an AI provider in Settings and send a message.", color = Soft) }
            item { Spacer(Modifier.height(8.dp)); Text("Captured conversations", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("Manual takeover stops Kbot replying in that conversation until you turn it off.", color = Soft, style = MaterialTheme.typography.bodySmall) }
            if (conversations.isEmpty()) item { Text("No conversations captured yet.", color = Soft) }
            items(conversations) { conversation ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(conversation.displayName, fontWeight = FontWeight.SemiBold)
                        Text("${conversation.platform}${if (conversation.isGroup) " · group" else ""}", color = Soft, style = MaterialTheme.typography.labelSmall)
                    }
                    Text("Takeover", color = Soft, style = MaterialTheme.typography.labelSmall)
                    Switch(checked = takeoverById[conversation.id]?.enabled == true, onCheckedChange = { vm.setTakeover(conversation, it) })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Message Kbot…") }, maxLines = 3); Spacer(Modifier.width(8.dp)); IconButton(onClick = { vm.sendTestMessage(draft); draft = "" }, enabled = draft.isNotBlank() && !busy) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Red) } }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Red)
    }
}

@Composable private fun ContactsPage(contacts: List<ContactEntity>, vm: KbotViewModel) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Contacts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Contacts are created from supported incoming notifications. Tap the mode to cycle it; the switch ignores the contact.", color = Soft)
        if (contacts.isEmpty()) EmptyState("No contacts captured yet")
        else LazyColumn {
            items(contacts) { contact ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(contact.displayName)
                        Text(contact.platform, color = Soft, style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = { vm.cycleContactMode(contact) }, contentPadding = PaddingValues(0.dp)) { Text("Mode: ${modeLabel(contact.replyMode)}", color = Red, style = MaterialTheme.typography.labelSmall) }
                    }
                    Switch(checked = contact.ignored, onCheckedChange = { vm.ignoreContact(contact, it) })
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

@Composable private fun MemoryPage(memories: List<MemoryEntity>, vm: KbotViewModel) {
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) { Text("Memory", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Explicit owner-managed memory. Avoid passwords, OTPs and banking secrets.", color = Soft); Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Add a useful fact…") }); IconButton(onClick = { vm.addMemory(draft); draft = "" }, enabled = draft.isNotBlank()) { Icon(Icons.Default.Add, null, tint = Red) } }; LazyColumn { items(memories) { item -> Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Panel)) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Text(item.content, Modifier.weight(1f)); IconButton(onClick = { vm.deleteMemory(item.id) }) { Icon(Icons.Default.Delete, null, tint = Red) } } } } } }
}

@Composable private fun ApprovalsPage(items: List<ApprovalEntity>, vm: KbotViewModel) {
    Column(Modifier.fillMaxSize().padding(16.dp)) { Text("Approval center", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Only review items that genuinely require owner approval.", color = Soft); if (items.isEmpty()) EmptyState("Nothing waiting for approval") else LazyColumn { items(items) { item -> Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = Panel)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(item.reason, color = Red, style = MaterialTheme.typography.labelSmall); Text(item.incomingText); Text(item.suggestedReply, color = Soft); Row { TextButton(onClick = { vm.decideApproval(item, false) }) { Text("Reject") }; Spacer(Modifier.weight(1f)); Button(onClick = { vm.decideApproval(item, true) }, colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Approve") } } } } } } }
}

@Composable private fun SettingsPage(vm: KbotViewModel, profile: OwnerProfileEntity?, processingCount: Int) {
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

@Composable private fun SimplePage(title: String, body: String) { Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text(body, color = Soft); EmptyState("Feature workspace") } }
@Composable private fun EmptyState(text: String) { Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { Text(text, color = Soft) } }
