package com.muify.app.telegram

import com.muify.app.model.TelegramChatState
import com.muify.app.model.TelegramPendingFile
import com.muify.app.model.TelegramSyncState

/** A music file selected from a getUpdates batch, to download and import. */
data class TelegramPlannedDownload(
    val dedupeKey: String,
    val chatId: Long,
    val chatTitle: String,
    val chatUsername: String?,
    val messageId: Long,
    val messageDate: Long,
    val file: TelegramFileRef,
    val messageLink: String?,
    val isChannelPost: Boolean = false,
) {
    /** Best name known before getFile; the manager may refine it with the returned file_path. */
    val provisionalName: String get() = TelegramFileNames.safeDisplayName(file)
}

fun TelegramPlannedDownload.toPendingFile(): TelegramPendingFile = TelegramPendingFile(
    dedupeKey = dedupeKey,
    chatId = chatId,
    chatTitle = chatTitle,
    chatUsername = chatUsername.orEmpty(),
    messageId = messageId,
    messageDate = messageDate,
    fileId = file.fileId,
    fileUniqueId = file.fileUniqueId,
    fileSize = file.fileSize,
    fileName = file.fileName.orEmpty(),
    mimeType = file.mimeType.orEmpty(),
    durationSeconds = file.durationSeconds,
    title = file.title.orEmpty(),
    performer = file.performer.orEmpty(),
    messageLink = messageLink.orEmpty(),
    isChannelPost = isChannelPost,
)

fun TelegramPendingFile.toPlannedDownload(): TelegramPlannedDownload = TelegramPlannedDownload(
    dedupeKey = dedupeKey,
    chatId = chatId,
    chatTitle = chatTitle,
    chatUsername = chatUsername.takeIf { it.isNotBlank() },
    messageId = messageId,
    messageDate = messageDate,
    file = TelegramFileRef(
        fileId = fileId,
        fileUniqueId = fileUniqueId,
        fileSize = fileSize,
        fileName = fileName.takeIf { it.isNotBlank() },
        mimeType = mimeType.takeIf { it.isNotBlank() },
        durationSeconds = durationSeconds,
        title = title.takeIf { it.isNotBlank() },
        performer = performer.takeIf { it.isNotBlank() },
    ),
    messageLink = messageLink.takeIf { it.isNotBlank() },
    isChannelPost = isChannelPost,
)

data class TelegramSyncPlan(
    val state: TelegramSyncState,
    val downloads: List<TelegramPlannedDownload> = emptyList(),
    /**
     * Files above the active server's download limit (20 MB cloud / 2 GB local Bot API server).
     * They are persisted in [TelegramSyncState.pendingLargeFiles] instead of being marked
     * processed, so a later sync with a local Bot API server can download them.
     */
    val pendingLarge: List<TelegramPlannedDownload> = emptyList(),
    val duplicates: Int = 0,
    val ignoredBeforeJoin: Int = 0,
    val ignoredInactive: Int = 0,
)

/**
 * Pure batch planner for Telegram sync. Given persisted state and one getUpdates batch it:
 *  - applies my_chat_member join/leave events to record per-chat joinedAt and active state;
 *  - creates chats first seen through messages with a deterministic fallback
 *    joinedAt = earliest message date seen for that chat in this first batch;
 *  - accepts audio only on/after joinedAt (equal included), skipping older posts;
 *  - deduplicates by file_unique_id (or chat/message fallback) and bounds the processed set;
 *  - keeps files above [maxDownloadBytes] in pendingLargeFiles (never marked processed);
 *  - advances lastUpdateId to the highest update in the batch.
 *
 * The caller must only persist [TelegramSyncPlan.state] after every planned download has been
 * handled, so a failed or interrupted batch is retried rather than silently skipped.
 */
object TelegramSyncPlanner {
    const val DEFAULT_UPDATE_LIMIT = 100
    const val MAX_UPDATE_BATCHES_PER_SYNC = 10
    const val MAX_PROCESSED_KEYS = 4_000
    const val MAX_PENDING_LARGE_FILES = 1_000
    const val MAX_TRACKED_CHATS = 300

    /** getUpdates offset for the next call; null/absent on the first sync. */
    fun requestOffset(lastUpdateId: Long): Long? =
        if (lastUpdateId > 0L) lastUpdateId + 1L else null

