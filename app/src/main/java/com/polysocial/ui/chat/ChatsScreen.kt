// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared student UI primitives, #475).
// Contributors: Claude (Opus 5.5, Anthropic) (the Chats list, from #362's Figma section 16, #364;
// one-to-one rows and the partly failed note, from #430's Figma section 25, #432; an unsent latest
// message's placeholder, #436).
// Contributors: Claude (Opus 5.5, Anthropic) (unread rows in bold, and the Chats icon's dot, from
// #586's Figma section 28, #458).
// Contributors: Gemini 4 Neon (high) (shared chat row, note and empty composables with Search
// chats, #646), under Lucas Pinto Ricardo's supervision and approval.
// Contributors: Claude (Opus 5.5, Anthropic) (the sync note below the offline banner, #643).
package com.polysocial.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.model.chat.UNSENT_MESSAGE_TEXT
import com.polysocial.ui.common.ActionMenu
import com.polysocial.ui.common.ActionMenuItem
import com.polysocial.ui.common.ErrorState
import com.polysocial.ui.common.LoadingState
import com.polysocial.ui.common.OfflineBanner
import com.polysocial.ui.common.secondaryTextStyle
import com.polysocial.ui.common.studentInitials
import com.polysocial.ui.event.style
import com.polysocial.ui.group.MemberAvatar
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Disabled
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Ink3
import com.polysocial.ui.theme.Surface
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DayNameStyle

/** Test tags of the Chats tab. */
object ChatsTags {
  const val LIST = "chats_list"
  const val EMPTY = "chats_empty"
  const val OFFLINE_BANNER = "chats_offline_banner"
  const val PARTLY_FAILED = "chats_partly_failed"
  const val PARTLY_FAILED_RETRY = "chats_partly_failed_retry"

  /** The row of the group [groupId] of the event [eventId]. */
  fun row(eventId: String, groupId: String) = "chats_row_${eventId}_$groupId"

  /** The row of the one-to-one chat [pairId] (#432). */
  fun oneToOneRow(pairId: String) = "chats_one_to_one_row_$pairId"

  /** Delete for me, in the menu a long press on a row opens (#438, group rows since #442). */
  const val DELETE_FOR_ME = "chats_delete_for_me"
  const val DELETE_FOR_ME_CONFIRM = "chats_delete_for_me_confirm"
  const val DELETE_FOR_ME_CANCEL = "chats_delete_for_me_cancel"
  const val DELETE_FOR_ME_NOTICE = "chats_delete_for_me_notice"
  const val DELETE_FOR_ME_TRY_AGAIN = "chats_delete_for_me_try_again"
}

/**
 * Whether the tab bar's Chats icon shows its dot (#458): [ChatsDotViewModel.unread], read while the
 * bar is composed. Call it with the Events graph's entry as the `ViewModelStoreOwner`, as
 * [com.polysocial.ui.navigation.AppShell] does, so logout clears the ViewModel.
 */
@Composable
fun chatsUnreadDot(viewModel: ChatsDotViewModel = hiltViewModel()): Boolean {
  val unread by viewModel.unread.collectAsStateWithLifecycle()
  return unread
}

/**
 * The Chats tab (#364): the student's group and one-to-one chats (#432), newest activity first.
 * [onOpenChat] opens a group chat, given its event and group; [onOpenOneToOneChat] a chat with a
 * friend, given its pair ID. A row's menu deletes its chat for the student, after its confirmation,
 * with a notice and Try again when it fails (#438, and group rows since #442).
 */
