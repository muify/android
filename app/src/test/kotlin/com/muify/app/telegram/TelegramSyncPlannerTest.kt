package com.muify.app.telegram

import com.muify.app.model.TelegramChatState
import com.muify.app.model.TelegramSyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramSyncPlannerTest {
    private val chatId = -1001234567890L
    private val chatKey = chatId.toString()
    private val botId = 777L

    private fun chat(
        id: Long = chatId,
        type: String = "supergroup",
        title: String = "Music Club",
        username: String? = null,
    ) = TelegramChat(id = id, type = type, title = title, username = username)

    private fun file(
        id: String = "file",
        unique: String = "unique",
        size: Long = 1_000L,
        name: String? = "Song.mp3",
        mime: String? = "audio/mpeg",
    ) = TelegramFileRef(fileId = id, fileUniqueId = unique, fileSize = size, fileName = name, mimeType = mime)

    private fun audioUpdate(
        updateId: Long,
        date: Long = 2_000L,
        file: TelegramFileRef = file(unique = "u-$updateId"),
        chat: TelegramChat = chat(),
        messageId: Long = updateId,
        channelPost: Boolean = false,
    ) = TelegramUpdate(
        updateId = updateId,
        message = TelegramMessage(
            chat = chat,
            messageId = messageId,
            date = date,
            isChannelPost = channelPost,
            audio = file,
        ),
    )

    private fun textUpdate(
        updateId: Long,
        date: Long,
        chat: TelegramChat = chat(),
    ) = TelegramUpdate(
        updateId = updateId,
        message = TelegramMessage(chat = chat, messageId = updateId, date = date),
    )

    private fun documentUpdate(
        updateId: Long,
        date: Long,
        document: TelegramFileRef,
        chat: TelegramChat = chat(),
        messageId: Long = updateId,
    ) = TelegramUpdate(
        updateId = updateId,
        message = TelegramMessage(chat = chat, messageId = messageId, date = date, document = document),
    )

    private fun memberUpdate(
        updateId: Long,
        date: Long,
        chat: TelegramChat = chat(),
        oldStatus: TelegramChatMemberStatus? = TelegramChatMemberStatus.LEFT,
        newStatus: TelegramChatMemberStatus = TelegramChatMemberStatus.JOINED,
        userId: Long = botId,
    ) = TelegramUpdate(
        updateId = updateId,
        chatMember = TelegramChatMemberEvent(
            chat = chat,
            date = date,
            status = newStatus,
            oldStatus = oldStatus,
            memberUserId = userId,
            memberIsBot = true,
        ),
    )

    private fun stateWithChat(
        joinedAt: Long,
        active: Boolean = true,
        confirmed: Boolean = true,
        lastUpdateId: Long = 0L,
        processed: List<String> = emptyList(),
        id: Long = chatId,
    ) = TelegramSyncState(
        lastUpdateId = lastUpdateId,
        chats = mapOf(
            id.toString() to TelegramChatState(
                chatId = id,
                title = "Music Club",
                type = "supergroup",
                joinedAt = joinedAt,
                joinedAtConfirmed = confirmed,
                active = active,
            ),
        ),
        processedFiles = processed,
    )

    @Test
    fun `join boundary includes equal date and rejects older posts`() {
        val state = stateWithChat(joinedAt = 1_000L)
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(
                audioUpdate(1, date = 999L, file = file(unique = "before")),
                audioUpdate(2, date = 1_000L, file = file(unique = "equal")),
                audioUpdate(3, date = 1_001L, file = file(unique = "after")),
            ),
            botId = botId,
        )
        assertEquals(listOf("equal", "after"), plan.downloads.map { it.dedupeKey })
        assertEquals(1, plan.ignoredBeforeJoin)
        assertEquals(listOf("equal", "after"), plan.state.processedFiles)
        assertEquals(3L, plan.state.lastUpdateId)
        val chatState = plan.state.chats[chatKey]!!
        assertEquals(1_000L, chatState.joinedAt)
        assertTrue(chatState.joinedAtConfirmed)
        assertEquals("https://t.me/c/1234567890/2", plan.downloads.first().messageLink)
        assertEquals("Music Club", plan.downloads.first().chatTitle)
    }

    @Test
    fun `join event sets joinedAt for messages in the same batch`() {
        val freshChat = chat(id = -1009L, title = "Joined Chat")
        val plan = TelegramSyncPlanner.plan(
            current = TelegramSyncState(),
            incoming = listOf(
                memberUpdate(1, 1_000L, chat = freshChat, oldStatus = TelegramChatMemberStatus.LEFT),
                audioUpdate(2, date = 500L, chat = freshChat, file = file(unique = "old")),
                audioUpdate(3, date = 1_000L, chat = freshChat, file = file(unique = "equal")),
                audioUpdate(4, date = 1_001L, chat = freshChat, file = file(unique = "after")),
            ),
            botId = botId,
        )
        assertEquals(listOf("equal", "after"), plan.downloads.map { it.dedupeKey })
        assertEquals(1, plan.ignoredBeforeJoin)
        val chatState = plan.state.chats["-1009"]!!
        assertEquals(1_000L, chatState.joinedAt)
        assertTrue(chatState.joinedAtConfirmed)
        assertTrue(chatState.active)
        assertEquals("Joined Chat", chatState.title)
        assertEquals("https://t.me/c/9/3", plan.downloads.first().messageLink)
    }

    @Test
    fun `leave marks inactive but keeps posts made while the bot was a member`() {
        val leaving = chat(id = -1009L, title = "Leaving")
        val plan = TelegramSyncPlanner.plan(
            current = TelegramSyncState(),
            incoming = listOf(
                memberUpdate(1, 1_000L, chat = leaving, oldStatus = TelegramChatMemberStatus.LEFT),
                audioUpdate(2, date = 1_100L, chat = leaving, file = file(unique = "while-in")),
                memberUpdate(3, 1_200L, chat = leaving, oldStatus = TelegramChatMemberStatus.JOINED, newStatus = TelegramChatMemberStatus.LEFT),
                audioUpdate(4, date = 1_300L, chat = leaving, file = file(unique = "after-leave")),
            ),
            botId = botId,
        )
        assertEquals(listOf("while-in"), plan.downloads.map { it.dedupeKey })
        assertEquals(1, plan.ignoredInactive)
        val chatState = plan.state.chats["-1009"]!!
        assertFalse(chatState.active)
        assertEquals(1_000L, chatState.joinedAt)
        assertTrue(chatState.joinedAtConfirmed)
        assertEquals(1_300L, chatState.lastMessageDate)

        val later = TelegramSyncPlanner.plan(
            current = plan.state,
            incoming = listOf(audioUpdate(5, date = 1_400L, chat = leaving, file = file(unique = "later"))),
            botId = botId,
        )
        assertTrue(later.downloads.isEmpty())
        assertEquals(1, later.ignoredInactive)
        assertFalse(later.state.chats["-1009"]!!.active)
    }

    @Test
    fun `rejoin resets joinedAt and rejects posts before the new join`() {
        val rejoining = chat(id = -1009L, title = "Rejoin")
        val state = TelegramSyncState(
            chats = mapOf(
                "-1009" to TelegramChatState(
                    chatId = -1009L,
                    title = "Rejoin",
                    type = "supergroup",
                    joinedAt = 1_000L,
                    joinedAtConfirmed = true,
                    active = false,
                    lastMessageDate = 1_500L,
                ),
            ),
        )
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(
                memberUpdate(1, 5_000L, chat = rejoining, oldStatus = TelegramChatMemberStatus.LEFT),
                audioUpdate(2, date = 5_000L, chat = rejoining, file = file(unique = "new-join")),
                audioUpdate(3, date = 4_999L, chat = rejoining, file = file(unique = "before-rejoin")),
                audioUpdate(4, date = 5_001L, chat = rejoining, file = file(unique = "after")),
            ),
            botId = botId,
        )
        assertEquals(listOf("new-join", "after"), plan.downloads.map { it.dedupeKey })
        assertEquals(1, plan.ignoredBeforeJoin)
        val chatState = plan.state.chats["-1009"]!!
        assertEquals(5_000L, chatState.joinedAt)
        assertTrue(chatState.joinedAtConfirmed)
        assertTrue(chatState.active)
    }

    @Test
    fun `status promotion preserves the original joinedAt`() {
        val state = stateWithChat(joinedAt = 1_000L)
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(
                memberUpdate(1, 5_000L, oldStatus = TelegramChatMemberStatus.JOINED, newStatus = TelegramChatMemberStatus.JOINED),
                audioUpdate(2, date = 2_000L, file = file(unique = "still-inside")),
            ),
            botId = botId,
        )
        assertEquals(listOf("still-inside"), plan.downloads.map { it.dedupeKey })
        assertEquals(1_000L, plan.state.chats[chatKey]!!.joinedAt)
        assertTrue(plan.state.chats[chatKey]!!.joinedAtConfirmed)
    }

    @Test
    fun `missing joinedAt falls back to the earliest message date in the first batch`() {
        val freshChat = chat(id = -1009L, title = "Fresh")
        val plan = TelegramSyncPlanner.plan(
            current = TelegramSyncState(),
            incoming = listOf(
                textUpdate(1, date = 500L, chat = freshChat),
                audioUpdate(2, date = 600L, chat = freshChat, file = file(unique = "six")),
                audioUpdate(3, date = 550L, chat = freshChat, file = file(unique = "five")),
            ),
            botId = botId,
        )
        assertEquals(listOf("six", "five"), plan.downloads.map { it.dedupeKey })
        val chatState = plan.state.chats["-1009"]!!
        assertEquals(500L, chatState.joinedAt)
        assertFalse(chatState.joinedAtConfirmed)
        assertTrue(chatState.active)
        assertEquals(600L, chatState.lastMessageDate)
        assertEquals(0, plan.ignoredBeforeJoin)

        val legacy = TelegramSyncState(
            chats = mapOf(
                chatKey to TelegramChatState(
                    chatId = chatId,
                    title = "Legacy",
                    type = "supergroup",
                    joinedAt = 0L,
                    joinedAtConfirmed = true,
                    active = true,
                ),
            ),
        )
        val legacyPlan = TelegramSyncPlanner.plan(
            current = legacy,
            incoming = listOf(audioUpdate(1, date = 700L, file = file(unique = "legacy"))),
            botId = botId,
        )
        assertEquals(listOf("legacy"), legacyPlan.downloads.map { it.dedupeKey })
        assertEquals(700L, legacyPlan.state.chats[chatKey]!!.joinedAt)
        assertFalse(legacyPlan.state.chats[chatKey]!!.joinedAtConfirmed)
    }

    @Test
    fun `deduplicates against persisted keys within a batch and by chat message fallback`() {
        val state = stateWithChat(joinedAt = 100L, processed = listOf("seen"))
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(
                audioUpdate(1, date = 200L, file = file(unique = "seen"), messageId = 1),
                audioUpdate(2, date = 200L, file = file(unique = "new"), messageId = 2),
                audioUpdate(3, date = 201L, file = file(unique = "new"), messageId = 3),
                audioUpdate(4, date = 202L, file = file(unique = ""), messageId = 4),
                audioUpdate(5, date = 203L, file = file(unique = "  "), messageId = 4),
            ),
            botId = botId,
        )
        assertEquals(
            listOf("new", "chat:$chatId:message:4"),
            plan.downloads.map { it.dedupeKey },
        )
        assertEquals(3, plan.duplicates)
        assertEquals(
            listOf("seen", "new", "chat:$chatId:message:4"),
            plan.state.processedFiles,
        )
        assertEquals(5L, plan.state.lastUpdateId)
    }

    @Test
    fun `files over the cloud limit are kept pending instead of marked processed`() {
        val state = stateWithChat(joinedAt = 100L)
        val exact = TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(
                audioUpdate(1, date = 200L, file = file(unique = "big", size = exact + 1L)),
                audioUpdate(2, date = 201L, file = file(unique = "exact", size = exact)),
                audioUpdate(3, date = 202L, file = file(unique = "unknown", size = 0L)),
            ),
            botId = botId,
        )
        assertEquals(listOf("exact", "unknown"), plan.downloads.map { it.dedupeKey })
        assertEquals(listOf("big"), plan.pendingLarge.map { it.dedupeKey })
        assertEquals(listOf("exact", "unknown"), plan.state.processedFiles)
        assertEquals(listOf("big"), plan.state.pendingLargeFiles.map { it.dedupeKey })
        assertEquals(3L, plan.state.lastUpdateId)

        // Replaying the same batch does not duplicate the pending entry.
        val replay = TelegramSyncPlanner.plan(plan.state, listOf(
            audioUpdate(1, date = 200L, file = file(unique = "big", size = exact + 1L)),
        ), botId)
        assertTrue(replay.downloads.isEmpty())
        assertTrue(replay.pendingLarge.isEmpty())
        assertEquals(listOf("big"), replay.state.pendingLargeFiles.map { it.dedupeKey })
    }

    @Test
    fun `local Bot API server raises the download limit to 2 GB`() {
        val state = stateWithChat(joinedAt = 100L)
        val cloud = TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES
        val localMax = TelegramServer.MAX_LOCAL_DOWNLOAD_BYTES
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(
                audioUpdate(1, date = 200L, file = file(unique = "big", size = cloud + 1L)),
                audioUpdate(2, date = 201L, file = file(unique = "huge", size = localMax + 1L)),
            ),
            botId = botId,
            maxDownloadBytes = localMax,
        )
        assertEquals(listOf("big"), plan.downloads.map { it.dedupeKey })
        assertEquals(listOf("huge"), plan.pendingLarge.map { it.dedupeKey })
        assertEquals(listOf("big"), plan.state.processedFiles)
        assertEquals(listOf("huge"), plan.state.pendingLargeFiles.map { it.dedupeKey })
    }

    @Test
    fun `pending files round-trip through the persisted model`() {
        val state = stateWithChat(joinedAt = 100L)
        val original = file(unique = "big", size = 99_000_000L, name = "Long Mix.flac", mime = "audio/flac")
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(audioUpdate(7, date = 250L, file = original)),
            botId = botId,
        )
        val pending = plan.state.pendingLargeFiles.single()
        assertEquals("big", pending.dedupeKey)
        assertEquals("Long Mix.flac", pending.fileName)
        assertEquals(99_000_000L, pending.fileSize)
        val restored = pending.toPlannedDownload()
        assertEquals("big", restored.dedupeKey)
        assertEquals(original.fileId, restored.file.fileId)
        assertEquals(original.fileUniqueId, restored.file.fileUniqueId)
        assertEquals(original.fileName, restored.file.fileName)
        assertEquals(original.mimeType, restored.file.mimeType)
        assertEquals("https://t.me/c/1234567890/7", restored.messageLink)
    }

    @Test
    fun `accepts audio messages and audio documents while ignoring other media`() {
        val state = stateWithChat(joinedAt = 100L)
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(
                documentUpdate(1, 200L, file(unique = "pdf", name = "notes.pdf", mime = "application/pdf")),
                documentUpdate(2, 210L, file(unique = "flac", name = "track.flac", mime = "audio/flac")),
                TelegramUpdate(
                    updateId = 3,
                    message = TelegramMessage(chat = chat(), messageId = 3, date = 220L, caption = "photo"),
                ),
                documentUpdate(4, 230L, file(unique = "mp4", name = "clip.mp4", mime = "video/mp4")),
                audioUpdate(5, date = 240L, file = file(unique = "mp3")),
            ),
            botId = botId,
        )
        assertEquals(listOf("flac", "mp3"), plan.downloads.map { it.dedupeKey })
        assertEquals(listOf("flac", "mp3"), plan.state.processedFiles)
        assertEquals(5L, plan.state.lastUpdateId)
        assertEquals(0, plan.ignoredBeforeJoin)
    }

    @Test
    fun `offset advances only to the highest new update and ignores already handled ids`() {
        assertNull(TelegramSyncPlanner.requestOffset(0L))
        assertEquals(2L, TelegramSyncPlanner.requestOffset(1L))
        assertEquals(42L, TelegramSyncPlanner.requestOffset(41L))

        val state = stateWithChat(joinedAt = 100L, lastUpdateId = 10L)
        val incoming = listOf(
            audioUpdate(12, date = 200L, file = file(unique = "u12")),
            audioUpdate(3, date = 200L, file = file(unique = "u3")),
            audioUpdate(9, date = 200L, file = file(unique = "u9")),
            audioUpdate(11, date = 200L, file = file(unique = "u11")),
        )
        val plan = TelegramSyncPlanner.plan(state, incoming, botId)
        assertEquals(listOf("u11", "u12"), plan.downloads.map { it.dedupeKey })
        assertEquals(12L, plan.state.lastUpdateId)
        assertEquals(13L, TelegramSyncPlanner.requestOffset(plan.state.lastUpdateId))

        val replay = TelegramSyncPlanner.plan(plan.state, incoming, botId)
        assertTrue(replay.downloads.isEmpty())
        assertEquals(12L, replay.state.lastUpdateId)
        assertTrue(replay.state.processedFiles.containsAll(listOf("u11", "u12")))

        val unknown = TelegramSyncPlanner.plan(
            plan.state,
            listOf(TelegramUpdate(updateId = 13)),
            botId,
        )
        assertTrue(unknown.downloads.isEmpty())
        assertEquals(13L, unknown.state.lastUpdateId)
        assertEquals(14L, TelegramSyncPlanner.requestOffset(unknown.state.lastUpdateId))
    }

    @Test
    fun `ignores membership events for a different bot when bot id is known`() {
        val foreign = TelegramSyncPlanner.plan(
            current = TelegramSyncState(),
            incoming = listOf(
                memberUpdate(1, 1_000L, chat = chat(id = -1009L), userId = 999L),
            ),
            botId = botId,
        )
        assertTrue(foreign.state.chats.isEmpty())
        assertEquals(1L, foreign.state.lastUpdateId)

        val own = TelegramSyncPlanner.plan(
            current = TelegramSyncState(),
            incoming = listOf(
                memberUpdate(1, 1_000L, chat = chat(id = -1009L), userId = botId),
            ),
            botId = botId,
        )
        val chatState = own.state.chats["-1009"]!!
        assertEquals(1_000L, chatState.joinedAt)
        assertTrue(chatState.joinedAtConfirmed)
    }

    @Test
    fun `processed keys are bounded keeping the newest entries`() {
        val max = TelegramSyncPlanner.MAX_PROCESSED_KEYS
        val old = (1..(max + 5)).map { "old$it" }
        val plan = TelegramSyncPlanner.plan(
            current = stateWithChat(joinedAt = 100L, processed = old),
            incoming = listOf(audioUpdate(1, date = 200L, file = file(unique = "new"))),
            botId = botId,
        )
        assertEquals(max, plan.state.processedFiles.size)
        assertEquals("new", plan.state.processedFiles.last())
        assertEquals("old7", plan.state.processedFiles.first())
        assertFalse(plan.state.processedFiles.contains("old1"))
        assertFalse(plan.state.processedFiles.contains("old6"))
        assertTrue(plan.state.processedFiles.contains("new"))
    }

    @Test
    fun `messages in an inactive chat without a new join event stay ignored`() {
        val state = stateWithChat(joinedAt = 100L, active = false)
        val plan = TelegramSyncPlanner.plan(
            current = state,
            incoming = listOf(audioUpdate(1, date = 200L, file = file(unique = "late"))),
            botId = botId,
        )
        assertTrue(plan.downloads.isEmpty())
        assertEquals(1, plan.ignoredInactive)
        assertNotNull(plan.state.chats[chatKey])
    }
}