    fun plan(
        current: TelegramSyncState,
        incoming: List<TelegramUpdate>,
        botId: Long = 0L,
        maxDownloadBytes: Long = TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES,
    ): TelegramSyncPlan {
        val updates = incoming
            .filter { it.updateId > current.lastUpdateId }
            .sortedBy { it.updateId }
        if (updates.isEmpty()) return TelegramSyncPlan(state = current)

        val earliestByChat = HashMap<Long, Long>()
        for (update in updates) {
            val message = update.message ?: continue
            if (message.date <= 0L) continue
            val previous = earliestByChat[message.chat.id]
            if (previous == null || message.date < previous) earliestByChat[message.chat.id] = message.date
        }

        val chats = current.chats.toMutableMap()
        val processed = LinkedHashSet<String>(current.processedFiles.size + 8)
        processed.addAll(current.processedFiles)
        val pending = LinkedHashMap<String, TelegramPendingFile>()
        for (entry in current.pendingLargeFiles) {
            if (entry.dedupeKey.isNotBlank()) pending.putIfAbsent(entry.dedupeKey, entry)
        }
        val downloads = ArrayList<TelegramPlannedDownload>()
        val pendingLarge = ArrayList<TelegramPlannedDownload>()
        var duplicates = 0
        var ignoredBeforeJoin = 0
        var ignoredInactive = 0

        // Process in update_id order (Telegram's ordering): a join before posts sets joinedAt,
        // posts before a later leave are still in the chat window, and leave suppresses later ones.
        for (update in updates) {
            val event = update.chatMember
            if (event != null) {
                if (botId > 0L && event.memberUserId > 0L && event.memberUserId != botId) continue
                val key = event.chat.id.toString()
                val existing = chats[key]
                val base = mergeChat(existing ?: TelegramChatState(chatId = event.chat.id), event.chat)
                val updated = when (event.status) {
                    TelegramChatMemberStatus.JOINED -> {
                        val joinedAt = if (
                            existing != null &&
                            existing.active &&
                            existing.joinedAt > 0L &&
                            event.oldStatus == TelegramChatMemberStatus.JOINED
                        ) {
                            // Promotion/demotion of an existing member keeps the original join date.
                            existing.joinedAt
                        } else {
                            event.date.takeIf { it > 0L } ?: 0L
                        }
                        base.copy(
                            joinedAt = joinedAt,
                            joinedAtConfirmed = joinedAt > 0L,
                            active = true,
                        )
                    }
                    TelegramChatMemberStatus.LEFT -> base.copy(active = false)
                    TelegramChatMemberStatus.OTHER -> base
                }
                chats[key] = updated
                continue
            }

            val message = update.message ?: continue
            if (message.date <= 0L) continue
            val key = message.chat.id.toString()
            val fallbackJoinedAt = earliestByChat[message.chat.id] ?: message.date
            val existing = chats[key]
            val chatState = if (existing == null) {
                TelegramChatState(
                    chatId = message.chat.id,
                    title = message.chat.title.ifBlank { "Telegram chat" },
                    type = message.chat.type,
                    username = message.chat.username.orEmpty(),
                    joinedAt = fallbackJoinedAt,
                    joinedAtConfirmed = false,
                    active = true,
                    lastMessageDate = message.date,
                )
            } else {
                val merged = mergeChat(existing, message.chat).copy(
                    lastMessageDate = maxOf(existing.lastMessageDate, message.date),
                )
                if (merged.joinedAt <= 0L) {
                    // Chat first discovered through messages (join event missing): use the earliest
                    // message date seen for the chat so the first batch is imported deterministically.
                    merged.copy(
                        joinedAt = fallbackJoinedAt,
                        joinedAtConfirmed = false,
                    )
                } else {
                    merged
                }
            }
            chats[key] = chatState

            if (!chatState.active) {
                ignoredInactive++
                continue
            }
            if (chatState.joinedAt <= 0L || message.date < chatState.joinedAt) {
                ignoredBeforeJoin++
                continue
            }
            val file = TelegramFilePolicy.eligibleAudio(message) ?: continue
            val dedupeKey = TelegramDedupe.key(message, file)
            if (processed.contains(dedupeKey) || pending.containsKey(dedupeKey)) {
                duplicates++
                continue
            }
            val planned = TelegramPlannedDownload(
                dedupeKey = dedupeKey,
                chatId = message.chat.id,
                chatTitle = chatState.title.ifBlank { "Telegram" },
                chatUsername = message.chat.username?.takeIf { it.isNotBlank() } ?: chatState.username.takeIf { it.isNotBlank() },
                messageId = message.messageId,
                messageDate = message.date,
                file = file,
                messageLink = TelegramLinks.messageUrl(message.chat, message.messageId),
                isChannelPost = message.isChannelPost,
            )
            if (file.fileSize > maxDownloadBytes) {
                pending[dedupeKey] = planned.toPendingFile()
                pendingLarge += planned
            } else {
                processed.add(dedupeKey)
                downloads += planned
            }
        }

        val boundedChats = trimChats(chats)
        val boundedProcessed = if (processed.size > MAX_PROCESSED_KEYS) {
            processed.toList().takeLast(MAX_PROCESSED_KEYS)
        } else {
            processed.toList()
        }
        val boundedPending = if (pending.size > MAX_PENDING_LARGE_FILES) {
            pending.values.toList().takeLast(MAX_PENDING_LARGE_FILES)
        } else {
            pending.values.toList()
        }
        return TelegramSyncPlan(
            state = current.copy(
                lastUpdateId = updates.maxOf { it.updateId },
                chats = boundedChats,
                processedFiles = boundedProcessed,
                pendingLargeFiles = boundedPending,
            ),
            downloads = downloads,
            pendingLarge = pendingLarge,
            duplicates = duplicates,
            ignoredBeforeJoin = ignoredBeforeJoin,
            ignoredInactive = ignoredInactive,
        )
    }

    private fun mergeChat(base: TelegramChatState, chat: TelegramChat): TelegramChatState {
        val realTitle = chat.title.trim().takeIf { it.isNotBlank() && it != "Telegram chat" }
        return base.copy(
            chatId = chat.id,
            title = realTitle ?: base.title.ifBlank { chat.title.ifBlank { "Telegram chat" } },
            type = chat.type.ifBlank { base.type },
            username = chat.username?.takeIf { it.isNotBlank() } ?: base.username,
        )
    }

    private fun trimChats(chats: Map<String, TelegramChatState>): Map<String, TelegramChatState> {
        if (chats.size <= MAX_TRACKED_CHATS) return chats
        return chats.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, TelegramChatState>> { it.value.active }
                    .thenByDescending { maxOf(it.value.lastMessageDate, it.value.joinedAt) },
            )
            .take(MAX_TRACKED_CHATS)
            .associate { it.key to it.value }
    }
}