@Composable
fun ChatsRoute(
    onOpenChat: (eventId: String, groupId: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenOneToOneChat: (pairId: String) -> Unit = {},
    viewModel: ChatsViewModel = hiltViewModel(),
    syncViewModel: ChatSyncViewModel = hiltViewModel(),
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val deleteForMe by viewModel.deleteForMeState.collectAsStateWithLifecycle()
  val waitingToSync by syncViewModel.waitingToSync.collectAsStateWithLifecycle()
  Box(modifier.fillMaxSize()) {
    ChatsScreen(
        state,
        onOpenChat,
        viewModel::retry,
        onOpenOneToOneChat = onOpenOneToOneChat,
        onDeleteForMe = viewModel::askDeleteForMe,
        onDeleteGroupChatForMe = viewModel::askDeleteGroupChatForMe,
        waitingToSync = waitingToSync,
    )
    // Figma "Delete for me · failed": 20 dp from the sides, 16 dp above the navigation bar.
    DeleteForMe(
        deleteForMe,
        onDelete = viewModel::deleteForMe,
        onClose = viewModel::closeDeleteForMe,
        modifier =
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp),
    )
  }
}

/**
 * The Chats list from [state] alone (Figma section 16): loading, couldn't load with [onRetry],
 * offline with nothing saved (also with [onRetry]), "Join a group to chat", or the chats with the
 * offline banner above them when offline, and a note with [onRetry] when one kind of chats couldn't
 * be read (#432).
 *
 * With [onDeleteForMe], a long press on a one-to-one row, read-only ones included, opens a menu
 * with Delete for me, which calls it with the row's pair ID (#438, Figma "Delete for me · row
 * action"). With [onDeleteGroupChatForMe], a long press on a group row opens the same menu, which
 * calls it with the row's event and group IDs (#442; Figma draws only the group's confirmation, so
 * the menu sits as on a one-to-one row). A row without its callback has no menu.
 *
 * With [waitingToSync], the chats have the sync note below the offline banner, or above them when
 * online (#643).
 */
@Composable
fun ChatsScreen(
    state: ChatsUiState,
    onOpenChat: (eventId: String, groupId: String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenOneToOneChat: (pairId: String) -> Unit = {},
    onDeleteForMe: ((pairId: String) -> Unit)? = null,
    onDeleteGroupChatForMe: ((eventId: String, groupId: String) -> Unit)? = null,
    waitingToSync: Boolean = false,
) {
  when (state) {
    ChatsUiState.Loading -> LoadingState(stringResource(R.string.loading_chats), modifier)
    ChatsUiState.Error ->
        ErrorState(
            stringResource(R.string.chats_error_title),
            stringResource(R.string.chats_error_body),
            onRetry,
            modifier,
        )
    ChatsUiState.OfflineNothingSaved ->
        ErrorState(
            stringResource(R.string.chats_offline_title),
            stringResource(R.string.chats_offline_nothing_saved),
            onRetry,
            modifier,
        )
    is ChatsUiState.Chats ->
        Column(modifier.fillMaxSize()) {
          if (state.isOffline) {
            OfflineBanner(
                stringResource(R.string.chats_offline),
                ChatsTags.OFFLINE_BANNER,
                // Figma section 31: the sync note sits 6 dp below the banner.
                Modifier.padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = if (waitingToSync) 6.dp else 14.dp,
                ),
                textStyle = secondaryTextStyle(),
                verticalAlignment = Alignment.Top,
            )
          }
          if (waitingToSync) SyncNote(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp))
          if (state.partlyFailed) PartlyFailedNote(onRetry)
          if (state.rows.isEmpty()) {
            EmptyChats(Modifier.weight(1f))
          } else {
            LazyColumn(
                Modifier.fillMaxSize().testTag(ChatsTags.LIST),
                contentPadding = PaddingValues(horizontal = 20.dp),
            ) {
              items(state.rows, key = ::rowKey) { row ->
                when (row) {
                  is ChatRow ->
                      ChatRowItem(
                          row,
                          onClick = { onOpenChat(row.eventId, row.groupId) },
                          onDeleteForMe =
                              onDeleteGroupChatForMe?.let { delete ->
                                { delete(row.eventId, row.groupId) }
                              },
                      )
                  is OneToOneChatRow ->
                      OneToOneRowItem(
                          row,
                          onClick = { onOpenOneToOneChat(row.pairId) },
                          onDeleteForMe = onDeleteForMe?.let { delete -> { delete(row.pairId) } },
                      )
                }
              }
            }
          }
        }
  }
}

