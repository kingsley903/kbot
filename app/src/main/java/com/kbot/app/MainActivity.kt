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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kbot.app.ai.OpenAiCompatibleClient
import com.kbot.app.ai.ProviderConfigStore
import com.kbot.app.data.*
import com.kbot.app.domain.PromptBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val vm by viewModels<KbotViewModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KbotTheme { KbotApp(vm) } }
    }
}

class KbotViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = KbotDatabase.get(application).dao()
    private val secure = ProviderConfigStore(application)
    private val client = OpenAiCompatibleClient(secure)
    val conversations = dao.observeConversations()
    val contacts = dao.observeContacts()
    val memories = dao.observeMemories()
    val approvals = dao.observeApprovals()
    private val _baseUrl = MutableStateFlow(secure.baseUrl()); val baseUrl = _baseUrl.asStateFlow()
    private val _model = MutableStateFlow(secure.model()); val model = _model.asStateFlow()
    private val _apiKey = MutableStateFlow(secure.apiKey()); val apiKey = _apiKey.asStateFlow()
    private val _paused = MutableStateFlow(false); val paused = _paused.asStateFlow()
    private val _busy = MutableStateFlow(false); val busy = _busy.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null); val notice = _notice.asStateFlow()
    private val _chat = MutableStateFlow<List<Pair<String, String>>>(emptyList()); val chat = _chat.asStateFlow()

    fun updateProvider(url: String, modelName: String, key: String) {
        _baseUrl.value = url; _model.value = modelName; _apiKey.value = key
    }
    fun saveProvider() {
        runCatching { secure.save(_baseUrl.value, _model.value, _apiKey.value) }
            .onSuccess { _notice.value = "Provider settings saved securely on this device." }
            .onFailure { _notice.value = "Could not save provider settings: ${it.message}" }
    }
    fun pause() { _paused.value = !_paused.value; _notice.value = if (_paused.value) "Automation paused." else "Automation resumed." }
    fun addMemory(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch { dao.upsertMemory(MemoryEntity(UUID.randomUUID().toString(), "global", text.trim())); _notice.value = "Memory saved." }
    }
    fun deleteMemory(id: String) { viewModelScope.launch { dao.deleteMemory(id); _notice.value = "Memory deleted." } }
    fun ignoreContact(contact: ContactEntity, ignored: Boolean) { viewModelScope.launch { dao.setIgnored(contact.id, ignored) } }
    fun decideApproval(item: ApprovalEntity, approve: Boolean) {
        viewModelScope.launch { dao.updateApproval(item.id, if (approve) "approved" else "rejected"); _notice.value = if (approve) "Approval marked approved. Sending still requires a supported live reply action." else "Suggestion rejected." }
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
                val history = _chat.value.dropLast(1).takeLast(12).map { com.kbot.app.ai.ChatMessage(if (it.first == "Kbot") "assistant" else "user", it.second) } + com.kbot.app.ai.ChatMessage("user", text)
                val prompt = PromptBuilder.build("the account owner", "", "", emptyList())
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
    Home("Home", Icons.Default.Home), Chats("Chats", Icons.Default.Chat), Contacts("Contacts", Icons.Default.People), Circles("Circles", Icons.Default.Groups), Settings("Settings", Icons.Default.Settings),
    Groups("Groups", Icons.Default.GroupWork), Memory("Memory", Icons.Default.Psychology), Approvals("Approvals", Icons.Default.Rule)
}

