// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared student UI primitives, #475).
// Contributors: OpenAI Codex (group chat UI and Figma avatar colors, #236 and #238; neutral
// deleted author label, #241); Claude (Opus 5.5, Anthropic) (moved here from GroupChatScreen.kt to
// share them with the one-to-one chat, #431; their tags moved here, from the #519 review; the
// timeline without sender names and with its own empty state, for the one-to-one chat, #431; the
// unsent placeholder and Unsend's menu on the student's own messages, #436).
// Contributors: Claude (Opus 5.5, Anthropic) (pending and Not sent messages, from #640's Figma
// section 31, #642).
// Contributors: Claude (Opus 5.5, Anthropic) (the sync note below the offline banner, #643).
package com.polysocial.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.model.chat.DELETED_MESSAGE_SENDER
import com.polysocial.model.chat.Message
import com.polysocial.model.chat.OutboxMessage
import com.polysocial.model.chat.OutboxStatus
import com.polysocial.model.chat.isUnsent
import com.polysocial.ui.common.ActionMenu
import com.polysocial.ui.common.ActionMenuItem
import com.polysocial.ui.common.OfflineBanner
import com.polysocial.ui.common.studentInitials
import com.polysocial.ui.group.GroupMember
import com.polysocial.ui.group.MemberAvatar
import com.polysocial.ui.group.OTHERS_COLORS
import com.polysocial.ui.theme.Accent
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Ink3
import com.polysocial.ui.theme.Surface
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Tags of the parts every chat shares (#519 review): its timeline, offline banner and composer, in
 * a group chat (#238) as in a one-to-one chat (#431).
 */
internal object ChatTags {
  const val INPUT = "chat_input"
  const val SEND = "chat_send"
  const val RETRY_SEND = "chat_retry_send"
  const val OFFLINE = "chat_offline"
  const val TIMELINE = "chat_timeline"
  const val SYNC_NOTE = "chat_sync_note"

  /** The state under the student's own message [id] while it isn't stored (#642). */
  fun state(id: String) = "chat_message_state_$id"

  /** Try again on the Not sent message [id]. */
  fun retryNotSent(id: String) = "chat_not_sent_retry_$id"

  /** Delete on the Not sent message [id]. */
  fun deleteNotSent(id: String) = "chat_not_sent_delete_$id"
}

/**
 * "Changes waiting to sync" (#643, Figma section 31): shown below the offline banner, or where it
 * would be when online, while [ChatSyncViewModel.waitingToSync].
 */
@Composable
internal fun SyncNote(modifier: Modifier = Modifier) {
  Text(
      stringResource(R.string.chat_sync_note),
      modifier.testTag(ChatTags.SYNC_NOTE),
      color = Ink3,
      style = MaterialTheme.typography.labelMedium,
  )
}

/** How one of the student's own messages looks while it isn't stored on the server (#642). */
private enum class Delivery {
  STORED,
  SENDING,
  WAITING,
  NOT_SENT,
}

/**
 * A chat's messages in the server's order, with a day label where the day changes, and the draft
 * being sent at the end. [members] name and color the other senders; a deleted author gets the
 * neutral label (#241). Without [showSenders] (a one-to-one chat, whose header names the friend),
 * the other student's bubbles have no name or avatar. [empty] shows while there is no message.
 *
 * An unsent message ([Message.isUnsent]) shows "This message was deleted" in place, at its time and
 * on its sender's side. With [onUnsend], a long press on one of the student's own stored messages
 * that isn't unsent opens a menu with Unsend, which calls it (#436); without, there is no menu.
 *
 * The student's own message that this device hasn't stored on the server yet shows Sending…, or
 * Waiting for connection while [offline] (#642). [queued] are the outbox's messages the history
 * doesn't show, after it: pending ones the same way, and Not sent ones outlined, with Try again
 * ([onRetryQueued]) and Delete ([onDeleteQueued]). Without [onRetryQueued] (a chat the student can
 * no longer write in), a Not sent message offers Delete only. The offline banner says
 * [offlineText].
 *
 * With [waitingToSync], the sync note shows below the offline banner, or at the top when online
 * (#643).
 */
@Composable
internal fun ChatTimeline(
    messages: List<Message>,
    members: List<GroupMember>,
    draft: ChatDraft,
    me: String?,
    today: LocalDate,
    zone: ZoneId,
    offline: Boolean,
    showSenders: Boolean = true,
    empty: @Composable () -> Unit = {
      ChatMessageState(R.string.chat_empty, R.string.chat_empty_body)
    },
    onUnsend: ((Message) -> Unit)? = null,
    queued: List<OutboxMessage> = emptyList(),
    onRetryQueued: ((String) -> Unit)? = null,
    onDeleteQueued: (String) -> Unit = {},
    offlineText: Int = R.string.chat_offline,
    waitingToSync: Boolean = false,
) {
  val pending = draft.takeIf { it.stage == ChatDraft.Stage.SENDING }
  val shown = messages.filterNot { pending?.id == it.id }
  val outbox = queued.filterNot { pending?.id == it.id }
  val peers = members.filterNot { it.uid == me }
  val waiting = if (offline) Delivery.WAITING else Delivery.SENDING
  Column(Modifier.fillMaxSize()) {
    if (offline) {
      OfflineBanner(
          stringResource(offlineText),
          ChatTags.OFFLINE,
          Modifier.padding(12.dp),
      )
    }
    if (waitingToSync) {
      SyncNote(Modifier.padding(start = 12.dp, end = 12.dp, top = if (offline) 0.dp else 12.dp))
    }
    if (shown.isEmpty() && outbox.isEmpty() && pending == null) {
      empty()
    } else {
      val rowCount = shown.size + outbox.size + if (pending == null) 0 else 1
      val list = rememberLazyListState(initialFirstVisibleItemIndex = rowCount - 1)
      var previousCount by remember { mutableIntStateOf(rowCount) }
      LaunchedEffect(rowCount) {
        val lastVisible = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        if (pending != null || lastVisible >= previousCount - 1) list.scrollToItem(rowCount - 1)
        previousCount = rowCount
      }
      LazyColumn(
          modifier = Modifier.testTag(ChatTags.TIMELINE),
          state = list,
          contentPadding = PaddingValues(12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        itemsIndexed(shown, key = { _, message -> message.id }) { index, message ->
          val previous = shown.getOrNull(index - 1)
          val day = message.createdAt.atZone(zone).toLocalDate()
          val newDay = day != previous?.createdAt?.atZone(zone)?.toLocalDate()
          if (newDay) {
            Text(
                if (day == today) stringResource(R.string.events_today) else day.format(CHAT_DAY),
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                textAlign = TextAlign.Center,
                color = Ink2,
                style = MaterialTheme.typography.labelMedium,
            )
          }
          val mine = message.senderId == me
          val peerIndex = peers.indexOfFirst { it.uid == message.senderId }
          val name =
              if (!showSenders) null
              else if (message.senderId == DELETED_MESSAGE_SENDER)
                  stringResource(R.string.chat_deleted_author)
              else if (mine || (!newDay && previous.senderId == message.senderId)) null
              else
                  peers.getOrNull(peerIndex)?.profile?.displayName
                      ?: stringResource(R.string.group_unknown_member)
          val color = OTHERS_COLORS.getOrElse(peerIndex) { OTHERS_COLORS.first() }
          // An unsend's own local write isn't a message waiting to be sent.
          val notStored = mine && message.hasPendingWrites && !message.isUnsent
          ChatBubble(
              message.text,
              mine,
              name,
              delivery = if (notStored) waiting else Delivery.STORED,
              avatarColor = color,
              avatarSpace = showSenders,
              unsent = message.isUnsent,
              onUnsend =
                  onUnsend
                      ?.takeIf { mine && !message.isUnsent && !notStored }
                      ?.let { unsend -> { unsend(message) } },
              id = message.id,
          )
        }
        items(outbox, key = { it.id }) { message ->
          ChatBubble(
              message.text,
              mine = true,
              name = null,
              delivery = if (message.status == OutboxStatus.NotSent) Delivery.NOT_SENT else waiting,
              id = message.id,
              onRetry = onRetryQueued?.let { retry -> { retry(message.id) } },
              onDelete = { onDeleteQueued(message.id) },
          )
        }
        if (pending != null)
            item {
              ChatBubble(
                  pending.text.trim(),
                  mine = true,
                  name = null,
                  delivery = Delivery.SENDING,
                  id = pending.id.orEmpty(),
              )
            }
      }
    }
  }
}

@Composable
private fun ChatBubble(
    text: String,
    mine: Boolean,
    name: String?,
    id: String,
    delivery: Delivery = Delivery.STORED,
    avatarColor: Int = OTHERS_COLORS.first(),
    avatarSpace: Boolean = true,
    unsent: Boolean = false,
    onUnsend: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onDelete: () -> Unit = {},
) {
  Column(
      Modifier.fillMaxWidth(),
      horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
  ) {
    if (name != null)
        Text(
            name,
            Modifier.padding(start = 36.dp),
            color = Ink2,
            style = MaterialTheme.typography.labelMedium,
        )
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      if (!mine && avatarSpace) {
        Box(Modifier.size(28.dp)) {
          if (name != null) MemberAvatar(studentInitials(name), avatarColor, size = 28.dp)
        }
      }
      val shape =
          RoundedCornerShape(
              topStart = 16.dp,
              topEnd = 16.dp,
              bottomStart = if (mine) 16.dp else 4.dp,
              bottomEnd = if (mine) 4.dp else 16.dp,
          )
      var menu by remember { mutableStateOf(false) }
      val unsendLabel = stringResource(R.string.chat_unsend)
      Box {
        Text(
            if (unsent) stringResource(R.string.chat_unsent) else text,
            Modifier.widthIn(max = 250.dp)
                // Figma's pending and Not sent messages are faded.
                .alpha(if (delivery == Delivery.STORED) 1f else NOT_STORED_ALPHA)
                .then(
                    // Figma's placeholder: outlined, on the chat's background.
                    if (unsent) Modifier.border(1.dp, Border, shape)
                    else if (delivery == Delivery.NOT_SENT)
                        Modifier.background(Bg, shape).border(1.dp, AccentText, shape)
                    else Modifier.background(if (mine) Ink else Bg, shape)
                )
                .then(
                    if (onUnsend == null) Modifier
                    else
                        Modifier.pointerInput(Unit) {
                              detectTapGestures(onLongPress = { menu = true })
                            }
                            .semantics {
                              onLongClick(unsendLabel) {
                                menu = true
                                true
                              }
                            }
                )
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag(ChatUnsendTags.bubble(id)),
            color = if (unsent) Ink3 else if (mine && delivery != Delivery.NOT_SENT) Bg else Ink,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (onUnsend != null) {
          ActionMenu(
              expanded = menu,
              onDismissRequest = { menu = false },
              items = listOf(ActionMenuItem(unsendLabel, ChatUnsendTags.MENU, onUnsend)),
          )
        }
      }
    }
    DeliveryState(delivery, id, onRetry, onDelete)
  }
}

/** The line under a message that isn't stored yet: Figma's message state (#640). */
@Composable
private fun DeliveryState(
    delivery: Delivery,
    id: String,
    onRetry: (() -> Unit)?,
    onDelete: () -> Unit,
) {
  val style = MaterialTheme.typography.labelMedium
  when (delivery) {
    Delivery.STORED -> Unit
    Delivery.SENDING,
    Delivery.WAITING ->
        Text(
            stringResource(
                if (delivery == Delivery.SENDING) R.string.chat_sending
                else R.string.chat_waiting_for_connection
            ),
            Modifier.testTag(ChatTags.state(id)),
            color = Ink3,
            style = style,
        )
    Delivery.NOT_SENT ->
        Row(
            Modifier.testTag(ChatTags.state(id)),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          val separator = stringResource(R.string.chat_state_separator)
          Text(stringResource(R.string.chat_not_sent), color = AccentText, style = style)
          Text(separator, color = AccentText, style = style)
          if (onRetry != null) {
            NotSentAction(R.string.chat_not_sent_try_again, ChatTags.retryNotSent(id), onRetry)
            Text(separator, color = AccentText, style = style)
          }
          NotSentAction(R.string.chat_not_sent_delete, ChatTags.deleteNotSent(id), onDelete)
        }
  }
}

@Composable
private fun NotSentAction(label: Int, tag: String, onClick: () -> Unit) {
  Text(
      stringResource(label),
      Modifier.clickable(role = Role.Button, onClick = onClick)
          .heightIn(min = 32.dp)
          .padding(vertical = 8.dp)
          .testTag(tag),
      color = AccentText,
      style = MaterialTheme.typography.labelMedium,
  )
}

/** Figma's opacity for a message that isn't stored on the server yet (#640). */
private const val NOT_STORED_ALPHA = 0.6f

@Composable
internal fun ChatMessageState(title: Int, body: Int) {
  Column(
      Modifier.fillMaxSize().padding(28.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
      horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
    )
    Text(
        stringResource(body),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = Ink2,
    )
  }
}

@Composable
internal fun ChatComposer(
    draft: ChatDraft,
    ready: Boolean,
    onEdit: (String) -> Unit,
    onSend: () -> Unit,
) {
  val busy = draft.stage == ChatDraft.Stage.SENDING
  val enabled = ready && draft.canSend
  val messageLabel = stringResource(R.string.chat_message)
  Column(Modifier.fillMaxWidth().background(Bg)) {
    HorizontalDivider(color = Border)
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      val error =
          when (draft.stage) {
            ChatDraft.Stage.OFFLINE -> R.string.chat_send_offline
            ChatDraft.Stage.FAILED -> R.string.chat_send_failed
            else -> null
          }
      if (error != null) {
        Text(
            stringResource(error),
            Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onSend)
                .heightIn(min = 32.dp)
                .testTag(ChatTags.RETRY_SEND),
            color = AccentText,
            style = MaterialTheme.typography.labelMedium,
        )
      }
      Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        BasicTextField(
            value = if (busy) "" else draft.text,
            onValueChange = onEdit,
            modifier =
                Modifier.weight(1f)
                    .semantics { contentDescription = messageLabel }
                    .testTag(ChatTags.INPUT),
            enabled = !busy,
            maxLines = 4,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink),
            cursorBrush = SolidColor(Ink),
            decorationBox = { field ->
              Box(
                  Modifier.fillMaxWidth()
                      .heightIn(min = 44.dp)
                      .background(Surface, CircleShape)
                      .padding(horizontal = 16.dp, vertical = 10.dp),
                  contentAlignment = Alignment.CenterStart,
              ) {
                if (draft.text.isEmpty() || busy)
                    Text(messageLabel, color = Ink2, style = MaterialTheme.typography.bodyMedium)
                field()
              }
            },
        )
        Box(
            Modifier.size(48.dp)
                .clip(CircleShape)
                .background(if (enabled) Accent else Accent.copy(alpha = 0.4f))
                .clickable(enabled = enabled, role = Role.Button, onClick = onSend)
                .testTag(ChatTags.SEND),
            contentAlignment = Alignment.Center,
        ) {
          Icon(
              painterResource(R.drawable.ic_chat_send),
              stringResource(R.string.chat_send),
              Modifier.size(18.dp),
              tint = Bg,
          )
        }
      }
    }
  }
}

internal val CHAT_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