/**
 * A group row (Figma section 16): the event's tile and title, the time, the members, the latest
 * text. With [onDeleteForMe], a long press opens the Delete for me menu (#442).
 */
@Composable
internal fun ChatRowItem(row: ChatRow, onClick: () -> Unit, onDeleteForMe: (() -> Unit)?) {
  DeleteForMeRow(onClick, onDeleteForMe) { rowModifier ->
    ChatRowContent(
        row,
        rowModifier.unreadState(row.unread).testTag(ChatsTags.row(row.eventId, row.groupId)),
    )
  }
}

@Composable
private fun ChatRowContent(row: ChatRow, modifier: Modifier) {
  Column(modifier) {
    Row(
        Modifier.padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      CategoryTile(row.event)
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          EventTitle(row.event, row.unread, Modifier.weight(1f))
          row.latest?.let { RowTime(it.time, row.unread) }
        }
        Text(
            members(row),
            style = smallTextStyle().unreadIf(row.unread),
            color = Ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val latest = row.latest
        LatestText(
            if (latest == null) stringResource(R.string.chats_no_messages) else preview(latest),
            dimmed = latest == null || latest.unsent,
            unread = row.unread,
        )
      }
    }
    HorizontalDivider(color = Border)
  }
}

/** A unique key per row: a pair ID has a `~`, which no event or group ID needs. */
internal fun rowKey(row: ChatListRow): String =
    when (row) {
      is ChatRow -> "group/${row.eventId}/${row.groupId}"
      is OneToOneChatRow -> "pair/${row.pairId}"
    }

/**
 * A one-to-one row (Figma section 25): the friend's avatar (their profile photo when the row has
 * one, #666) and name, the time, the latest text. With [onDeleteForMe], a long press opens the
 * Delete for me menu (#438).
 */
@Composable
internal fun OneToOneRowItem(
    row: OneToOneChatRow,
    onClick: () -> Unit,
    onDeleteForMe: (() -> Unit)?,
) {
  val name =
      when (val friend = row.friend) {
        is ChatListFriend.Named -> friend.name
        ChatListFriend.Deleted -> stringResource(R.string.chat_deleted_author)
        ChatListFriend.Unavailable -> stringResource(R.string.student_profile_unavailable)
        ChatListFriend.Loading -> null
      }
  DeleteForMeRow(onClick, onDeleteForMe) { rowModifier ->
    OneToOneRowContent(
        row,
        name,
        rowModifier.unreadState(row.unread).testTag(ChatsTags.oneToOneRow(row.pairId)),
    )
  }
}

/**
 * A row that [onClick] opens, drawn by [content] with the modifier it is given. With
 * [onDeleteForMe], a long press opens a menu with Delete for me, which calls it (#438, Figma
 * "Delete for me · row action"); without it, a long press is a tap.
 */
@Composable
private fun DeleteForMeRow(
    onClick: () -> Unit,
    onDeleteForMe: (() -> Unit)?,
    content: @Composable (rowModifier: Modifier) -> Unit,
) {
  var menu by remember { mutableStateOf(false) }
  val deleteForMe = stringResource(R.string.chats_delete_for_me)
  Box {
    content(
        Modifier.fillMaxWidth()
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClickLabel = deleteForMe.takeIf { onDeleteForMe != null },
                onLongClick = onDeleteForMe?.let { { menu = true } },
            )
    )
    if (onDeleteForMe != null) {
      // Figma's menu: its top below the row's middle, its end 20 dp before the row's.
      Box(Modifier.align(Alignment.TopEnd).padding(top = 46.dp, end = 20.dp)) {
        ActionMenu(
            expanded = menu,
            onDismissRequest = { menu = false },
            items = listOf(ActionMenuItem(deleteForMe, ChatsTags.DELETE_FOR_ME, onDeleteForMe)),
            modifier = Modifier.width(170.dp),
        )
      }
    }
  }
}

