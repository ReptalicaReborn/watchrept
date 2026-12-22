package com.dihcord.app.screens

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.withLink
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.*
import coil.ImageLoader
import coil.imageLoader
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.dihcord.app.Perf
import com.dihcord.app.api.*
import com.dihcord.app.discordApp
import com.dihcord.app.SetupPreferences
import com.dihcord.app.R
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshots.SnapshotStateMap
import java.io.File

/** How many older pages a jump to a message (pins, search, saved) may load to find it. */
private const val MAX_JUMP_PAGES = 10

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    channelId: String,
    channelName: String,
    guildId: String? = null,
    /** A message to scroll to and highlight on open, or [JUMP_TO_FIRST_MENTION]. */
    jumpTo: String? = null,
    currentUserId: String = "",
    onNavigateToProfile: ((userId: String, user: DiscordUser?) -> Unit)? = null,
    onNavigateToThread: ((threadId: String, threadName: String) -> Unit)? = null,
    onOpenThreads: (() -> Unit)? = null,
    /** Opens the voice call screen of this DM/group. */
    onCall: (() -> Unit)? = null,
    onOpenPins: (() -> Unit)? = null,
    onOpenSearch: (() -> Unit)? = null,
    onOpenMembers: (() -> Unit)? = null,
    onForward: ((DiscordMessage) -> Unit)? = null,
    onCreatePoll: (() -> Unit)? = null,
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val repo = context.discordApp.repository
    val listState = rememberScalingLazyListState()
    val scope = rememberCoroutineScope()
    val imageLoader = context.imageLoader

    if (repo == null) return
    // Observe only this channel: the shared maps change on every message/typing event account-wide.
    // distinctBy: a duplicated id would crash the keyed list ("Key was already used").
    val messages by remember(channelId) {
        repo.messages.map { it[channelId].orEmpty() }.distinctUntilChanged().map { l -> l.distinctBy { it.id } }
    }.collectAsState(initial = repo.messages.value[channelId].orEmpty().distinctBy { it.id })
    val typingUsers by remember(channelId) {
        repo.typing.map { it[channelId].orEmpty() }.distinctUntilChanged()
    }.collectAsState(initial = repo.typing.value[channelId].orEmpty())
    var loading by remember { mutableStateOf(true) }
    var sendError by remember { mutableStateOf("") }
    var showPicker by remember { mutableStateOf(false) }
    var showGifPicker by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) } // 0 = emoji, 1 = stickers
    var inputText by remember { mutableStateOf("") }
    var pendingText by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<DiscordMessage?>(null) }
    var imageDraft by remember { mutableStateOf<ImageDraft?>(null) }
    var replyPing by remember { mutableStateOf(true) }
    var selectedMsg by remember { mutableStateOf<DiscordMessage?>(null) }
    var threadSourceMsg by remember { mutableStateOf<DiscordMessage?>(null) }
    var threadNameDraft by remember { mutableStateOf("") }
    var creatingThread by remember { mutableStateOf(false) }
    var threadError by remember { mutableStateOf("") }
    var highlightedId by remember(channelId) { mutableStateOf<String?>(null) }
    var pickedMentions by remember(channelId) { mutableStateOf(mapOf<String, String>()) }
    var mentionSuggestions by remember(channelId) { mutableStateOf<List<MentionCandidate>>(emptyList()) }
    var reactingToMsg by remember { mutableStateOf<DiscordMessage?>(null) }
    // Slash commands: the list (loaded when "/" is typed) and the one being filled in.
    var commands by remember(channelId) { mutableStateOf<List<ApplicationCommand>?>(null) }
    var commandForm by remember { mutableStateOf<ApplicationCommand?>(null) }
    var commandRunning by remember { mutableStateOf(false) }
    var commandError by remember { mutableStateOf<Throwable?>(null) }
    // A bot dropdown being picked from, and its message.
    var selectFor by remember { mutableStateOf<Pair<DiscordMessage, MessageComponent.Select>?>(null) }
    var componentSending by remember { mutableStateOf(false) }
    val translations = remember(channelId) { mutableStateMapOf<String, String>() }
    var showMore by remember { mutableStateOf(false) }
    val online by repo.online.collectAsState()
    val fromCache by repo.fromCache.collectAsState()
    val relationships by repo.relationships.collectAsState()
    val quickRepliesOn = remember { com.dihcord.app.FeaturePreferences.quickRepliesOn(context) }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val offlineShown = !online && (channelId in fromCache || messages.isNotEmpty())
    /** Rows above the first message: the title, the offline note, a draft waiting to send. */
    fun headerRows() = 1 + (if (offlineShown) 1 else 0) + (if (pendingText.isNotBlank()) 1 else 0)
    val roleColorCache = remember { mutableStateMapOf<String, GuildRole?>() }
    val roleIconCache = remember { mutableStateMapOf<String, GuildRole?>() }
    val guildMemberCache = remember { mutableStateMapOf<String, GuildMember?>() }
    // Server nicknames ("guildId:userId" -> nick); in a server they replace the account's display name.
    val nicks by repo.nicks.collectAsState()
    fun nameOf(user: DiscordUser): String = guildId?.let { nicks["$it:${user.id}"] } ?: user.displayName
    val roleNames = remember(guildId, loading) { mutableStateMapOf<String, String>() }
    // Same map instance until a name actually changes: it is a remember key for every bubble's parsed markdown.
    val publishedChannelNames by repo.channelNames.collectAsState()
    var channelNames by remember { mutableStateOf(repo.getChannelNames()) }
    LaunchedEffect(publishedChannelNames, messages.size, loading) {
        val fresh = repo.getChannelNames()
        if (fresh != channelNames) channelNames = fresh
    }

    LaunchedEffect(guildId, loading) {
        if (!loading && guildId != null && repo != null) {
            val roles = repo.getGuildRoles(guildId)
            roles.forEach { roleNames[it.id] = it.name }
        }
    }

    // Runs again when the connection comes back: whoever couldn't be looked up while offline is then asked for.
    LaunchedEffect(messages, guildId, loading, online) {
        if (!loading && guildId != null) {
            // Everyone in view (authors, people mentioned or replied to) in one gateway request; the lookups
            // below then find them already there, and only fetch one by one whoever is still missing.
            repo.loadMembers(guildId, messages.flatMapTo(HashSet()) { m ->
                m.mentionedUsers.map { it.id } + listOfNotNull(m.referencedMessage?.author?.id, m.interactionUser?.id) + m.author.id
            })
            messages
                .map { it.author.id }
                .distinct()
                .filterNot { roleColorCache.containsKey(it) }
                .forEach { userId ->
                    val member = repo.getGuildMember(guildId, userId)
                    // No answer yet (offline, or Discord asked us to slow down): leave them for the next run
                    // instead of recording "no colour" and never asking again.
                    if (member == null && !repo.memberSettled(guildId, userId)) return@forEach
                    roleColorCache[userId] = repo.getTopRoleForUser(guildId, userId)
                    roleIconCache[userId] = repo.getRoleWithIconForUser(guildId, userId)
                }
            messages
                .map { it.author.id }
                .distinct()
                .filterNot { guildMemberCache.containsKey("$guildId:$it") }
                .filter { repo.memberSettled(guildId, it) }
                .forEach { userId ->
                    guildMemberCache["$guildId:$userId"] = repo.getGuildMember(guildId, userId)
                }
        }
    }
    val currentUser by repo.currentUser.collectAsState()
    val myId = currentUser?.id ?: currentUserId
    val hasNitro = currentUser?.hasNitro ?: false
    val sendAnimatedAsGif = SetupPreferences.getSendAnimatedAsGif(context)
    val spoilerRevealOnTap = remember { SetupPreferences.getSpoilerRevealOnTap(context) }
    val compactMode = remember { SetupPreferences.getCompactMode(context) }
    val slowModeSecs = remember(channelId) { repo.getSlowModeSeconds(channelId) }
    var slowRemaining by remember { mutableStateOf(0) }

    LaunchedEffect(slowModeSecs) {
        if (slowModeSecs > 0) {
            while (true) {
                slowRemaining = repo.slowModeRemainingSeconds(channelId)
                if (slowRemaining <= 0) break
                delay(1_000)
            }
        }
    }

    // Optimistic until the permission check (which may need a couple of requests) finishes.
    var abilities by remember(channelId) { mutableStateOf(ChannelAbilities.ALL) }
    LaunchedEffect(channelId) { abilities = repo.channelAbilities(channelId) }
    val canSend = abilities.canSend


    LaunchedEffect(channelId) {
        com.dihcord.app.Notifier.clear(context, channelId)
        repo?.selectChannel(channelId, guildId)
        scope.launch {
            repo.loadMessages(channelId)
            loading = false
        }
    }

    // Set by "Mark unread": from then on this visit no longer counts as having read the chat.
    var keepUnread by remember(channelId) { mutableStateOf(false) }
    val initialLastRead = remember(channelId) { repo.readState.value[channelId]?.lastMessageId }
    // Where "New" goes: the first message from someone else after where the user stopped reading.
    val firstUnreadId = remember(initialLastRead, messages, myId) {
        initialLastRead?.let { read -> messages.firstOrNull { compareSnowflakes(it.id, read) > 0 && it.author.id != myId }?.id }
    }
    val scrolledToUnread = remember { mutableStateOf(false) }

    LaunchedEffect(channelId, loading, messages.size, pendingText) {
        if (!loading && !scrolledToUnread.value && messages.isNotEmpty()) {
            scrolledToUnread.value = true
            val headerOffset = headerRows()
            if (initialLastRead != null) {
                val lastReadIdx = messages.indexOfLast { compareSnowflakes(it.id, initialLastRead) <= 0 }
                when {
                    lastReadIdx >= 0 && lastReadIdx + 1 < messages.size -> {
                        listState.scrollToItem(headerOffset + lastReadIdx + 1)
                    }

                    lastReadIdx >= 0 -> {
                        listState.scrollToItem(headerOffset + lastReadIdx)
                    }

                    else -> {
                        listState.scrollToItem(headerOffset)
                    }
                }
            } else {
                listState.scrollToItem(headerOffset)
            }
        }
    }

    // Opened from a mention: once the first scroll is done, bring the mentioned message into view, loading older
    // pages if it's further back (a few pages at most).
    var jumped by remember(channelId) { mutableStateOf(jumpTo == null) }
    var jumpTarget by remember(channelId) { mutableStateOf<String?>(null) }
    LaunchedEffect(channelId, scrolledToUnread.value, loading) {
        if (jumped || loading || !scrolledToUnread.value) return@LaunchedEffect
        jumped = true
        val roles = guildId?.let { repo.getMyRoles(it) }.orEmpty()
        // Read the repository directly: the collected list only catches up on the next frame.
        fun held() = repo.messages.value[channelId].orEmpty()
        fun target(): String? = if (jumpTo == JUMP_TO_FIRST_MENTION) {
            val me = repo.currentUser.value?.id ?: currentUserId
            held().firstOrNull { m ->
                (initialLastRead == null || compareSnowflakes(m.id, initialLastRead) > 0) &&
                        me.isNotBlank() && m.author.id != me && m.pingFor(me, roles)
            }?.id
        } else jumpTo?.takeIf { id -> held().any { it.id == id } }

        var found = target()
        var pages = 0
        val wanted = jumpTo?.takeIf { it != JUMP_TO_FIRST_MENTION }
        while (found == null && wanted != null && pages < MAX_JUMP_PAGES && repo.hasMoreHistory(channelId)) {
            val oldest = held().firstOrNull()?.id ?: break
            if (compareSnowflakes(oldest, wanted) <= 0) break // already past it: the message is gone
            if (repo.loadOlderMessages(channelId) <= 0) break
            pages++
            found = target()
        }
        if (found == null && wanted != null) {
            // Pins, search and saved messages show the text already; say why the chat didn't move.
            android.widget.Toast.makeText(context, "That message is too far back, or was deleted", android.widget.Toast.LENGTH_SHORT).show()
        }
        jumpTarget = found
    }

    val history = rememberHistoryPaging(
        repo = repo,
        channelId = channelId,
        listState = listState,
        headerCount = { headerRows() },
        messages = { messages },
        ready = { !loading && scrolledToUnread.value },
    )

    LaunchedEffect(scrolledToUnread.value) {
        if (scrolledToUnread.value && !loading) {
            delay(1_500)
            if (!keepUnread) messages.lastOrNull()?.id?.let { repo?.markChannelRead(channelId, it) }
        }
    }

    // Leaving the chat counts as having read what was there (like opening it does).
    val latestMessageId by rememberUpdatedState(messages.lastOrNull()?.id)
    val ackOnLeave by rememberUpdatedState(!loading && scrolledToUnread.value && !keepUnread)
    DisposableEffect(channelId) {
        onDispose {
            if (ackOnLeave) latestMessageId?.let { repo.markChannelRead(channelId, it) }
        }
    }

    var editingMsg by remember { mutableStateOf<DiscordMessage?>(null) }
    var editText by remember { mutableStateOf("") }

    var uploadError by remember { mutableStateOf("") }
    var showPhotoPicker by remember { mutableStateOf(false) }
    var reactorsFor by remember { mutableStateOf<Pair<String, Reaction>?>(null) }
    var pollVotersFor by remember { mutableStateOf<Pair<String, PollAnswer>?>(null) }
    val imagePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showPhotoPicker = true
        else uploadError = "Photo permission denied"
    }

    var isRecording by remember { mutableStateOf(false) }
    var recordingSecs by remember { mutableStateOf(0) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    // Bumped when the mic permission is granted, so recording starts right away (startRecording is declared below).
    var micGrantedTick by remember { mutableStateOf(0) }
    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) micGrantedTick++ else uploadError = "Microphone permission denied"
    }

    fun startRecording() {
        val hasAudio =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
        if (!hasAudio) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO); return
        }
        if (recorder != null) return
        val f = File(context.cacheDir, "voice_${System.currentTimeMillis()}.ogg")
        var created: MediaRecorder? = null
        try {
            val mr = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            created = mr
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            mr.setOutputFile(f.absolutePath)
            mr.prepare()
            mr.start()
            voiceFile = f
            recorder = mr
            isRecording = true
            recordingSecs = 0
        } catch (e: Exception) {
            runCatching { created?.release() }
            f.delete()
            voiceFile = null
            uploadError = "Mic error: ${e.message}"
            isRecording = false
        }
    }

    fun stopAndSendRecording() {
        val mr = recorder ?: return
        val f = voiceFile
        val dur = recordingSecs.toDouble()
        recorder = null
        voiceFile = null
        isRecording = false
        // stop() throws when nothing usable was recorded (e.g. a very short tap); the file is then corrupt.
        val stopped = try {
            mr.stop(); true
        } catch (_: Exception) {
            false
        }
        runCatching { mr.release() }
        if (!stopped || f == null) {
            f?.delete()
            uploadError = "Recording too short"
            return
        }
        scope.launch {
            runCatching {
                val bytes = withContext(Dispatchers.IO) { f.readBytes().also { f.delete() } }
                repo.sendVoiceMessage(channelId, bytes, dur)
                    .onFailure { uploadError = "Voice send failed: ${it.message}" }
            }.onFailure { uploadError = "Error: ${it.message}" }
        }
    }

    LaunchedEffect(micGrantedTick) {
        if (micGrantedTick > 0) startRecording()
    }

    fun cancelRecording() {
        val mr = recorder ?: return
        recorder = null
        try {
            mr.stop()
        } catch (_: Exception) {
        }
        runCatching { mr.release() }
        isRecording = false
        voiceFile?.delete()
        voiceFile = null
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                cancelRecording()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            cancelRecording()
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            while (isRecording) {
                delay(1_000)
                recordingSecs++
                if (recordingSecs >= 120) {
                    stopAndSendRecording(); break
                }
            }
        }
    }

    fun openEdit(msg: DiscordMessage) {
        editingMsg = msg
        editText = msg.content
    }

    BackHandler(enabled = showPicker) {
        showPicker = false
        reactingToMsg = null
    }
    BackHandler(enabled = editingMsg != null) {
        editingMsg = null
        editText = ""
    }
    BackHandler(enabled = isRecording) {
        cancelRecording()
    }
    BackHandler(enabled = showPhotoPicker) {
        showPhotoPicker = false
    }
    BackHandler(enabled = replyingTo != null) {
        replyingTo = null
    }
    BackHandler(enabled = selectedMsg != null) {
        selectedMsg = null
    }
    BackHandler(enabled = showGifPicker) {
        showGifPicker = false
    }
    BackHandler(enabled = !showPicker && !showGifPicker && editingMsg == null && !isRecording && !showPhotoPicker && replyingTo == null && selectedMsg == null) {
        onBack()
    }

    pollVotersFor?.let { (messageId, answer) ->
        PollVotersScreen(channelId, messageId, answer, guildId, imageLoader, onDismiss = { pollVotersFor = null })
        return
    }
    reactorsFor?.let { (messageId, reaction) ->
        ReactorsScreen(channelId, messageId, reaction, imageLoader, onDismiss = { reactorsFor = null }, guildId = guildId)
        return
    }

    if (showPhotoPicker) {
        PhotoPickerScreen(
            imageLoader = imageLoader,
            onImageSelected = { uri, mime ->
                showPhotoPicker = false
                // Wait for Send so the image can go out with a caption and/or as a reply.
                imageDraft = ImageDraft(uri, mime)
            },
            onDismiss = { showPhotoPicker = false }
        )
        return
    }

    val msgBeingEdited = editingMsg
    if (msgBeingEdited != null) {
        val editListState = rememberScalingLazyListState()
        ScreenScaffold(scrollState = editListState) {
            ScalingLazyColumn(state = editListState, modifier = Modifier.fillMaxSize()) {
                item {
                    Text(
                        "Edit message",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                item {
                    CompactTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = "Edit",
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                    )
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Button(
                            onClick = {
                                val text = editText.trim()
                                if (text.isNotBlank()) {
                                    scope.launch {
                                        repo.editMessage(channelId, msgBeingEdited.id, text)
                                            .onFailure { sendError = "Failed: ${it.message}" }
                                        editingMsg = null
                                        editText = ""
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(),
                            enabled = editText.isNotBlank()
                        ) { Text("Save") }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { editingMsg = null; editText = "" },
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp),
                            colors = ButtonDefaults.outlinedButtonColors()
                        ) { Text("Cancel") }
                    }
                }
            }
        }
        return
    }

    if (showGifPicker) {
        GifPickerScreen { gif ->
            showGifPicker = false
            // A GIF is its own message (like Discord), sent as a reply if one is being written.
            val replyTarget = replyingTo
            val ping = replyPing
            replyingTo = null
            replyPing = true
            scope.launch {
                val result = if (replyTarget != null) repo.sendReply(channelId, gif.url, replyTarget.id, ping)
                else repo.sendMessage(channelId, gif.url)
                result.onFailure {
                    sendError = "Failed: ${it.message}"
                    if (replyingTo == null && replyTarget != null) {
                        replyingTo = replyTarget
                        replyPing = ping
                    }
                }
            }
        }
        return
    }

    if (showPicker) {
        val isReactMode = reactingToMsg != null
        EmojiStickerScreen(
            tab = if (isReactMode) 0 else tab,
            guildId = guildId,
            hasNitro = hasNitro,
            sendAnimatedAsGif = sendAnimatedAsGif,
            reactMode = isReactMode,
            onEmojiPicked = { emoji, asLink ->
                showPicker = false
                val target = reactingToMsg
                if (target != null) {
                    val reactionEmoji = ReactionEmoji(id = emoji.id, name = emoji.name, animated = emoji.animated)
                    scope.launch {
                        try {
                            repo.toggleReaction(channelId, target.id, reactionEmoji)
                                .onFailure { sendError = "Couldn't react: ${it.message}" }
                        } catch (e: Exception) {
                            sendError = "Failed: ${e.message}"
                        }
                    }
                    reactingToMsg = null
                } else if (asLink) {
                    // No Nitro for this emoji here: post it as an image link instead.
                    scope.launch {
                        repo.sendMessage(channelId, emoji.linkUrl)
                            .onFailure { sendError = "Failed: ${it.message}" }
                    }
                } else {
                    val newText = if (inputText.isBlank()) emoji.insertText else "$inputText${emoji.insertText}"
                    inputText = newText
                    pendingText = newText
                }
            },
            onUnicodeEmojiPicked = { unicode ->
                showPicker = false
                val target = reactingToMsg
                if (target != null) {
                    val reactionEmoji = ReactionEmoji(id = null, name = unicode, animated = false)
                    scope.launch {
                        try {
                            repo.toggleReaction(channelId, target.id, reactionEmoji)
                                .onFailure { sendError = "Couldn't react: ${it.message}" }
                        } catch (e: Exception) {
                            sendError = "Failed: ${e.message}"
                        }
                    }
                    reactingToMsg = null
                } else {
                    val newText = if (inputText.isBlank()) unicode else "$inputText$unicode"
                    inputText = newText
                    pendingText = newText
                }
            },
            onStickerPicked = { sticker, asLink ->
                showPicker = false
                reactingToMsg = null
                scope.launch {
                    try {
                        if (asLink) repo.sendMessage(channelId, sticker.imageUrl) else repo.sendSticker(channelId, sticker.id)
                    } catch (e: Exception) {
                        sendError = "Failed: ${e.message}"
                    }
                }
            }
        )
        return
    }

    // A bot that doesn't answer a button or command gets a short note instead of silence.
    val sentNonces = remember(channelId) { mutableSetOf<String>() }
    LaunchedEffect(channelId) {
        repo.interactionResults.collect {
            if (it.nonce in sentNonces) {
                sentNonces.remove(it.nonce)
                if (!it.success) sendError = "The bot didn't answer. Try again."
            }
        }
    }

    fun pressComponent(msg: DiscordMessage, c: MessageComponent) {
        when {
            c is MessageComponent.Button && c.isLink -> runCatching { uriHandler.openUri(c.url!!) }
            c is MessageComponent.Button && c.customId != null -> scope.launch {
                repo.pressComponent(msg, 2, c.customId, null)
                    .onSuccess { sentNonces += it }
                    .onFailure { sendError = "Couldn't press it. " + friendlyError(it) }
            }
            c is MessageComponent.Select -> selectFor = msg to c
        }
    }

    val pickingFrom = selectFor
    if (pickingFrom != null) {
        BackHandler { selectFor = null }
        SelectMenuScreen(pickingFrom.second, componentSending) { values ->
            componentSending = true
            scope.launch {
                repo.pressComponent(pickingFrom.first, pickingFrom.second.type, pickingFrom.second.customId, values)
                    .onSuccess { sentNonces += it; selectFor = null }
                    .onFailure { sendError = "Couldn't send it. " + friendlyError(it); selectFor = null }
                componentSending = false
            }
        }
        return
    }

    val formFor = commandForm
    if (formFor != null) {
        BackHandler { commandForm = null; commandError = null }
        CommandFormScreen(formFor, commandRunning, commandError) { values ->
            commandRunning = true; commandError = null
            scope.launch {
                repo.runCommand(formFor, values, guildId, channelId)
                    .onSuccess { sentNonces += it; commandForm = null }
                    .onFailure { commandError = it }
                commandRunning = false
            }
        }
        return
    }

    if (showMore) {
        BackHandler { showMore = false }
        ActionMenu(
            title = "More",
            actions = listOfNotNull(
                if (abilities.canSend && onCreatePoll != null) MenuAction(R.drawable.check, "Poll") { showMore = false; onCreatePoll() } else null,
                if (abilities.canSend) MenuAction(R.drawable.chat, "Command") {
                    showMore = false
                    inputText = "/"; pendingText = "/"
                } else null,
                onOpenSearch?.let { MenuAction(R.drawable.search, "Search") { showMore = false; it() } },
                onOpenPins?.let { MenuAction(R.drawable.pin, "Pins") { showMore = false; it() } },
                onOpenMembers?.let { MenuAction(R.drawable.people, "Members") { showMore = false; it() } },
            ),
            onDismiss = { showMore = false }
        )
        return
    }

    val msgForOptions = selectedMsg
    if (msgForOptions != null) {
        val savedNow = com.dihcord.app.FeaturePreferences.isSaved(context, msgForOptions.id)
        MessageOptionsDialog(
            msg = msgForOptions,
            isOwn = msgForOptions.author.id == myId,
            authorName = nameOf(msgForOptions.author),
            onEndPoll = if (msgForOptions.author.id == myId && msgForOptions.poll?.isClosed() == false) ({
                selectedMsg = null
                scope.launch {
                    repo.endPoll(channelId, msgForOptions.id)
                        .onFailure { sendError = "Couldn't end the poll. " + friendlyError(it) }
                }
            }) else null,
            pinned = msgForOptions.pinned,
            saved = savedNow,
            onMarkUnread = {
                selectedMsg = null
                keepUnread = true
                scope.launch {
                    repo.markUnreadFrom(channelId, msgForOptions)
                        .onSuccess { android.widget.Toast.makeText(context, "Marked unread", android.widget.Toast.LENGTH_SHORT).show() }
                        .onFailure { keepUnread = false; sendError = "Couldn't mark unread. " + friendlyError(it) }
                }
            },
            onPin = {
                selectedMsg = null
                scope.launch {
                    repo.setPinned(channelId, msgForOptions.id, !msgForOptions.pinned)
                        .onSuccess { android.widget.Toast.makeText(context, if (msgForOptions.pinned) "Unpinned" else "Pinned", android.widget.Toast.LENGTH_SHORT).show() }
                        .onFailure {
                            sendError = if (it is DiscordApiException && it.httpCode == 403) "You can't pin messages here." else "Couldn't pin. " + friendlyError(it)
                        }
                }
            },
            onForward = onForward?.let { f -> { selectedMsg = null; f(msgForOptions) } },
            onSave = {
                selectedMsg = null
                val now = com.dihcord.app.FeaturePreferences.toggleSaved(
                    context,
                    SavedMessage(
                        msgForOptions.id, channelId, guildId, channelName, nameOf(msgForOptions.author),
                        messagePreview(msgForOptions, myId, channelNames), System.currentTimeMillis()
                    )
                )
                android.widget.Toast.makeText(context, if (now) "Saved" else "Removed from saved", android.widget.Toast.LENGTH_SHORT).show()
            },
            onReadAloud = {
                selectedMsg = null
                com.dihcord.app.ReadAloud.speak(context, msgForOptions.id, nameOf(msgForOptions.author), messagePreview(msgForOptions, null, channelNames))
            },
            onTranslate = if (msgForOptions.content.isBlank()) null else ({
                selectedMsg = null
                translations[msgForOptions.id] = "Translating…"
                scope.launch {
                    translations[msgForOptions.id] = runCatching { com.dihcord.app.Translator.translate(messagePreview(msgForOptions, null, channelNames)) }.fold(
                        onSuccess = { "Translated from ${it.fromLanguage}\n${it.text}" },
                        onFailure = {
                            when (it) {
                                is com.dihcord.app.Translator.SameLanguageException -> "It's already in your language."
                                is com.dihcord.app.Translator.UnknownLanguageException -> "Couldn't tell what language this is."
                                else -> "Couldn't translate. Translation needs Wi-Fi the first time for each language."
                            }
                        }
                    )
                }
            }),
            onReply = {
                replyingTo = msgForOptions
                selectedMsg = null
            },
            onCopy = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                clipboard.setPrimaryClip(
                    android.content.ClipData.newPlainText("message", msgForOptions.content)
                )
                selectedMsg = null
            },
            onEdit = {
                selectedMsg = null
                openEdit(msgForOptions)
            },
            onDelete = {
                scope.launch {
                    repo.deleteMessage(channelId, msgForOptions.id)
                        .onFailure { sendError = "Failed: ${it.message}" }
                }
                selectedMsg = null
            },
            onReact = {
                reactingToMsg = msgForOptions
                selectedMsg = null
                showPicker = true
            },
            onQuickReact = { emoji ->
                selectedMsg = null
                scope.launch {
                    repo.toggleReaction(channelId, msgForOptions.id, ReactionEmoji(null, emoji, false))
                        .onFailure { sendError = "Couldn't react: ${it.message}" }
                }
            },

            onOpenThread = if (msgForOptions.threadId != null) {
                {
                    val tid = msgForOptions.threadId
                    val tname = msgForOptions.content.take(30).ifBlank { "Thread" }
                    selectedMsg = null
                    onNavigateToThread?.invoke(tid, tname)
                }
            } else null,
            onCreateThread = if (msgForOptions.threadId == null && guildId != null && canSend) {
                {
                    selectedMsg = null
                    threadNameDraft = msgForOptions.content.lineSequence().firstOrNull().orEmpty()
                        .take(40).ifBlank { "Thread" }
                    threadSourceMsg = msgForOptions
                }
            } else null,
            onDismiss = { selectedMsg = null }
        )
        return
    }

    val sourceForThread = threadSourceMsg
    if (sourceForThread != null) {
        CreateThreadDialog(
            name = threadNameDraft,
            onNameChange = { threadNameDraft = it },
            creating = creatingThread,
            error = threadError,
            onCreate = {
                val name = threadNameDraft.trim().ifBlank { "Thread" }
                creatingThread = true
                threadError = ""
                scope.launch {
                    repo.rest.createThreadFromMessage(channelId, sourceForThread.id, name)
                        .onSuccess { thread ->
                            threadSourceMsg = null
                            onNavigateToThread?.invoke(thread.id, thread.name)
                        }
                        .onFailure { threadError = it.message ?: "Couldn't create thread" }
                    creatingThread = false
                }
            },
            onDismiss = { threadSourceMsg = null; threadError = "" }
        )
        return
    }

    // Index of the newest message in the list: title + optional draft banner come first.
    val lastMsgId = messages.lastOrNull()?.id
    val lastMessageIndex = headerRows() + messages.size - 1
    val isAtBottom by remember(lastMsgId, lastMessageIndex) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            lastMsgId == null || visible.any { it.key == lastMsgId } ||
                (visible.lastOrNull()?.index ?: 0) > lastMessageIndex
        }
    }

    // Newest message the user has actually seen; anything after it counts as "new".
    var seenUpToId by remember(channelId) { mutableStateOf<String?>(null) }
    LaunchedEffect(isAtBottom, lastMsgId) { if (isAtBottom) seenUpToId = lastMsgId }

    // Ack messages read live while the chat is open (debounced), not only what was there when it opened.
    LaunchedEffect(lastMsgId, isAtBottom) {
        val id = lastMsgId ?: return@LaunchedEffect
        if (!isAtBottom || loading || !scrolledToUnread.value || keepUnread) return@LaunchedEffect
        delay(1_000)
        if (!keepUnread) repo.markChannelRead(channelId, id)
    }
    val unseenCount = remember(messages, seenUpToId) {
        val seen = seenUpToId?.toLongOrNull() ?: return@remember 0
        messages.count { (it.id.toLongOrNull() ?: 0L) > seen }
    }

    // Follow the conversation: if the user was caught up when a message arrived, keep them at the bottom.
    var previousLastId by remember(channelId) { mutableStateOf<String?>(null) }
    LaunchedEffect(lastMsgId) {
        val prev = previousLastId
        previousLastId = lastMsgId
        val wasCaughtUp = seenUpToId == prev || seenUpToId == lastMsgId
        if (prev != null && lastMsgId != null && prev != lastMsgId && wasCaughtUp && scrolledToUnread.value) {
            listState.animateScrollToItem(lastMessageIndex)
        }
    }

    fun jumpToLatest() {
        scope.launch {
            // Snap close first so long jumps don't animate through the whole history.
            listState.scrollToItem((lastMessageIndex - 2).coerceAtLeast(0))
            listState.animateScrollToItem(lastMessageIndex)
        }
    }

    // Autocomplete: people for "@partial", channels for "#partial", emoji for ":partial" at the end of the text.
    val mentionQuery = MentionInput.active(inputText)
    LaunchedEffect(mentionQuery) {
        val active = mentionQuery
        mentionSuggestions = when {
            active == null -> emptyList()
            active.trigger == '#' -> if (guildId == null) emptyList() else {
                delay(150)
                repo.channelCandidates(guildId, active.query)
            }
            active.trigger == ':' -> {
                delay(120)
                emojiCandidates(
                    repo, guildId, active.query,
                    hasNitro = repo.currentUser.value?.hasNitro ?: false,
                    linkFallback = SetupPreferences.getSendAnimatedAsGif(context)
                )
            }
            else -> {
                delay(250)
                repo.mentionCandidates(channelId, guildId, active.query)
            }
        }
    }

    /** Scrolls to [messageId] (e.g. the message a reply points at) and briefly highlights it. */
    fun jumpToMessage(messageId: String) {
        val idx = messages.indexOfFirst { it.id == messageId }
        if (idx < 0) {
            android.widget.Toast.makeText(context, "Original message isn't loaded", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val target = headerRows() + idx
        scope.launch {
            highlightedId = messageId
            listState.animateScrollToItem(target)
            delay(1_600)
            if (highlightedId == messageId) highlightedId = null
        }
    }

    LaunchedEffect(jumpTarget) {
        jumpTarget?.let { id ->
            // Wait until the collected list (which jumpToMessage indexes into) has the message.
            withTimeoutOrNull(2_000) { snapshotFlow { messages.any { it.id == id } }.first { it } }
            jumpToMessage(id)
            jumpTarget = null
        }
    }

    fun sendTyped(raw: String = inputText) {
        val mentions = pickedMentions
        val text = MentionInput.toWire(raw.trim(), mentions)
        val image = imageDraft
        if ((text.isBlank() && image == null) || slowRemaining > 0) return
        pickedMentions = emptyMap()
        inputText = ""
        pendingText = ""
        imageDraft = null
        val replyTarget = replyingTo
        val ping = replyPing
        replyingTo = null
        replyPing = true
        scope.launch {
            slowRemaining = slowModeSecs
            val result = when {
                image != null -> runCatching { image.readBytes(context) }.fold(
                    onSuccess = { bytes ->
                        repo.sendFileAttachment(
                            channelId, bytes, image.filename, image.mime, text, replyTarget?.id, ping
                        )
                    },
                    onFailure = { Result.failure(it) }
                )
                replyTarget != null -> repo.sendReply(channelId, text, replyTarget.id, ping)
                else -> repo.sendMessage(channelId, text)
            }
            result.onFailure {
                if (image != null && imageDraft == null) imageDraft = image
                sendError = "Failed: ${it.message}"
                // Give the draft back so it can be retried, unless something new was typed meanwhile.
                if (inputText.isEmpty()) {
                    inputText = raw
                    pendingText = raw
                    pickedMentions = mentions
                }
                if (replyingTo == null && replyTarget != null) {
                    replyingTo = replyTarget
                    replyPing = ping
                }
            }
            while (true) {
                delay(1_000)
                slowRemaining =
                    repo.slowModeRemainingSeconds(channelId)
                if (slowRemaining <= 0) break
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // The channel's name rides on the curve next to the clock, so the list starts one row higher.
        ScreenScaffold(
            scrollState = listState,
            timeText = { TitledTimeText(if (guildId != null) "#$channelName" else channelName) }
        ) {
            ScalingLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                item(key = "channel_title") {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (history.loadingOlder) {
                            Text(
                                "Loading older messages…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (history.noMore && messages.isNotEmpty()) {
                            Text(
                                "This is the start of #$channelName",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        // Shortcuts for this chat: search, pins, members, then threads (servers) or a call (DMs).
                        val voiceStates by repo.voiceStates.collectAsState()
                        val callActive = guildId == null && voiceStates.values.any { it.guildId == null && it.channelId == channelId }
                        Row(
                            Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            @Composable
                            fun Shortcut(icon: Int, label: String, tint: Color? = null, onClick: () -> Unit) {
                                FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
                                    Icon(painterResource(icon), label, Modifier.size(16.dp), tint = tint ?: LocalContentColor.current)
                                }
                            }
                            onOpenSearch?.let { Shortcut(R.drawable.search, "Search", onClick = it) }
                            onOpenPins?.let { Shortcut(R.drawable.pin, "Pinned messages", onClick = it) }
                            onOpenMembers?.let { Shortcut(R.drawable.people, "Members", onClick = it) }
                            if (onOpenThreads != null && guildId != null) Shortcut(R.drawable.chat, "Threads", onClick = onOpenThreads)
                            if (onCall != null && guildId == null) {
                                Shortcut(R.drawable.call, if (callActive) "Join call" else "Call", tint = if (callActive) DiscordColors.Online else null, onClick = onCall)
                            }
                        }
                    }
                }

                if (offlineShown) {
                    item(key = "offline") {
                        Text(
                            if (channelId in fromCache) "Offline · showing saved messages" else "Offline · reconnecting",
                            style = MaterialTheme.typography.labelSmall,
                            color = DiscordColors.MentionHighlight,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DiscordColors.MentionHighlight.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                                .padding(vertical = 3.dp)
                        )
                    }
                }

                if (pendingText.isNotBlank()) {
                    item(key = "pending_text") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    MaterialTheme.colorScheme.surfaceContainer,
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                pendingText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 2
                            )
                            Row {
                                Icon(
                                    painter = painterResource(id = R.drawable.play),
                                    contentDescription = null,
                                    tint = if (slowRemaining > 0)
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clickable {
                                            if (slowRemaining > 0) return@clickable
                                            sendTyped(pendingText)
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .size(16.dp),
                                )
                                Icon(
                                    painter = painterResource(id = R.drawable.close),
                                    contentDescription = "Discard",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            pendingText = ""
                                            inputText = ""
                                        }
                                        .padding(4.dp)
                                        .size(14.dp)
                                )
                            }
                        }
                    }
                }

                when {
                    loading -> items(4, key = { "skeleton$it" }) { MessageSkeleton(it) }
                    messages.isEmpty() -> item(key = "empty") {
                        Text("No messages yet.", style = MaterialTheme.typography.bodySmall)
                    }

                    else -> items(messages.size, key = { messages[it].id }) { index ->
                        val msg = messages[index]
                        Column {
                        if (msg.id == firstUnreadId) NewMessagesLine()
                        val prevMsg = if (index > 0) messages[index - 1] else null
                        fun String.toEpochMillis(): Long = runCatching {
                            java.time.OffsetDateTime.parse(this).toInstant().toEpochMilli()
                        }.getOrElse { 0L }

                        val gapMs = if (prevMsg != null)
                            msg.timestamp.toEpochMillis() - prevMsg.timestamp.toEpochMillis()
                        else Long.MAX_VALUE

                        val isContinuation = prevMsg != null &&
                                prevMsg.author.id == msg.author.id &&
                                msg.type !in listOf(19, 20, 23) &&
                                prevMsg.type !in listOf(19, 20, 23) &&
                                !msg.isSystem && !prevMsg.isSystem &&
                                gapMs < 10 * 60 * 1000L

                        MessageBubble(
                            msg = msg,
                            isContinuation = isContinuation,
                            imageLoader = imageLoader,
                            channelNames = channelNames,
                            roleNames = roleNames,
                            compactMode = compactMode,
                            spoilerRevealOnTap = spoilerRevealOnTap,
                            guildId = guildId,
                            roleColorCache = roleColorCache,
                            roleIconCache = roleIconCache,
                            guildMemberCache = guildMemberCache,
                            nicks = nicks,
                            myId = myId,
                            onPollVoters = { answer -> pollVotersFor = msg.id to answer },
                            onReact = { emoji ->
                                scope.launch {
                                    repo.toggleReaction(channelId, msg.id, emoji)
                                        .onFailure { sendError = "Couldn't react: ${it.message}" }
                                }
                            },
                            onShowReactors = { reaction -> reactorsFor = msg.id to reaction },
                            onPollVote = if (canSend) { answerId ->
                                scope.launch {
                                    repo.votePoll(channelId, msg, answerId)
                                        .onFailure { sendError = "Vote failed: ${it.message}" }
                                }
                            } else null,
                            onSwipeToReply = { msgToReply ->
                                replyingTo = msgToReply
                            },
                            onLongPress = {
                                selectedMsg = msg
                            },
                            onAvatarClick = { userId ->
                                onNavigateToProfile?.invoke(
                                    userId,
                                    msg.author.takeIf { it.id == userId })
                            },
                            onOpenThread = if (msg.threadId != null) { threadId ->
                                val tname = msg.content.take(30).ifBlank { "Thread" }
                                onNavigateToThread?.invoke(threadId, tname)
                            } else null,
                            onJumpToReply = { refId -> jumpToMessage(refId) },
                            highlighted = msg.id == highlightedId,
                            onComponent = { c -> pressComponent(msg, c) },
                            translation = translations[msg.id],
                            blocked = relationships[msg.author.id]?.isBlocked == true
                        )
                        }
                    }
                }

                if (sendError.isNotEmpty()) {
                    item(key = "send_error") {
                        Text(
                            sendError, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                val currentTypingUsers = typingUsers.filter { it != myId }
                if (currentTypingUsers.isNotEmpty()) {
                    item(key = "typing_indicator") {
                        val names = currentTypingUsers.map { uid ->
                            repo.nickIn(guildId, uid) ?: repo.getDisplayName(uid) ?: "Someone"
                        }
                        // A custom indicator shows only while its owner is the only one typing, as in Discord.
                        TypingIndicator(names, currentTypingUsers.singleOrNull()?.let { repo.typingStyleOf(it) }, imageLoader)
                    }
                }

                item(key = "text_input") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (replyingTo != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.secondaryContainer,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.reply),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    " ${nameOf(replyingTo!!.author)}: ${replyingTo!!.content}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "@",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (replyPing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSecondaryContainer.copy(
                                            alpha = 0.38f
                                        ),
                                        modifier = Modifier
                                            .clickable { replyPing = !replyPing }
                                            .padding(4.dp)
                                    )
                                    Icon(
                                        painter = painterResource(id = R.drawable.close),
                                        contentDescription = "Cancel reply",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                replyingTo = null; replyPing = true
                                            }
                                            .padding(4.dp)
                                            .size(14.dp)
                                    )
                                }
                            }
                        }

                        if (canSend) {
                            imageDraft?.let { draft ->
                                ImageDraftChip(draft, imageLoader) { imageDraft = null }
                            }
                            if (mentionQuery != null) {
                                MentionSuggestions(mentionSuggestions) { c ->
                                    val newText = MentionInput.complete(inputText, c)
                                    inputText = newText
                                    pendingText = newText
                                    pickedMentions = pickedMentions + (c.shown to c.wire)
                                    mentionSuggestions = emptyList()
                                }
                            }
                            val typingCommand = inputText.startsWith("/") && !inputText.contains(' ')
                            if (typingCommand) {
                                LaunchedEffect(Unit) {
                                    if (commands == null) commands = repo.commands(guildId, channelId).getOrDefault(emptyList())
                                }
                                val list = commands
                                if (list == null) LoadingIndicator() else CommandSuggestions(list, inputText) { c ->
                                    inputText = ""; pendingText = ""
                                    commandForm = c
                                }
                            } else if (quickRepliesOn && inputText.isEmpty() && imageDraft == null) {
                                // One tap sends: "ok", "on my way"...
                                FlowRow(
                                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    com.dihcord.app.FeaturePreferences.DEFAULT_QUICK_REPLIES.forEach { reply ->
                                        Text(
                                            reply,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                                .clickable(enabled = slowRemaining <= 0) { sendTyped(reply) }
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                CompactTextField(
                                    value = inputText,
                                    onValueChange = { newValue ->
                                        // Others see "typing…" (not for slash commands, which aren't messages).
                                        if (newValue.length > inputText.length && newValue.isNotBlank() && !newValue.startsWith("/")) {
                                            repo.typingInChannel(channelId)
                                        }
                                        inputText = newValue
                                        pendingText = newValue
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 36.dp, max = 90.dp),
                                    placeholder = if (guildId != null) "Message #$channelName" else "Message $channelName",
                                    maxLines = 4,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                                )
                                FilledIconButton(
                                    onClick = { sendTyped() },
                                    modifier = Modifier.size(36.dp),
                                    enabled = (inputText.isNotBlank() || imageDraft != null) && slowRemaining <= 0
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.send),
                                        contentDescription = "Send",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "You can't send messages here",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            )
                        }
                    }
                }

                item(key = "action_buttons") {
                    if (canSend) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (!isRecording) {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(6.dp),
                                    // Five buttons as 3 + 2: one row of five doesn't fit the round screen.
                                    maxItemsInEachRow = 3,
                                    horizontalArrangement = Arrangement.spacedBy(
                                        space = 6.dp,
                                        alignment = Alignment.CenterHorizontally
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilledTonalIconButton(
                                        onClick = {
                                            reactingToMsg = null
                                            showPicker = true
                                            tab = 0
                                        },
                                        modifier = Modifier
                                            .size(36.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.emoji),
                                            contentDescription = "Emoji and stickers",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    if (abilities.canAttach) FilledTonalIconButton(
                                        onClick = {
                                            val perm = if (android.os.Build.VERSION.SDK_INT >= 33)
                                                Manifest.permission.READ_MEDIA_IMAGES
                                            else
                                                Manifest.permission.READ_EXTERNAL_STORAGE
                                            val hasPerm =
                                                ContextCompat.checkSelfPermission(context, perm) ==
                                                        PackageManager.PERMISSION_GRANTED
                                            if (hasPerm) {
                                                showPhotoPicker = true
                                            } else {
                                                imagePermLauncher.launch(perm)
                                            }
                                        },
                                        modifier = Modifier
                                            .size(36.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.image),
                                            contentDescription = "Send a photo",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    if (abilities.canSendVoice) FilledTonalIconButton(
                                        onClick = { startRecording() },
                                        modifier = Modifier
                                            .size(36.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.mic),
                                            contentDescription = "Record a voice message",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    FilledTonalIconButton(
                                        onClick = { showGifPicker = true },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Text("GIF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    FilledTonalIconButton(
                                        onClick = { showMore = true },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.add),
                                            contentDescription = "More: poll, command, search",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            MaterialTheme.colorScheme.errorContainer,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    val mins = recordingSecs / 60
                                    val secs = recordingSecs % 60
                                    Text(
                                        text = "%02d:%02d".format(mins, secs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly
                                    ) {
                                        Button(
                                            onClick = { cancelRecording() },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(34.dp),
                                            colors = ButtonDefaults.outlinedButtonColors()
                                        ) { Text("Cancel", fontSize = 12.sp) }
                                        Spacer(Modifier.width(6.dp))
                                        Button(
                                            onClick = { stopAndSendRecording() },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(34.dp),
                                            colors = ButtonDefaults.filledTonalButtonColors()
                                        ) { Text("Send", fontSize = 11.sp) }
                                    }
                                }
                            }
                            if (uploadError.isNotEmpty()) {
                                Text(
                                    uploadError,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.clickable { uploadError = "" }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!isAtBottom && !loading && lastMsgId != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 12.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { jumpToLatest() }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.down),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = when {
                            unseenCount > 99 -> "99+ new"
                            unseenCount > 0 -> "$unseenCount new"
                            else -> "Latest"
                        },
                        fontSize = 11.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}

private val BareUrlRegex = Regex("^https?://\\S+$")

@Composable
private fun CreateThreadDialog(
    name: String,
    onNameChange: (String) -> Unit,
    creating: Boolean,
    error: String,
    onCreate: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val listState = rememberScalingLazyListState()
    ScreenScaffold(scrollState = listState) {
        ScalingLazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            item { ScreenTitle("New thread") }
            item {
                CompactTextField(
                    value = name,
                    onValueChange = { onNameChange(it.take(100)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp, max = 72.dp),
                    placeholder = "Thread name",
                    singleLine = true
                )
            }
            if (error.isNotEmpty()) {
                item {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
            }
            item {
                Button(
                    onClick = { if (!creating) onCreate() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                ) { Text(if (creating) "Creating…" else "Create") }
            }
            item {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    colors = ButtonDefaults.filledTonalButtonColors()
                ) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun SpoilerText(text: String, revealOnTap: Boolean) {
    var revealed by remember { mutableStateOf(false) }
    val modifier = if (revealOnTap) Modifier.clickable { revealed = true } else Modifier
    Box(modifier = modifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (revealed) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0f)
        )
        if (!revealed) {
            Text(
                text = text.map { '█' }.joinToString(""), //epstineify LOL
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

fun parseInsertTextToReactionEmoji(insertText: String): ReactionEmoji? {
    val animatedMatch = Regex("""<a:(\w+):(\d+)>""").find(insertText)
    if (animatedMatch != null) {
        return ReactionEmoji(
            id = animatedMatch.groupValues[2],
            name = animatedMatch.groupValues[1],
            animated = true
        )
    }
    val customMatch = Regex("""<:(\w+):(\d+)>""").find(insertText)
    if (customMatch != null) {
        return ReactionEmoji(
            id = customMatch.groupValues[2],
            name = customMatch.groupValues[1],
            animated = false
        )
    }
    if (insertText.isNotBlank()) {
        return ReactionEmoji(id = null, name = insertText, animated = false)
    }
    return null
}

/** The reactions offered with one tap in the message menu; the emoji button opens the full picker. */
private val QuickReactions = listOf("❤️", "😂", "👍", "😮")

/**
 * The long-press menu for a message: the message itself at the top (so it is clear which one), one-tap
 * reactions, then the actions. Delete asks first; a slip of the finger shouldn't lose a message.
 */
@Composable
internal fun MessageOptionsDialog(
    msg: DiscordMessage,
    isOwn: Boolean,
    /** The author as shown in the chat (their server nickname, if any). */
    authorName: String = msg.author.displayName,
    /** Set for our own poll while it is still open. */
    onEndPoll: (() -> Unit)? = null,
    /** Marks the chat unread from this message on. */
    onMarkUnread: (() -> Unit)? = null,
    pinned: Boolean = false,
    saved: Boolean = false,
    onPin: (() -> Unit)? = null,
    onForward: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    onReadAloud: (() -> Unit)? = null,
    onTranslate: (() -> Unit)? = null,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: () -> Unit,
    onReact: () -> Unit,
    onQuickReact: (String) -> Unit = {},
    onOpenThread: (() -> Unit)? = null,
    onCreateThread: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    confirmingDelete: Boolean = false,
) {
    var confirmDelete by remember(msg.id) { mutableStateOf(confirmingDelete) }
    BackHandler { if (confirmDelete) confirmDelete = false else onDismiss() }
    if (confirmDelete) {
        ConfirmScreen(
            iconRes = R.drawable.delete,
            title = "Delete message?",
            text = messagePreview(msg, null),
            confirmLabel = "Delete",
            onConfirm = onDelete,
            onCancel = { confirmDelete = false }
        )
        return
    }
    ActionMenu(
        title = authorName,
        header = { UserAvatar(authorName, msg.author.avatarUrl(64), 30.dp) },
        belowTitle = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    messagePreview(msg, null),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(0.85f)
                )
                Row(
                    Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    QuickReactions.forEach { emoji ->
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { onQuickReact(emoji) },
                            contentAlignment = Alignment.Center
                        ) { Text(emoji, fontSize = 15.sp) }
                    }
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(onClick = onReact),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(painterResource(R.drawable.emoji), "More reactions", Modifier.size(16.dp))
                    }
                }
            }
        },
        actions = listOfNotNull(
            MenuAction(R.drawable.reply, "Reply", onClick = onReply),
            onOpenThread?.let { MenuAction(R.drawable.chat, "Thread", onClick = it) },
            onCreateThread?.let { MenuAction(R.drawable.add, "Thread", onClick = it) },
            MenuAction(R.drawable.copy, "Copy", onClick = onCopy).takeIf { msg.content.isNotBlank() },
            onEdit?.let { MenuAction(R.drawable.edit, "Edit", onClick = it) }?.takeIf { isOwn && msg.poll == null },
            onEndPoll?.let { MenuAction(R.drawable.check, "End poll", onClick = it) },
            onForward?.let { MenuAction(R.drawable.forward, "Forward", onClick = it) },
            onPin?.let { MenuAction(if (pinned) R.drawable.unpin else R.drawable.pin, if (pinned) "Unpin" else "Pin", onClick = it) },
            onSave?.let { MenuAction(if (saved) R.drawable.bookmark else R.drawable.bookmark_border, if (saved) "Saved" else "Save", onClick = it) },
            onMarkUnread?.let { MenuAction(R.drawable.mail, "Unread", onClick = it) },
            onReadAloud?.let { MenuAction(R.drawable.volume, "Read", onClick = it) },
            onTranslate?.let { MenuAction(R.drawable.translate, "Translate", onClick = it) },
            MenuAction(R.drawable.delete, "Delete", destructive = true) { confirmDelete = true }.takeIf { isOwn },
        ),
        onDismiss = onDismiss
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MessageBubble(
    msg: DiscordMessage,
    isContinuation: Boolean,
    imageLoader: ImageLoader,
    channelNames: Map<String, String> = emptyMap(),
    roleNames: Map<String, String> = emptyMap(),
    compactMode: Boolean = false,
    spoilerRevealOnTap: Boolean = true,
    guildId: String? = null,
    roleColorCache: SnapshotStateMap<String, GuildRole?> = mutableStateMapOf(),
    roleIconCache: SnapshotStateMap<String, GuildRole?> = mutableStateMapOf(),
    guildMemberCache: SnapshotStateMap<String, GuildMember?> = mutableStateMapOf(),
    /** Server nicknames, keyed "guildId:userId". */
    nicks: Map<String, String> = emptyMap(),
    myId: String = "",
    /** Long-press on a poll answer: who voted for it. */
    onPollVoters: ((PollAnswer) -> Unit)? = null,
    onReact: (ReactionEmoji) -> Unit,
    onShowReactors: ((Reaction) -> Unit)? = null,
    onPollVote: ((answerId: Int) -> Unit)? = null,
    onSwipeToReply: ((DiscordMessage) -> Unit)? = null,
    onLongPress: () -> Unit,
    onAvatarClick: (userId: String) -> Unit = {},
    onOpenThread: ((threadId: String) -> Unit)? = null,
    onJumpToReply: ((messageId: String) -> Unit)? = null,
    highlighted: Boolean = false,
    /** Bot buttons and menus; without it they aren't drawn. */
    onComponent: ((MessageComponent) -> Unit)? = null,
    /** "Translated from X\ntext" under the message, when the user asked for it. */
    translation: String? = null,
    /** From someone the user blocked: folded away until tapped, like Discord. */
    blocked: Boolean = false,
) {
    if (blocked) {
        var reveal by remember(msg.id) { mutableStateOf(false) }
        if (!reveal) {
            Text(
                "Blocked message · tap to show",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { reveal = true }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
            return
        }
    }
    val context = LocalContext.current
    val repo = context.discordApp.repository

    fun nameOf(user: DiscordUser): String = guildId?.let { nicks["$it:${user.id}"] } ?: user.displayName
    val authorName = nameOf(msg.author)
    // Keyed on the names themselves, so a nickname arriving for someone else doesn't re-parse this message.
    val mentionNames = msg.mentionedUsers.map { nameOf(it) }
    val userNames = remember(msg.mentionedUsers, mentionNames) {
        msg.mentionedUsers.indices.associate { msg.mentionedUsers[it].id to mentionNames[it] }
    }

    val spoilerLinks = remember(msg.content) { spoileredLinks(msg.content) }

    msg.systemText(authorName, mentionNames.firstOrNull())?.let { line ->
        SystemMessageLine(
            text = line,
            type = msg.type,
            highlighted = highlighted,
            onClick = if (msg.threadId != null && onOpenThread != null) ({ onOpenThread(msg.threadId) })
                else if (msg.type == 46 && onJumpToReply != null && msg.referencedMessage != null) ({ onJumpToReply(msg.referencedMessage.id) })
                else null,
            onLongPress = onLongPress
        )
        return
    }

    val memberRoles = if (guildId != null && repo != null) repo.getMyRoles(guildId) else emptyList()
    val isMentioned = remember(msg, myId, memberRoles) {
        myId.isNotBlank() && msg.pingFor(myId, memberRoles)
    }

    // Role data is preloaded in ChatScreen for all visible authors
    val topRole = if (guildId != null) roleColorCache[msg.author.id] else null
    val topRoleIcon = if (guildId != null) roleIconCache[msg.author.id] ?: topRole else null
    val rawRoleColor = topRole?.color
    val authorNameColor = if (rawRoleColor != null && rawRoleColor != 0)
        Color(0xFF000000.toInt() or rawRoleColor)
    else
        MaterialTheme.colorScheme.onSurfaceVariant

    val density = LocalDensity.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val thresholdPx = remember(density) { with(density) { -48.dp.toPx() } }
    val maxDragPx = remember(density) { with(density) { -80.dp.toPx() } }

    var isDragging by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var hasVibrated by remember { mutableStateOf(false) }
    val animOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val currentOffset = if (isDragging) dragOffset else animOffset.value

    val swipeModifier = if (onSwipeToReply != null) {
        Modifier.pointerInput(msg.id) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dragOffsetPx = 0f
                    var isSwipeLeft = false
                    val pointerId = down.id

                    while (true) {
                        val event = awaitPointerEvent()
                        val dragChange = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!dragChange.pressed) break

                        val dx = dragChange.position.x - dragChange.previousPosition.x
                        val totalDx = dragChange.position.x - down.position.x

                        if (!isSwipeLeft) {
                            if (totalDx < -viewConfiguration.touchSlop) {
                                isSwipeLeft = true
                                isDragging = true
                                hasVibrated = false
                            } else if (totalDx > viewConfiguration.touchSlop) {
                                break
                            }
                        }

                        if (isSwipeLeft) {
                            dragChange.consume()
                            val newOffset = (dragOffsetPx + dx).coerceIn(maxDragPx, 0f)
                            if (newOffset != dragOffsetPx) {
                                if (dragOffsetPx > thresholdPx && newOffset <= thresholdPx && !hasVibrated) {
                                    if (!view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    hasVibrated = true
                                }
                                dragOffsetPx = newOffset
                                dragOffset = dragOffsetPx
                            }
                        }
                    }

                    if (isSwipeLeft) {
                        if (dragOffsetPx <= thresholdPx) {
                            onSwipeToReply(msg)
                        }
                        val startVal = dragOffsetPx
                        isDragging = false
                        scope.launch {
                            animOffset.snapTo(startVal)
                            animOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                        }
                    }
                }
            }
        }
    } else Modifier

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent,
                RoundedCornerShape(8.dp)
            )
            .then(swipeModifier)
    ) {
        if (onSwipeToReply != null && currentOffset < -2f) {
            val progress = (abs(currentOffset) / abs(thresholdPx)).coerceIn(0f, 1f)
            val isPastThreshold = currentOffset <= thresholdPx
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(end = 8.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .graphicsLayer {
                            alpha = progress
                            scaleX = 0.6f + (progress * 0.4f)
                            scaleY = 0.6f + (progress * 0.4f)
                        }
                        .background(
                            if (isPastThreshold) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.reply),
                        contentDescription = "Reply",
                        tint = if (isPastThreshold) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(currentOffset.roundToInt(), 0) }
                .padding(top = if (isContinuation) 0.dp else 4.dp, bottom = 2.dp)
                .combinedClickable(
                    onClick = {},
                    onLongClick = { onLongPress() }
                ),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            if (!compactMode && !isContinuation) {
                DiscordAvatarWithDecoration(
                    user = msg.author,
                    imageLoader = imageLoader,
                    size = 22.dp,
                    guildId = guildId,
                    guildMemberCache = guildMemberCache,
                    onClick = { onAvatarClick(msg.author.id) }
                )
                Spacer(Modifier.width(4.dp))
            } else if (!compactMode) {
                Spacer(Modifier.width(26.dp))
            }

            Column(
                horizontalAlignment = Alignment.Start,
                modifier = Modifier
                    .widthIn(max = 155.dp)
                    .then(
                        if (isMentioned) {
                            // Like Discord: a soft yellow wash with a solid bar down the left edge.
                            Modifier
                                .background(
                                    DiscordColors.MentionHighlight.copy(alpha = 0.14f),
                                    RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)
                                )
                                .drawBehind {
                                    drawRect(DiscordColors.MentionHighlight, size = androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height))
                                }
                                .padding(start = 6.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                        } else {
                            Modifier
                        }
                    )
            ) {
                if (!isContinuation) {
                    val timeLabel = remember(msg.timestamp) {
                        runCatching {
                            val instant = java.time.OffsetDateTime.parse(msg.timestamp).toInstant()
                            val zoned = instant.atZone(java.time.ZoneId.systemDefault())
                            val now = java.time.ZonedDateTime.now()
                            val use24 = android.text.format.DateFormat.is24HourFormat(context)
                            val timeFmt = if (use24)
                                java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                            else
                                java.time.format.DateTimeFormatter.ofPattern("h:mma")
                            val timeStr = zoned.format(timeFmt).lowercase()

                            val todayDate = now.toLocalDate()
                            val yesterdayDate = todayDate.minusDays(1)
                            when (zoned.toLocalDate()) {
                                todayDate -> timeStr
                                yesterdayDate -> "Yesterday $timeStr"
                                else -> "${zoned.monthValue}/${zoned.dayOfMonth} $timeStr"
                            }
                        }.getOrElse { "" }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val nameGradient = topRole?.gradient
                        if (nameGradient != null) {
                            // A gradient (or holographic) role: the colours run across the name, as in Discord.
                            androidx.compose.foundation.text.BasicText(
                                text = authorName,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    brush = Brush.horizontalGradient(nameGradient.map { Color(0xFF000000.toInt() or it) })
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        } else Text(
                            text = authorName,
                            style = MaterialTheme.typography.labelSmall,
                            color = authorNameColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val clan = msg.author.clan
                        if (clan != null) {
                            Row(
                                modifier = Modifier
                                    .background(
                                        MaterialTheme.colorScheme.surfaceContainer,
                                        RoundedCornerShape(4.dp)
                                    )
                                    .padding(horizontal = 3.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                val badgeUrl = clan.badgeUrl(16)
                                if (badgeUrl != null) {
                                    SubcomposeAsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(badgeUrl)
                                            .crossfade(true)
                                            .build(),
                                        imageLoader = imageLoader,
                                        contentDescription = null,
                                        modifier = Modifier.size(10.dp)
                                    )
                                }
                                Text(
                                    text = clan.tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 8.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        // Role icon: show only once loaded, unicode emoji takes priority over custom image
                        if (topRoleIcon != null) {
                            when {
                                !topRoleIcon.unicodeEmoji.isNullOrEmpty() -> {
                                    Text(
                                        text = topRoleIcon.unicodeEmoji,
                                        fontSize = 10.sp
                                    )
                                }

                                !topRoleIcon.iconHash.isNullOrEmpty() -> {
                                    SubcomposeAsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(topRoleIcon.iconUrl())
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = null,
                                        imageLoader = imageLoader,
                                        modifier = Modifier.size(12.dp),
                                        loading = { /* Hide while loading */ },
                                        error = { /* Hide on error */ }
                                    )
                                }
                            }
                        }
                        if (timeLabel.isNotEmpty()) {
                            Text(
                                text = timeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                fontSize = 9.sp
                            )
                        }
                    }
                }

                val command = msg.commandLabel
                val commandUser = msg.interactionUser
                if (command != null && commandUser != null) {
                    // A bot's answer: who asked for it, and with which command.
                    Text(
                        buildAnnotatedString {
                            append(nameOf(commandUser) + " used ")
                            withStyle(SpanStyle(color = secondAccent())) { append(command) }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val ref = msg.referencedMessage
                if (msg.type == 19 && ref != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                            .then(if (onJumpToReply != null) Modifier.clickable { onJumpToReply(ref.id) } else Modifier)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.reply),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            " ${nameOf(ref.author)}: ",
                            style = MaterialTheme.typography.labelSmall,
                            color = secondAccent()
                        )
                        Text(
                            ref.content.take(40).ifBlank { "Attachment" },//icon?
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }

                if (msg.forwardedContent != null || msg.forwardedAuthor != null || msg.forwardedAttachments.isNotEmpty() || msg.forwardedEmbeds.isNotEmpty() || msg.forwardedStickers.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Color(0xFF2B2D31),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(6.dp)
                    ) {
                        Text(
                            "Forwarded",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                        val fwdAuthorName = msg.forwardedAuthor?.displayName
                            ?: msg.referencedMessage?.author?.displayName ?: "Unknown"
                        Text(
                            fwdAuthorName,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                        val fwdText = msg.forwardedContent?.takeIf { it.isNotBlank() }
                            ?: msg.referencedMessage?.content?.takeIf { it.isNotBlank() }
                        if (!fwdText.isNullOrBlank()) {
                            MessageContent(
                                content = fwdText,
                                imageLoader = imageLoader,
                                context = context,
                                userNames = userNames,
                                channelNames = channelNames,
                                roleNames = roleNames,
                                spoilerRevealOnTap = spoilerRevealOnTap
                            )
                        }
                        val fwdAtts = msg.forwardedAttachments.ifEmpty {
                            msg.referencedMessage?.attachments ?: emptyList()
                        }
                        fwdAtts.filter { it.isImage }.forEach { att ->
                            MediaImage(att.proxyUrl, att.displayName, imageLoader, spoiler = att.isSpoiler, width = att.width, height = att.height)
                        }
                        fwdAtts.filter { it.isOtherFile }.forEach { att -> FileAttachment(att) }
                        val fwdEmbeds = msg.forwardedEmbeds.ifEmpty {
                            msg.referencedMessage?.embeds ?: emptyList()
                        }
                        fwdEmbeds.forEach { embed ->
                            EmbedCard(embed, imageLoader)
                        }
                        val fwdStickers = msg.forwardedStickers.ifEmpty {
                            msg.referencedMessage?.stickers ?: emptyList()
                        }
                        fwdStickers.filter { it.isDisplayable }.forEach { s ->
                            MediaImage(s.imageUrl, s.name, imageLoader, size = 120.dp)
                        }
                        if (fwdText.isNullOrBlank() && fwdAtts.isEmpty() && fwdEmbeds.isEmpty() && fwdStickers.isEmpty()) {
                            Text(
                                "(no preview available)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    val trimmedContent = msg.content.trim()
                    val isJustLink = msg.embeds.isNotEmpty() && (
                            android.util.Patterns.WEB_URL.matcher(trimmedContent).matches() ||
                                    BareUrlRegex.matches(trimmedContent)
                            )

                    if (msg.content.isNotBlank() && !isJustLink) {
                        MessageContent(
                            content = msg.content,
                            imageLoader = imageLoader,
                            context = context,
                            userNames = userNames,
                            channelNames = channelNames,
                            roleNames = roleNames,
                            spoilerRevealOnTap = spoilerRevealOnTap
                        )
                    }
                }

                msg.attachments.filter { it.isImage }.forEach { att ->
                    MediaImage(att.proxyUrl, att.displayName, imageLoader, spoiler = att.isSpoiler, width = att.width, height = att.height)
                }
                msg.attachments.filter { it.isVideo }.forEach { att ->
                    SpoilerCover(att.isSpoiler, att.id, Modifier.padding(top = 2.dp).size(width = 140.dp, height = 80.dp)) {
                        VideoAttachment(att, imageLoader)
                    }
                }
                msg.attachments.filter { it.isAudio }.forEach { att ->
                    AudioAttachment(att)
                }
                msg.attachments.filter { it.isOtherFile }.forEach { att -> FileAttachment(att) }
                msg.stickers.filter { it.isDisplayable }.forEach { s ->
                    MediaImage(s.imageUrl, s.name, imageLoader, size = 80.dp)
                }
                msg.embeds
                    .filter { embed ->
                        // Emoji links (including FakeNitro ones) are already drawn inline as emojis.
                        embed.url?.contains("discordapp.com/emojis/") != true &&
                                embed.url?.contains("discordapp.net/emojis/") != true
                    }
                    .forEach { embed ->
                        // The preview of a link sent as ||spoiler|| would give it away: covered like the link itself.
                        val hidden = embed.url?.trimEnd('/')?.let { it in spoilerLinks } == true
                        SpoilerCover(hidden, "${msg.id}:${embed.url}", Modifier.padding(top = 2.dp).fillMaxWidth().height(32.dp), "Spoiler link") {
                            EmbedCard(embed, imageLoader)
                        }
                    }

                msg.poll?.let { poll -> PollCard(poll, onPollVote, onPollVoters) }

                if (msg.isEphemeral) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(
                            painterResource(R.drawable.hide), contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(10.dp)
                        )
                        Text("Only you can see this", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (onComponent != null && msg.components.isNotEmpty()) MessageComponents(msg.components, onComponent)

                if (translation != null) {
                    val (head, body) = translation.split("\n", limit = 2).let { it[0] to it.getOrNull(1) }
                    Column(
                        Modifier
                            .padding(top = 3.dp)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text(head, style = MaterialTheme.typography.labelSmall, color = secondAccent())
                        if (body != null) Text(body, style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (msg.reactions.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        msg.reactions.forEach { reaction ->
                            ReactionChip(
                                reaction = reaction,
                                imageLoader = imageLoader,
                                onClick = { onReact(reaction.emoji) },
                                onLongClick = onShowReactors?.let { show -> { show(reaction) } }
                            )
                        }
                    }
                }

                // Thread count chip
                if (msg.threadId != null) {
                    val count = msg.threadMessageCount
                    Row(
                        modifier = Modifier
                            .background(
                                Color(0xFF5865F2).copy(alpha = 0.15f),
                                androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
                            )
                            .clickable { onOpenThread?.invoke(msg.threadId) }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.reply),
                            contentDescription = "Thread",
                            tint = Color(0xFF5865F2),
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = if (count > 0) " $count replies" else "Thread",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF5865F2),
                            fontSize = 9.sp
                        )
                    }
                }
            }
        }
    }
}

private fun isOnlyEmojis(content: String): Boolean {
    if (content.isBlank()) return false
    var cleaned = content.replace(Regex("<a?:\\w+:\\d+>"), "")
    cleaned = cleaned.replace(
        Regex("[\\x{1F300}-\\x{1F5FF}\\x{1F600}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{1F700}-\\x{1F77F}\\x{1F780}-\\x{1F7FF}\\x{1F800}-\\x{1F8FF}\\x{1F900}-\\x{1F9FF}\\x{1FA70}-\\x{1FAFF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}\\x{FE00}-\\x{FE0F}\\x{1F1E6}-\\x{1F1FF}\\x{200D}\\x{FE0F}]"),
        ""
    )
    cleaned = cleaned.replace(Regex("\\s+"), "")
    val hasEmoji = content.contains(Regex("<a?:\\w+:\\d+>")) ||
            content.contains(Regex("[\\x{1F300}-\\x{1F5FF}\\x{1F600}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{1F700}-\\x{1F77F}\\x{1F780}-\\x{1F7FF}\\x{1F800}-\\x{1F8FF}\\x{1F900}-\\x{1F9FF}\\x{1FA70}-\\x{1FAFF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]"))
    return cleaned.isEmpty() && hasEmoji
}

@OptIn(ExperimentalLayoutApi::class)
/**
 * One line of a message as a single flowing paragraph: markdown styling, mentions, channel/role links, URLs and
 * custom emoji (embedded at text size) all wrap together, the way Discord lays text out.
 */
@Composable
private fun InlineMessageLine(
    parts: List<ContentParser.Part>,
    headingLevel: Int,
    isSubtext: Boolean,
    isOnlyEmoji: Boolean,
    imageLoader: ImageLoader
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val linkColor = secondAccent()
    val baseStyle = when {
        headingLevel == 1 -> MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        headingLevel == 2 -> MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        headingLevel == 3 -> MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        isSubtext -> MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp, color = colors.onSurfaceVariant.copy(alpha = 0.7f))
        isOnlyEmoji -> MaterialTheme.typography.bodySmall.copy(fontSize = 28.sp, lineHeight = 32.sp)
        else -> MaterialTheme.typography.bodySmall
    }
    val emojiEm = if (isOnlyEmoji) 1.25f else 1.35f

    val inline = HashMap<String, androidx.compose.foundation.text.InlineTextContent>()
    val text = buildAnnotatedString {
        parts.forEachIndexed { index, part ->
            when (part) {
                is ContentParser.Part.PlainText -> {
                    ContentParser.parseMarkdown(part.text, subtext = isSubtext, headingLevel = headingLevel).forEach { span ->
                        withStyle(
                            SpanStyle(
                                fontWeight = if (span.bold) androidx.compose.ui.text.font.FontWeight.Bold else null,
                                fontStyle = if (span.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                                textDecoration = markdownDecoration(span),
                                fontFamily = if (span.code) androidx.compose.ui.text.font.FontFamily.Monospace else null,
                                background = if (span.code) colors.surfaceContainer else androidx.compose.ui.graphics.Color.Unspecified
                            )
                        ) { append(span.text) }
                    }
                }

                is ContentParser.Part.CustomEmoji -> {
                    val id = "emoji$index"
                    appendInlineContent(id, ":${part.name}:")
                    inline[id] = androidx.compose.foundation.text.InlineTextContent(
                        androidx.compose.ui.text.Placeholder(
                            width = emojiEm.em,
                            height = emojiEm.em,
                            placeholderVerticalAlign = androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter
                        )
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(part.url).build(),
                            imageLoader = imageLoader,
                            contentDescription = part.name,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                is ContentParser.Part.UserMention -> withStyle(
                    SpanStyle(color = colors.primary, background = colors.primaryContainer.copy(alpha = 0.6f))
                ) { append("@${part.displayName}") }

                is ContentParser.Part.RoleMention -> withStyle(SpanStyle(color = colors.tertiary)) {
                    append("@${part.roleName}")
                }

                is ContentParser.Part.ChannelMention -> withStyle(SpanStyle(color = colors.secondary)) {
                    append("#${part.channelName}")
                }

                is ContentParser.Part.Timestamp -> withStyle(
                    SpanStyle(background = colors.surfaceContainerHigh)
                ) { append(com.dihcord.app.api.DiscordTimestamp.format(part.epochSeconds, part.style)) }

                is ContentParser.Part.Link -> withLink(
                    androidx.compose.ui.text.LinkAnnotation.Url(
                        part.url,
                        androidx.compose.ui.text.TextLinkStyles(
                            style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                        )
                    )
                ) { append(part.url) }
            }
        }
    }
    Text(text = text, style = baseStyle, inlineContent = inline, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun MessageContent(
    content: String,
    imageLoader: ImageLoader,
    context: Context,
    userNames: Map<String, String> = emptyMap(),
    roleNames: Map<String, String> = emptyMap(),
    channelNames: Map<String, String> = emptyMap(),
    spoilerRevealOnTap: Boolean = true
) {
    val lines = remember(content) { content.split("\n") }
    val isOnlyEmoji = remember(content) { isOnlyEmojis(content) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { line ->
            val trimmed = line.trimStart()
            val headingLevel = when {
                trimmed.startsWith("### ") -> 3
                trimmed.startsWith("## ") -> 2
                trimmed.startsWith("# ") -> 1
                else -> 0
            }
            val isSubtext = headingLevel == 0 && trimmed.startsWith("-#")
            val cleanLine = when {
                headingLevel > 0 -> trimmed.removePrefix("### ").removePrefix("## ")
                    .removePrefix("# ").trimStart()

                isSubtext -> trimmed.removePrefix("-#").trimStart()
                else -> line
            }
            val parts = remember(cleanLine, userNames, roleNames, channelNames) {
                ContentParser.parse(cleanLine, userNames, roleNames, channelNames)
            }

            val hasSpoiler = remember(parts) {
                parts.any { p -> p is ContentParser.Part.PlainText && ContentParser.parseMarkdown(p.text).any { it.spoiler } }
            }
            if (!hasSpoiler) {
                InlineMessageLine(
                    parts = parts,
                    headingLevel = headingLevel,
                    isSubtext = isSubtext,
                    isOnlyEmoji = isOnlyEmoji,
                    imageLoader = imageLoader
                )
            } else {
                // Spoilers need their own tappable element, so lines containing one keep the piecewise layout.
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    parts.forEach { part ->
                        when (part) {
                            is ContentParser.Part.PlainText -> {
                                val spans = ContentParser.parseMarkdown(
                                    part.text,
                                    subtext = isSubtext,
                                    headingLevel = headingLevel
                                )
                                spans.forEach { span ->
                                    if (span.spoiler) {
                                        SpoilerText(span.text, spoilerRevealOnTap)
                                    } else {
                                        val fontSize = when (span.headingLevel) {
                                            1 -> 18.sp
                                            2 -> 15.sp
                                            3 -> 13.sp
                                            else -> if (span.subtext) 10.sp else androidx.compose.ui.unit.TextUnit.Unspecified
                                        }
                                        val fontWeight =
                                            if (span.headingLevel > 0 || span.bold) androidx.compose.ui.text.font.FontWeight.Bold else null
                                        val fontStyle =
                                            if (span.italic) androidx.compose.ui.text.font.FontStyle.Italic else null
                                        val textColor = when {
                                            span.headingLevel > 0 -> MaterialTheme.colorScheme.onSurface
                                            span.subtext -> MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                alpha = 0.7f
                                            )

                                            else -> androidx.compose.ui.graphics.Color.Unspecified
                                        }

                                        val annotated = buildAnnotatedString {
                                            val style = SpanStyle(
                                                fontWeight = fontWeight,
                                                fontStyle = fontStyle,
                                                textDecoration = markdownDecoration(span),
                                                background = if (span.code)
                                                    MaterialTheme.colorScheme.surfaceContainer
                                                else androidx.compose.ui.graphics.Color.Unspecified,
                                                fontFamily = if (span.code)
                                                    androidx.compose.ui.text.font.FontFamily.Monospace
                                                else null,
                                                fontSize = fontSize,
                                                color = textColor
                                            )
                                            withStyle(style) { append(span.text) }
                                        }
                                        val textStyle = when {
                                            span.headingLevel == 1 -> MaterialTheme.typography.titleMedium.copy(
                                                fontSize = 18.sp,
                                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                            )

                                            span.headingLevel == 2 -> MaterialTheme.typography.titleSmall.copy(
                                                fontSize = 15.sp,
                                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                            )

                                            span.headingLevel == 3 -> MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 13.sp,
                                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                            )

                                            span.subtext -> MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                    alpha = 0.7f
                                                )
                                            )

                                            isOnlyEmoji -> MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 28.sp,
                                                lineHeight = 32.sp
                                            )

                                            else -> MaterialTheme.typography.bodySmall
                                        }
                                        Text(text = annotated, style = textStyle)
                                    }
                                }
                            }

                            is ContentParser.Part.CustomEmoji -> {
                                val emojiSize =
                                    if (isOnlyEmoji) 36.dp else if (isSubtext) 14.dp else 18.dp
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(part.url).crossfade(true).build(),
                                    imageLoader = imageLoader,
                                    contentDescription = part.name,
                                    modifier = Modifier.size(emojiSize)
                                )
                            }

                            is ContentParser.Part.UserMention -> {
                                val annotated = buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            color = MaterialTheme.colorScheme.primary,
                                            background = MaterialTheme.colorScheme.primaryContainer,
                                            fontSize = if (isSubtext) 10.sp else androidx.compose.ui.unit.TextUnit.Unspecified
                                        )
                                    ) { append("@${part.displayName}") }
                                }
                                Text(text = annotated, style = MaterialTheme.typography.bodySmall)
                            }

                            is ContentParser.Part.RoleMention -> {
                                val annotated = buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            color = MaterialTheme.colorScheme.tertiary,
                                            fontSize = if (isSubtext) 10.sp else androidx.compose.ui.unit.TextUnit.Unspecified
                                        )
                                    ) {
                                        append("@${part.roleName}")
                                    }
                                }
                                Text(text = annotated, style = MaterialTheme.typography.bodySmall)
                            }

                            is ContentParser.Part.ChannelMention -> {
                                val annotated = buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            color = MaterialTheme.colorScheme.secondary,
                                            fontSize = if (isSubtext) 10.sp else androidx.compose.ui.unit.TextUnit.Unspecified
                                        )
                                    ) {
                                        append("#${part.channelName}")
                                    }
                                }
                                Text(text = annotated, style = MaterialTheme.typography.bodySmall)
                            }

                            is ContentParser.Part.Link -> {
                                val annotated = buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            color = secondAccent(),
                                            textDecoration = TextDecoration.Underline,
                                            fontSize = if (isSubtext) 10.sp else androidx.compose.ui.unit.TextUnit.Unspecified
                                        )
                                    ) { append(part.url) }
                                }
                                // Through the app's link handler: Discord links open in the app, others on the phone.
                                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                                Text(
                                    text = annotated,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.clickable { runCatching { uriHandler.openUri(part.url) } }
                                )
                            }

                            is ContentParser.Part.Timestamp -> Text(
                                com.dihcord.app.api.DiscordTimestamp.format(part.epochSeconds, part.style),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun ReactionChip(
    reaction: Reaction,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val bgColor = when {
        reaction.me || reaction.meBurst -> secondAccentContainer()
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    }

    Box(
        modifier = Modifier
            .height(22.dp)
            .background(color = bgColor, shape = RoundedCornerShape(11.dp))
            .then(
                if (reaction.meBurst) Modifier.border(
                    1.dp,
                    Color(0xFFFEE75C),
                    RoundedCornerShape(11.dp)
                ) else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val imgUrl = reaction.emoji.imageUrl
            if (imgUrl != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(imgUrl).crossfade(true).build(),
                    imageLoader = imageLoader,
                    contentDescription = reaction.emoji.name,
                    modifier = Modifier.size(14.dp)
                )
            } else {
                Text(
                    text = reaction.emoji.name,
                    fontSize = 13.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Default,
                    lineHeight = 14.sp,
                    modifier = Modifier.wrapContentSize()
                )
            }
            Text(
                text = reaction.count.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun MediaImage(
    url: String,
    contentDesc: String,
    imageLoader: ImageLoader,
    size: Dp = 120.dp,
    /** Marked as a spoiler by the sender: not even loaded until tapped. */
    spoiler: Boolean = false,
    /** The picture's own size, when known. */
    width: Int? = null,
    height: Int? = null,
) {
    var revealed by rememberSaveable(url) { mutableStateOf(false) }
    if (spoiler && !revealed) {
        SpoilerPlaceholder(Modifier.padding(top = 2.dp).size(size), "Spoiler") { revealed = true }
        return
    }
    ChatPicture(url, url, width, height, size, contentDesc, imageLoader, Modifier.padding(top = 2.dp).size(size))
}

/**
 * A picture in the chat; a tap opens it full screen. Shows [url], the original - or in lite mode a copy the size it is
 * drawn at ([box]), which Discord makes from [proxyUrl]. Saving always saves the original.
 */
@Composable
private fun ChatPicture(
    url: String,
    proxyUrl: String?,
    width: Int?,
    height: Int?,
    box: Dp,
    contentDesc: String,
    imageLoader: ImageLoader,
    modifier: Modifier,
) {
    var viewing by remember { mutableStateOf(false) }
    // Should a copy ever fail to load, the original still does.
    var copyFailed by remember(url) { mutableStateOf(false) }
    fun sized(maxPx: Int): String =
        if (Perf.lite && !copyFailed && proxyUrl != null) MediaSize.fit(proxyUrl, width, height, maxPx) else url

    val shown = sized(with(LocalDensity.current) { box.roundToPx() })
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(shown).crossfade(true).build(),
        imageLoader = imageLoader,
        contentDescription = contentDesc,
        contentScale = ContentScale.Fit,
        onError = { if (shown != url) copyFailed = true },
        modifier = modifier.clickable { viewing = true }
    )
    if (viewing) {
        ImageViewer(
            sized(MediaSize.VIEWER_PX), contentDesc, imageLoader,
            saveUrl = url, previewUrl = shown.takeIf { it != url }
        ) { viewing = false }
    }
}

/** Strikethrough and/or underline for a markdown span (null when neither). */
internal fun markdownDecoration(span: ContentParser.MarkdownSpan): TextDecoration? {
    val parts = listOfNotNull(
        TextDecoration.LineThrough.takeIf { span.strikethrough },
        TextDecoration.Underline.takeIf { span.underline },
    )
    return if (parts.isEmpty()) null else TextDecoration.combine(parts)
}

/** Inline markdown (bold, italic, underline, strikethrough, code) for one-line labels such as embed titles and field names. */
private fun inlineMarkdown(text: String): androidx.compose.ui.text.AnnotatedString = buildAnnotatedString {
    ContentParser.parseMarkdown(text).forEach { span ->
        withStyle(
            SpanStyle(
                fontWeight = if (span.bold) androidx.compose.ui.text.font.FontWeight.Bold else null,
                fontStyle = if (span.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                textDecoration = markdownDecoration(span),
                fontFamily = if (span.code) androidx.compose.ui.text.font.FontFamily.Monospace else null,
            )
        ) { append(span.text) }
    }
}

@Composable
private fun EmbedCard(embed: Embed, imageLoader: ImageLoader) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(6.dp)
    )
    {
        if (!embed.authorName.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 2.dp)
            ) {
                if (!embed.authorIconUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(embed.authorIconUrl).crossfade(true).build(),
                        imageLoader = imageLoader,
                        contentDescription = "author icon",
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    embed.authorName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        embed.title?.let { titleText ->
            if (!embed.url.isNullOrBlank()) {
                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                Text(
                    inlineMarkdown(titleText),
                    style = MaterialTheme.typography.labelSmall.copy(color = secondAccent()),
                    modifier = Modifier.clickable { runCatching { uriHandler.openUri(embed.url) } }
                )
            } else {
                Text(
                    inlineMarkdown(titleText),
                    style = MaterialTheme.typography.labelSmall,
                    color = secondAccent()
                )
            }
        }

        embed.description?.let { descText ->
            Spacer(Modifier.height(2.dp))
            // Embed descriptions support the same markdown, emoji and mentions as messages.
            MessageContent(content = descText, imageLoader = imageLoader, context = context)
        }

        if (embed.fields.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            embed.fields.forEach { field ->
                Column(modifier = Modifier.padding(vertical = 1.dp)) {
                    Text(
                        inlineMarkdown(field.name),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MessageContent(content = field.value, imageLoader = imageLoader, context = context)
                }
            }
        }

        embed.displayImageUrl?.let { imgUrl ->
            Spacer(Modifier.height(4.dp))
            ChatPicture(
                imgUrl, embed.displayImageProxyUrl, embed.displayImageWidth, embed.displayImageHeight, 160.dp,
                embed.title ?: "embed image", imageLoader,
                Modifier.fillMaxWidth().heightIn(max = 120.dp).clip(RoundedCornerShape(4.dp))
            )
        }

        if (!embed.footerText.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!embed.footerIconUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(embed.footerIconUrl).crossfade(true).build(),
                        imageLoader = imageLoader,
                        contentDescription = "footer icon",
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    embed.footerText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** [content], or a cover in its place until tapped when the sender marked it as a spoiler. */
@Composable
private fun SpoilerCover(
    spoiler: Boolean,
    key: String,
    coverModifier: Modifier,
    label: String = "Spoiler",
    content: @Composable () -> Unit,
) {
    var revealed by rememberSaveable(key) { mutableStateOf(false) }
    if (spoiler && !revealed) SpoilerPlaceholder(coverModifier, label) { revealed = true } else content()
}

@Composable
private fun SpoilerPlaceholder(modifier: Modifier, label: String, onReveal: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = "Show", onClick = onReveal),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(painterResource(R.drawable.hide), contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
            Text(label.uppercase(), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

/** A file that isn't a picture, video or audio: its name and size; tapping opens it like a link (on the phone). */
@Composable
private fun FileAttachment(att: Attachment) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    Row(
        modifier = Modifier
            .padding(top = 2.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = "Open") { runCatching { uriHandler.openUri(att.url) } }
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            painterResource(R.drawable.file), contentDescription = null,
            tint = secondAccent(), modifier = Modifier.size(16.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(
                if (att.isSpoiler) "Spoiler file" else att.displayName,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis
            )
            att.sizeLabel?.let {
                Text(it, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun VideoAttachment(att: Attachment, imageLoader: ImageLoader) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .padding(top = 2.dp)
            .widthIn(max = 140.dp)
            .heightIn(max = 100.dp)
            .clickable {
                runCatching {
                    val urlUri = att.url.toUri()
                    val intent = Intent(Intent.ACTION_VIEW, urlUri)
                        .setDataAndType(urlUri, att.contentType ?: "video/*")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            }
    ) {
        // A still frame from Discord's proxy. Loading the video's own address as a picture would download the
        // whole video only to fail to draw it.
        val posterPx = with(LocalDensity.current) { 140.dp.roundToPx() }
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(remember(att, posterPx) { MediaSize.poster(att.proxyUrl, att.width, att.height, posterPx) })
                .crossfade(true)
                .build(),
            imageLoader = imageLoader,
            contentDescription = att.filename,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .widthIn(max = 140.dp)
                .heightIn(max = 100.dp)
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.play),
                contentDescription = "play",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
    Text(
        text = att.displayName,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1
    )
}

@Composable
private fun AudioAttachment(att: Attachment) {
    var isPlaying by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun releasePlayer() {
        mediaPlayer?.let { mp -> runCatching { mp.release() } }
        mediaPlayer = null
        isPlaying = false
        preparing = false
    }

    fun fail() {
        releasePlayer()
        failed = true
    }

    DisposableEffect(att.url) {
        onDispose { releasePlayer() }
    }
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            val mp = mediaPlayer
            if (mp != null) runCatching {
                if (mp.isPlaying) {
                    val dur = mp.duration
                    if (dur > 0) progress = mp.currentPosition.toFloat() / dur.toFloat()
                }
            }
            delay(300)
        }
    }

    fun togglePlayback() {
        val existing = mediaPlayer
        when {
            isPlaying -> {
                runCatching { existing?.pause() }
                isPlaying = false
            }

            existing != null -> {
                if (runCatching { existing.start() }.isSuccess) isPlaying = true else fail()
            }

            else -> {
                // Prepare asynchronously: a synchronous prepare() of a network URL blocks the main thread (ANR).
                failed = false
                preparing = true
                val mp = MediaPlayer()
                mediaPlayer = mp
                mp.setOnPreparedListener { p ->
                    if (mediaPlayer === p) {
                        preparing = false
                        if (runCatching { p.start() }.isSuccess) isPlaying = true else fail()
                    }
                }
                mp.setOnCompletionListener {
                    isPlaying = false
                    progress = 0f
                }
                mp.setOnErrorListener { p, _, _ ->
                    if (mediaPlayer === p) fail() else runCatching { p.release() }
                    true
                }
                try {
                    mp.setDataSource(att.url)
                    mp.prepareAsync()
                } catch (_: Exception) {
                    fail()
                }
            }
        }
    }

    Column(modifier = Modifier.padding(top = 2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.surfaceContainer,
                    RoundedCornerShape(8.dp)
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                painter = painterResource(id = if (isPlaying) R.drawable.pause else R.drawable.play),
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(24.dp)
                    .clickable(enabled = !preparing) { togglePlayback() }
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        failed -> "Can't play audio"
                        preparing -> "Loading…"
                        else -> att.filename
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }
        }
    }
}


@Composable
private fun DiscordAvatarWithDecoration(
    user: com.dihcord.app.api.DiscordUser,
    imageLoader: ImageLoader,
    size: Dp,
    guildId: String? = null,
    guildMemberCache: Map<String, GuildMember?> = emptyMap(),
    onClick: () -> Unit = {}
) {
    val memberKey = if (guildId != null) "$guildId:${user.id}" else ""
    val member = if (guildId != null) guildMemberCache[memberKey] else null
    val avatarUrl = if (guildId != null && member?.avatarHash != null) member.avatarUrl(
        guildId,
        32
    ) else user.avatarUrl(32)
    val decorUrl = if (Perf.lite) null else member?.avatarDecorationUrl() ?: user.avatarDecorationUrl()
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .pointerInput(onClick) {
                detectTapGestures(
                    onTap = { onClick() }
                )
            }
    ) {
        DiscordAvatar(
            url = avatarUrl,
            displayName = user.displayName,
            imageLoader = imageLoader,
            size = size
        )
        if (decorUrl != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(decorUrl).crossfade(false).build(),
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size * 1.4f)
            )
        }
    }
}

@Composable
private fun DiscordAvatar(url: String?, displayName: String, imageLoader: ImageLoader, size: Dp) {
    val initial = displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    // Picture-less people each get their own colour, so a busy chat isn't a wall of blurple.
    val blurple = avatarColor(displayName)

    if (url == null) {
        Box(
            modifier = Modifier
                .size(size)
                .background(color = blurple, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                style = MaterialTheme.typography.labelSmall,
                color = androidx.compose.ui.graphics.Color.White,
                fontSize = (size.value * 0.45f).sp
            )
        }
    } else {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(url)
                .crossfade(true)
                .build(),
            imageLoader = imageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape),
            error = {
                Box(
                    modifier = Modifier
                        .size(size)
                        .background(color = blurple, shape = CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.White,
                        fontSize = (size.value * 0.45f).sp
                    )
                }
            }
        )
    }
}

/**
 * A poll: tap an answer to vote (tap again to take it back), long-press one to see who chose it. Results show
 * once you've voted or the poll has ended, like Discord, or earlier with "Show results"; [onVote] null makes it
 * read-only.
 */
@Composable
internal fun PollCard(poll: Poll, onVote: ((Int) -> Unit)?, onVoters: ((PollAnswer) -> Unit)? = null) {
    val closed = poll.isClosed()
    var peek by remember { mutableStateOf(false) }
    val showResults = closed || poll.iVoted || peek
    val total = poll.totalVotes
    val leaders = if (showResults) poll.leaders else emptySet()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(poll.question, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        if (!closed) {
            Text(
                if (poll.multiselect) "Pick one or more" else "Pick one",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        poll.answers.forEach { a ->
            val fraction = if (showResults && total > 0) a.count.toFloat() / total else 0f
            val shownFraction by animateFloatAsState(fraction, label = "pollBar")
            val canTap = onVote != null && !closed
            val leading = a.id in leaders
            // The winner of a finished poll stands out; while it runs, your own pick does.
            val strong = if (closed) leading else a.meVoted
            val shape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .then(if (a.meVoted) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
                    .combinedClickable(
                        enabled = canTap || (onVoters != null && showResults),
                        onClickLabel = if (a.meVoted) "Remove vote" else "Vote",
                        onLongClickLabel = "See who voted",
                        onLongClick = if (onVoters != null && showResults) ({ onVoters(a) }) else null,
                        onClick = { if (canTap) onVote?.invoke(a.id) }
                    )
            ) {
                if (shownFraction > 0f) {
                    Box(Modifier.matchParentSize()) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(shownFraction)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (strong) 0.4f else 0.2f))
                        )
                    }
                }
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val emoji = a.emoji
                    if (emoji?.imageUrl != null) {
                        AsyncImage(model = emoji.imageUrl, contentDescription = emoji.name, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                    } else if (emoji != null) {
                        Text(emoji.name, fontSize = 12.sp)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        a.text,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (strong) FontWeight.SemiBold else null,
                        modifier = Modifier.weight(1f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (a.meVoted) {
                        Icon(
                            painterResource(R.drawable.check),
                            contentDescription = "Your vote",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp).size(12.dp)
                        )
                    }
                    if (showResults) {
                        Column(Modifier.padding(start = 4.dp), horizontalAlignment = Alignment.End) {
                            Text(
                                "${poll.percentOf(a)}%",
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                                fontWeight = if (strong) FontWeight.SemiBold else null,
                                color = if (strong) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                a.count.toString(),
                                fontSize = 9.sp,
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        val footer = buildString {
            append(if (total == 1) "1 vote" else "$total votes")
            append(" \u00B7 ")
            append(
                when {
                    closed -> "Final results"
                    else -> poll.expiryMillis?.let { pollTimeLeft(it - System.currentTimeMillis()) } ?: "Open"
                }
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                footer,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            // Before voting the results are hidden, as in Discord; this peeks without casting a vote.
            if (!closed && !poll.iVoted && total > 0) {
                Text(
                    if (peek) "Hide" else "Results",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { peek = !peek }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
    }
}

private fun pollTimeLeft(ms: Long): String {
    val mins = ms / 60_000
    return when {
        mins < 1 -> "ends soon"
        mins < 60 -> "${mins}m left"
        mins < 48 * 60 -> "${mins / 60}h left"
        else -> "${mins / (24 * 60)}d left"
    }
}


/** The red "New" line above the first message the user hasn't read, as in Discord. */
@Composable
private fun NewMessagesLine() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(DiscordColors.Mention))
        Text("NEW", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = DiscordColors.Mention)
    }
}


/** A message Discord wrote itself (a join, a pin, a boost, a finished poll): one quiet line, no bubble. */
@Composable
private fun SystemMessageLine(
    text: String,
    type: Int,
    highlighted: Boolean,
    onClick: (() -> Unit)?,
    onLongPress: () -> Unit,
) {
    val icon = when (type) {
        6 -> R.drawable.pin
        1, 2, 7 -> R.drawable.person_add
        3 -> R.drawable.call
        18 -> R.drawable.chat
        46 -> R.drawable.check
        else -> R.drawable.announce
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
            .combinedClickable(onClick = { onClick?.invoke() }, onLongClick = onLongPress)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Discord's typing indicator: three dots that bounce in turn, then who is typing with the names in bold. A lone
 * typist's custom indicator ([style]) replaces the dots with their emoji and "typing" with their word.
 * In lite mode nothing moves.
 */
@Composable
internal fun TypingIndicator(names: List<String>, style: TypingStyle? = null, imageLoader: ImageLoader? = null) {
    val custom = style?.takeIf { names.size == 1 }
    val emojis = custom?.emojis.orEmpty()
    val animation = custom?.animation ?: TypingStyle.Animation.NONE
    val moving = !Perf.lite && (emojis.isEmpty() || animation != TypingStyle.Animation.NONE)
    // One cycle, 0..1. The emoji animations run at Discord's pace: 1.31 s, the ring a little slower.
    val phase = if (!moving) null else rememberInfiniteTransition(label = "typing").animateFloat(
        initialValue = 0f, targetValue = 1f, label = "typingPhase",
        animationSpec = infiniteRepeatable(
            tween(if (emojis.isEmpty()) 1200 else if (animation == TypingStyle.Animation.RING) 1610 else 1310, easing = LinearEasing)
        )
    )
    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (emojis.isEmpty()) {
            Canvas(Modifier.size(width = 18.dp, height = 8.dp)) {
                val r = 2.dp.toPx()
                for (i in 0..2) {
                    // Each dot takes its turn in the first part of the cycle: it rises, brightens and comes back.
                    val t = phase?.let { ((it.value - i * 0.16f + 1f) % 1f) } ?: 1f
                    val lift = if (t < 0.4f) kotlin.math.sin(t / 0.4f * Math.PI).toFloat() else 0f
                    drawCircle(
                        color = dotColor.copy(alpha = 0.45f + 0.55f * lift),
                        radius = r * (1f + 0.2f * lift),
                        center = androidx.compose.ui.geometry.Offset(r * 1.3f + i * 6.dp.toPx(), size.height / 2 - lift * 1.5.dp.toPx())
                    )
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                emojis.forEachIndexed { i, emoji ->
                    val motion = Modifier.graphicsLayer {
                        // Each emoji starts a quarter of a cycle after the one before it.
                        val t = phase?.let { ((it.value - i * 0.245f + 1f) % 1f) } ?: return@graphicsLayer
                        // Up in the first 40% of the cycle, then at rest.
                        val bump = if (t < 0.4f) kotlin.math.sin(t / 0.4f * Math.PI).toFloat() else 0f
                        when (animation) {
                            TypingStyle.Animation.PULSE -> { scaleX = 1f + 0.16f * bump; scaleY = scaleX }
                            TypingStyle.Animation.WAVE -> translationY = -2.dp.toPx() * bump
                            TypingStyle.Animation.RING -> {
                                val angle = t * 2 * Math.PI
                                translationX = (kotlin.math.cos(angle) * 1.dp.toPx()).toFloat()
                                translationY = (-kotlin.math.sin(angle) * 1.dp.toPx()).toFloat() - 1.dp.toPx()
                            }
                            TypingStyle.Animation.NONE -> {}
                        }
                    }
                    val url = emoji.imageUrl
                    if (url != null) {
                        AsyncImage(
                            model = url.replace("size=16", "size=48"),
                            imageLoader = imageLoader ?: LocalContext.current.imageLoader,
                            contentDescription = emoji.name,
                            modifier = Modifier.size(14.dp).then(motion)
                        )
                    } else {
                        Text(emoji.name, fontSize = 11.sp, modifier = motion)
                    }
                }
            }
        }
        val verb = custom?.verb ?: "typing"
        val bold = SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text(
            text = buildAnnotatedString {
                when (names.size) {
                    1 -> { withStyle(bold) { append(names[0]) }; append(" is $verb…") }
                    2 -> {
                        withStyle(bold) { append(names[0]) }; append(" and ")
                        withStyle(bold) { append(names[1]) }; append(" are typing…")
                    }
                    3 -> {
                        withStyle(bold) { append(names[0]) }; append(", ")
                        withStyle(bold) { append(names[1]) }; append(" and ")
                        withStyle(bold) { append(names[2]) }; append(" are typing…")
                    }
                    else -> append("Several people are typing…")
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