@Composable fun KbotApp(vm: KbotViewModel) {
    var page by remember { mutableStateOf(Page.Home) }
    val conversations by vm.conversations.collectAsStateWithLifecycle(emptyList())
    val contacts by vm.contacts.collectAsStateWithLifecycle(emptyList())
    val memories by vm.memories.collectAsStateWithLifecycle(emptyList())
    val approvals by vm.approvals.collectAsStateWithLifecycle(emptyList())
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
                Page.Chats -> ChatPage(conversations, vm, busy)
                Page.Contacts -> ContactsPage(contacts, vm)
                Page.Circles -> SimplePage("Circles", "Create circles to apply shared instructions and reply modes. Circle editor is the next implementation milestone.")
                Page.Settings -> SettingsPage(vm)
                Page.Groups -> SimplePage("Groups", "Group policies: Automatic, Mention Only, Ask Me First, and Ignore. Group capability depends on the source notification.")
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

@Composable private fun ChatPage(conversations: List<ConversationEntity>, vm: KbotViewModel, busy: Boolean) {
    var draft by remember { mutableStateOf("") }
    val messages by vm.chat.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("AI playground", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Test your configured model here. This is not connected to an external messaging account.", color = Soft, style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { (speaker, body) -> Surface(color = if (speaker == "You") Color(0xFF3B1B1B) else Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { Text(speaker, color = Red, style = MaterialTheme.typography.labelSmall); Text(body, color = Color.White) } } }
            if (messages.isEmpty()) item { Text("No test messages yet. Configure an AI provider in Settings and send a message.", color = Soft) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Message Kbot…") }, maxLines = 3); Spacer(Modifier.width(8.dp)); IconButton(onClick = { vm.sendTestMessage(draft); draft = "" }, enabled = draft.isNotBlank() && !busy) { Icon(Icons.Default.Send, "Send", tint = Red) } }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Red)
        if (conversations.isEmpty()) Text("Conversation history will appear here when platform events are integrated.", color = Soft, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable private fun ContactsPage(contacts: List<ContactEntity>, vm: KbotViewModel) {
    Column(Modifier.fillMaxSize().padding(16.dp)) { Text("Contacts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Contacts are created from supported incoming notifications.", color = Soft); if (contacts.isEmpty()) EmptyState("No contacts captured yet") else LazyColumn { items(contacts) { contact -> Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(contact.displayName); Text(contact.platform, color = Soft, style = MaterialTheme.typography.labelSmall) }; Switch(checked = contact.ignored, onCheckedChange = { vm.ignoreContact(contact, it) }) } } } }
}

@Composable private fun MemoryPage(memories: List<MemoryEntity>, vm: KbotViewModel) {
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) { Text("Memory", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Explicit owner-managed memory. Avoid passwords, OTPs and banking secrets.", color = Soft); Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Add a useful fact…") }); IconButton(onClick = { vm.addMemory(draft); draft = "" }, enabled = draft.isNotBlank()) { Icon(Icons.Default.Add, null, tint = Red) } }; LazyColumn { items(memories) { item -> Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Panel)) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Text(item.content, Modifier.weight(1f)); IconButton(onClick = { vm.deleteMemory(item.id) }) { Icon(Icons.Default.Delete, null, tint = Red) } } } } } }
}

@Composable private fun ApprovalsPage(items: List<ApprovalEntity>, vm: KbotViewModel) {
    Column(Modifier.fillMaxSize().padding(16.dp)) { Text("Approval center", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Only review items that genuinely require owner approval.", color = Soft); if (items.isEmpty()) EmptyState("Nothing waiting for approval") else LazyColumn { items(items) { item -> Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = Panel)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(item.reason, color = Red, style = MaterialTheme.typography.labelSmall); Text(item.incomingText); Text(item.suggestedReply, color = Soft); Row { TextButton(onClick = { vm.decideApproval(item, false) }) { Text("Reject") }; Spacer(Modifier.weight(1f)); Button(onClick = { vm.decideApproval(item, true) }, colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Approve") } } } } } } }
}

@Composable private fun SettingsPage(vm: KbotViewModel) {
    val url by vm.baseUrl.collectAsStateWithLifecycle(); val model by vm.model.collectAsStateWithLifecycle(); val key by vm.apiKey.collectAsStateWithLifecycle()
    var urlText by remember(url) { mutableStateOf(url) }; var modelText by remember(model) { mutableStateOf(model) }; var keyText by remember(key) { mutableStateOf(key) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("AI provider", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("Any compatible chat-completions endpoint. Credentials are encrypted on-device.", color = Soft) }
        item { OutlinedTextField(urlText, { urlText = it }, Modifier.fillMaxWidth(), label = { Text("Base URL") }, singleLine = true) }
        item { OutlinedTextField(modelText, { modelText = it }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true) }
        item { OutlinedTextField(keyText, { keyText = it }, Modifier.fillMaxWidth(), label = { Text("API key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true) }
        item { Button(onClick = { vm.updateProvider(urlText, modelText, keyText); vm.saveProvider() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Save provider") } }
        item { Text("Examples: https://api.openai.com/v1, https://api.deepseek.com/v1, or your chosen OpenAI-compatible endpoint. Check the provider's current API documentation for its exact base URL and model name.", color = Soft, style = MaterialTheme.typography.bodySmall) }
        item { Divider(color = Color.DarkGray); Text("Messaging access", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("Enable Kbot under Android Settings → Special app access → Notification access. Kbot only reads supported notification data and available reply actions. Each platform may expose different capabilities.", color = Soft) }
        item { Text("Privacy notice: message content sent to an AI provider leaves the device and is handled under that provider's policies. Configure only a provider you trust.", color = Color(0xFFFFB4AB), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable private fun SimplePage(title: String, body: String) { Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text(body, color = Soft); EmptyState("Feature workspace") } }
@Composable private fun EmptyState(text: String) { Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { Text(text, color = Soft) } }