@Composable
private fun OneToOneRowContent(row: OneToOneChatRow, name: String?, modifier: Modifier) {
  Column(modifier) {
    Row(
        Modifier.padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      // "?" for a deleted account, as in Figma; the friend's photo once read (#666).
      MemberAvatar(
          if (row.friend is ChatListFriend.Named && name != null) studentInitials(name) else "?",
          0,
          size = 48.dp,
          photo = row.photo,
      )
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          if (name == null) {
            // A grey bar until the profile answers, as for a group's event.
            Box(
                Modifier.weight(1f).heightIn(min = 19.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
              Box(Modifier.size(width = 110.dp, height = 10.dp).background(Disabled, CircleShape))
            }
          } else {
            TitleText(name, row.unread, Modifier.weight(1f))
          }
          RowTime(row.latest.time, row.unread)
        }
        LatestText(preview(row.latest), dimmed = row.latest.unsent, unread = row.unread)
      }
    }
    HorizontalDivider(color = Border)
  }
}

/** One kind of chats couldn't be read: the other is listed above nothing but this note (#432). */
@Composable
internal fun PartlyFailedNote(onRetry: () -> Unit) {
  Row(
      Modifier.fillMaxWidth()
          .padding(start = 20.dp, end = 8.dp, bottom = 8.dp)
          .testTag(ChatsTags.PARTLY_FAILED),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
        stringResource(R.string.chats_partly_failed),
        Modifier.weight(1f),
        style = secondaryTextStyle(),
        color = Ink2,
    )
    TextButton(onRetry, Modifier.testTag(ChatsTags.PARTLY_FAILED_RETRY)) {
      Text(stringResource(R.string.retry), color = Ink)
    }
  }
}

/** The event's category tile; a plain one while the event is loading or unavailable. */
@Composable
private fun CategoryTile(event: ChatEvent) {
  val style = (event as? ChatEvent.Known)?.category?.style
  Box(
      Modifier.size(48.dp).background(style?.tileColor ?: Surface, RoundedCornerShape(14.dp)),
      contentAlignment = Alignment.Center,
  ) {
    if (style != null) {
      Icon(
          painterResource(style.icon),
          stringResource(style.label),
          Modifier.size(22.dp),
          tint = style.color,
      )
    } else if (event == ChatEvent.Unavailable) {
      Icon(painterResource(R.drawable.ic_tab_chats), null, Modifier.size(22.dp), tint = Ink2)
    }
  }
}

@Composable
private fun EventTitle(event: ChatEvent, unread: Boolean, modifier: Modifier) {
  when (event) {
    // A grey bar until the event answers, as the group's roster does (#234).
    ChatEvent.Loading ->
        Box(modifier.heightIn(min = 19.dp), contentAlignment = Alignment.CenterStart) {
          Box(Modifier.size(width = 140.dp, height = 10.dp).background(Disabled, CircleShape))
        }
    is ChatEvent.Known -> TitleText(event.title, unread, modifier)
    ChatEvent.Unavailable -> TitleText(stringResource(R.string.group_chat_title), unread, modifier)
  }
}

/** The row's name: medium, or bold when the chat is unread (Figma section 28, #586). */
@Composable
private fun TitleText(text: String, unread: Boolean, modifier: Modifier) {
  Text(
      text,
      style =
          MaterialTheme.typography.titleSmall.copy(
              fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium
          ),
      color = Ink,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = modifier,
  )
}

/** "Léa, Tom and you"; "Just you"; or "3 members" while no other name is known. */
@Composable
private fun members(row: ChatRow): String =
    when {
      row.otherCount == 0 -> stringResource(R.string.chats_only_you)
      row.otherNames.isEmpty() ->
          pluralStringResource(R.plurals.chat_members, row.otherCount + 1, row.otherCount + 1)
      else -> stringResource(R.string.chats_members, row.otherNames.joinToString(", "))
    }

/** An unsent message's empty text (#436). */
private val LatestMessage.unsent: Boolean
  get() = text == UNSENT_MESSAGE_TEXT

/**
 * "Léa: …", "You: …", "Deleted account: …", or the text alone for an unnamed member; an unsent
 * message is "This message was deleted" alone, as in Figma's "Chats · deleted message row".
 */
@Composable
private fun preview(latest: LatestMessage): String =
    if (latest.unsent) stringResource(R.string.chat_unsent)
    else
        when (val sender = latest.sender) {
          Sender.You ->
              stringResource(R.string.chats_latest, stringResource(R.string.chats_you), latest.text)
          is Sender.Named -> stringResource(R.string.chats_latest, sender.firstName, latest.text)
          Sender.DeletedAccount ->
              stringResource(
                  R.string.chats_latest,
                  stringResource(R.string.chat_deleted_author),
                  latest.text,
              )
          Sender.Unknown -> latest.text
        }

@Composable
private fun ChatTime.label(): String =
    when (this) {
      is ChatTime.Today -> time.format(TIME_FORMAT)
      ChatTime.Yesterday -> stringResource(R.string.chats_yesterday)
      is ChatTime.ThisWeek ->
          day.getDisplayName(DayNameStyle.SHORT, LocalConfiguration.current.locales[0])
      is ChatTime.Earlier -> date.format(DATE_FORMAT)
    }

/** The latest message's time: grey, or bold in ink when the chat is unread (#586). */
@Composable
private fun RowTime(time: ChatTime, unread: Boolean) {
  Text(
      time.label(),
      style = smallTextStyle().unreadIf(unread),
      color = if (unread) Ink else Ink3,
      maxLines = 1,
  )
}

/**
 * The latest message's preview: grey, lighter when [dimmed] (no message yet, or an unsent one), or
 * bold in ink when the chat is unread (#586).
 */
@Composable
private fun LatestText(text: String, dimmed: Boolean, unread: Boolean) {
  Text(
      text,
      style = secondaryTextStyle().unreadIf(unread),
      color =
          when {
            unread -> Ink
            dimmed -> Ink3
            else -> Ink2
          },
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
  )
}

/** [this] in bold when [unread], as every text of an unread row is (#586). */
private fun TextStyle.unreadIf(unread: Boolean): TextStyle =
    if (unread) copy(fontWeight = FontWeight.Bold) else this

/** Says "Unread" to accessibility services on an unread row, which sighted students see in bold. */
@Composable
private fun Modifier.unreadState(unread: Boolean): Modifier {
  if (!unread) return this
  val description = stringResource(R.string.chats_unread)
  return semantics { stateDescription = description }
}

/** Figma's 12 sp regular text: the time and the members. */
@Composable
private fun smallTextStyle() = secondaryTextStyle().copy(fontSize = 12.sp, lineHeight = 15.sp)

/** Figma's "Chats · empty": the chat icon in a grey circle, the title and the hint, centred. */
@Composable
internal fun EmptyChats(modifier: Modifier) {
  Column(
      modifier.fillMaxWidth().padding(horizontal = 40.dp).testTag(ChatsTags.EMPTY),
      verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
      horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(
        Modifier.size(72.dp).background(Surface, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(R.drawable.ic_tab_chats), null, Modifier.size(30.dp), tint = Ink2)
    }
    Text(
        stringResource(R.string.chats_empty_title),
        style = MaterialTheme.typography.titleMedium,
        color = Ink,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
    Text(
        stringResource(R.string.chats_empty_body),
        style = MaterialTheme.typography.bodyLarge,
        color = Ink2,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 280.dp),
    )
  }
}

private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

/** Figma's "Fri 3 Oct". */
private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM")
