// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared emulator fixtures and seeding, #502).
// Contributors: Claude (Opus 5.5, Anthropic) (group repository tests against the rules, #232, and
// more after review).
// Contributors: Claude (Fable 5.2, Anthropic) (the student's groups across events, #363; their
// live changes and groups collections outside events, from a test audit).
// Contributors: Claude (Opus 5.5, Anthropic) (the leave deletes the read marker too, #458).
package com.polysocial.emulator

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.memoryCacheSettings
import com.polysocial.model.chat.FirestoreMessageRepository
import com.polysocial.model.chat.HIDDEN_GROUP_CHATS_COLLECTION
import com.polysocial.model.chat.HiddenChatsResult
import com.polysocial.model.chat.HideChatResult
import com.polysocial.model.chat.LatestMessageResult
import com.polysocial.model.chat.MESSAGES_COLLECTION
import com.polysocial.model.chat.MarkChatReadResult
import com.polysocial.model.chat.Message
import com.polysocial.model.chat.READ_GROUP_CHATS_COLLECTION
import com.polysocial.model.chat.isChatHidden
import com.polysocial.model.chat.isChatUnread
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.event.Event
import com.polysocial.model.group.FirestoreGroupRepository
import com.polysocial.model.group.GROUPS_COLLECTION
import com.polysocial.model.group.GROUP_CAPACITY
import com.polysocial.model.group.GROUP_MEMBERS_COLLECTION
import com.polysocial.model.group.Group
import com.polysocial.model.group.GroupWriteResult
import com.polysocial.model.group.GroupsResult
import com.polysocial.model.group.MyGroupResult
import com.polysocial.model.group.MyGroupsResult
import com.polysocial.model.user.USERS_COLLECTION
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests [FirestoreGroupRepository] against the Firestore and Auth emulators, so its transactions,
 * the `groupMembers` markers and the group rules (#232) run on the real Firestore, with the leave's
 * delete of the student's group chat marker (#441) under its own rules. Events and other students'
 * groups are seeded as an admin would, bypassing the rules. The race for the last place signs a
 * second student in through a second Firebase app, as on a second phone.
 */
@EmulatorTest
@RunWith(AndroidJUnit4::class)
class FirestoreGroupRepositoryEmulatorTest {

  @get:Rule val emulator = FirebaseEmulator()

  private val repository by lazy {
    FirestoreGroupRepository(
        db = emulator.firestore,
        auth = EmulatorSignedInUser(emulator),
        network = AlwaysOnline,
    )
  }

  /** The second student's repository, on [RivalApp]. */
  private val rivalRepository by lazy {
    FirestoreGroupRepository(
        db = RivalApp.firestore,
        auth = EmulatorSignedInUser(emulator, RivalApp.auth),
        network = AlwaysOnline,
    )
  }

  /** The same student's group chats, for their delete-for-me markers (#441). */
  private val messages by lazy {
    FirestoreMessageRepository(
        db = emulator.firestore,
        auth = EmulatorSignedInUser(emulator),
        network = AlwaysOnline,
    )
  }

  @After fun signOutTheRival() = RivalApp.auth.signOut()

  private suspend fun signIn(email: String): String = emulator.signInVerifiedUser(email).uid

  private suspend fun seed(id: String, event: Event = event()) = emulator.seedEvent(id, event)

  /** Stores the group [groupId] of [eventId] with [members], and each member's marker. */
  private suspend fun seedGroup(eventId: String, groupId: String, members: List<String>) {
    emulator.seedGroup(
        eventId,
        groupId,
        members,
        GROUP_CAPACITY.toLong(),
        Instant.parse("2030-02-01T12:00:00Z"),
    )
    members.forEach { emulator.createAsAdmin(markersOf(eventId), it, mapOf("groupId" to groupId)) }
  }

  /** The event's groups, as the server first reports them through the repository. */
  private suspend fun groups(eventId: String): List<Group> =
      withTimeout(TIMEOUT_MS) {
        val result =
            repository.observeGroups(eventId).first {
              it !is GroupsResult.Loading && (it !is GroupsResult.Success || !it.fromCache)
            }
        assertTrue("Expected groups, got $result", result is GroupsResult.Success)
        (result as GroupsResult.Success).groups
      }

  /** The signed-in student's group for [eventId], as the server first reports it. */
  private suspend fun myGroup(eventId: String): Group? =
      withTimeout(TIMEOUT_MS) {
        val result =
            repository.observeMyGroup(eventId).first {
              it !is MyGroupResult.Loading && (it !is MyGroupResult.Success || !it.fromCache)
            }
        assertTrue("Expected my group, got $result", result is MyGroupResult.Success)
        (result as MyGroupResult.Success).group
      }

  /** The signed-in student's groups across events, as the server first reports them. */
  private suspend fun myGroups(): MyGroupsResult =
      withTimeout(TIMEOUT_MS) {
        repository.observeMyGroups().first {
          it !is MyGroupsResult.Loading && (it !is MyGroupsResult.Success || !it.fromCache)
        }
      }

  /**
   * Waits until an open collection of the student's groups shows exactly [expected], as
   * "event/group: members" in order. A read that failed, or one that never gets there, fails with
   * what it shows.
   */
  private suspend fun StateFlow<MyGroupsResult>.awaitGroups(vararg expected: String) {
    fun MyGroupsResult.listed(): List<String> {
      assertTrue("Expected the student's groups, got $this", this is MyGroupsResult.Success)
      return (this as MyGroupsResult.Success).groups.map {
        "${it.eventId}/${it.id}: ${it.memberUids.joinToString()}"
      }
    }
    val result =
        withTimeoutOrNull(TIMEOUT_MS) {
          first {
            it !is MyGroupsResult.Loading &&
                (it !is MyGroupsResult.Success || it.listed() == expected.toList())
          }
        }
    assertEquals(expected.toList(), (result ?: value).listed())
  }

  private suspend fun hasMarker(eventId: String, uid: String) =
      emulator.existsAsAdmin(markersOf(eventId), uid)

  private suspend fun <T> timed(block: suspend () -> T): T = withTimeout(TIMEOUT_MS) { block() }

  /** The signed-in student's group chat markers, as the server first reports them. */
  private suspend fun hiddenGroupChats(): Map<String, Instant> {
    val result = messages.observeHiddenGroupChats().firstFromServer()
    assertTrue("Expected the markers, got $result", result is HiddenChatsResult.Success)
    return (result as HiddenChatsResult.Success).hiddenUpTo
  }

  /** The latest message of the chat of [groupId], as the server first reports it. */
  private suspend fun latestMessage(eventId: String, groupId: String): Message? {
    val result = messages.observeLatestMessage(eventId, groupId).firstFromServer()
    assertTrue("Expected the latest message, got $result", result is LatestMessageResult.Success)
    return (result as LatestMessageResult.Success).message
  }

  private suspend fun chatMarkerStored(uid: String, chatId: String) =
      emulator.existsAsAdmin("$USERS_COLLECTION/$uid/$HIDDEN_GROUP_CHATS_COLLECTION", chatId)

  private suspend fun readMarkerStored(uid: String, chatId: String) =
      emulator.existsAsAdmin("$USERS_COLLECTION/$uid/$READ_GROUP_CHATS_COLLECTION", chatId)

  @Test
  fun createGroup_storesTheStudentAsItsOnlyMember_withTheirMarker() = runBlocking {
    val uid = signIn(STUDENT_EMAIL)
    seed("public")

    val result = timed { repository.createGroup("public") }

    assertTrue("Expected a new group, got $result", result is GroupWriteResult.Success)
    val group = groups("public").single()
    assertEquals((result as GroupWriteResult.Success).groupId, group.id)
    assertEquals(listOf(uid), group.memberUids)
    assertEquals(uid, group.createdBy)
    assertEquals(GROUP_CAPACITY, group.capacity)
    assertNotNull(group.createdAt)
    assertEquals(group, myGroup("public"))
    assertTrue(hasMarker("public", uid))
  }

  @Test
  fun createGroup_aSecondTime_isAlreadyInGroup() = runBlocking {
    signIn(STUDENT_EMAIL)
    seed("public")
    timed { repository.createGroup("public") }

    assertEquals(GroupWriteResult.AlreadyInGroup, timed { repository.createGroup("public") })
    assertEquals(1, groups("public").size)
  }

  @Test
  fun createGroup_forAnEventTheStudentCannotRead_isNotFound() = runBlocking {
    val uid = signIn(STUDENT_EMAIL)
    seed("private", event().copy(isPrivate = true))

    assertEquals(GroupWriteResult.NotFound, timed { repository.createGroup("private") })
    assertEquals(GroupWriteResult.NotFound, timed { repository.createGroup("missing") })
    assertFalse(hasMarker("private", uid))
  }

  @Test
  fun joinGroup_untilFull_thenTheNextStudentGetsFull() = runBlocking {
    seed("public")
    seedGroup("public", "group", listOf(FIRST_UID, SECOND_UID))
    val third = signIn(STUDENT_EMAIL)
    assertEquals(
        GroupWriteResult.Success("group"),
        timed { repository.joinGroup("public", "group") },
    )
    val fourth = signIn(OTHER_STUDENT_EMAIL)
    assertEquals(
        GroupWriteResult.Success("group"),
        timed { repository.joinGroup("public", "group") },
    )

    signIn(LATE_STUDENT_EMAIL)
    assertEquals(GroupWriteResult.Full, timed { repository.joinGroup("public", "group") })

    val group = groups("public").single()
    assertEquals(listOf(FIRST_UID, SECOND_UID, third, fourth), group.memberUids)
    assertTrue(group.isFull)
    assertTrue(hasMarker("public", third))
    assertTrue(hasMarker("public", fourth))
  }

  @Test
  fun joinGroup_twice_changesNothing() = runBlocking {
    seed("public")
    seedGroup("public", "group", listOf(FIRST_UID))
    val uid = signIn(STUDENT_EMAIL)
    timed { repository.joinGroup("public", "group") }

    assertEquals(
        GroupWriteResult.Success("group"),
        timed { repository.joinGroup("public", "group") },
    )
    assertEquals(listOf(FIRST_UID, uid), groups("public").single().memberUids)
  }

  @Test
  fun joinGroup_whileInAnotherGroupOfTheEvent_isAlreadyInGroup() = runBlocking {
    seed("public")
    seedGroup("public", "other", listOf(FIRST_UID))
    val uid = signIn(STUDENT_EMAIL)
    timed { repository.createGroup("public") }

    assertEquals(GroupWriteResult.AlreadyInGroup, timed { repository.joinGroup("public", "other") })
    assertEquals(listOf(FIRST_UID), groups("public").single { it.id == "other" }.memberUids)
    assertTrue(hasMarker("public", uid))
  }

  @Test
  fun joinGroup_twoStudentsRacingForTheLastPlace_onlyOneGetsIt() = runBlocking {
    seed("public")
    seedGroup("public", "group", listOf(FIRST_UID, SECOND_UID, THIRD_UID))
    val rival = emulator.signInVerifiedUser(OTHER_STUDENT_EMAIL, auth = RivalApp.auth).uid
    val uid = signIn(STUDENT_EMAIL)

    val results = timed {
      listOf(
              async { repository.joinGroup("public", "group") },
              async { rivalRepository.joinGroup("public", "group") },
          )
          .awaitAll()
    }

    assertEquals(setOf(GroupWriteResult.Success("group"), GroupWriteResult.Full), results.toSet())
    val winner = if (results[0] is GroupWriteResult.Success) uid else rival
    val loser = if (winner == uid) rival else uid
    assertEquals(
        listOf(FIRST_UID, SECOND_UID, THIRD_UID, winner),
        groups("public").single().memberUids,
    )
    assertTrue(hasMarker("public", winner))
    assertFalse(hasMarker("public", loser))
  }

  @Test
  fun leaveGroup_bothMembersLeavingAtOnce_deletesTheGroup() = runBlocking {
    seed("public")
    val rival = emulator.signInVerifiedUser(OTHER_STUDENT_EMAIL, auth = RivalApp.auth).uid
    val uid = signIn(STUDENT_EMAIL)
    seedGroup("public", "group", listOf(uid, rival))

    val results = timed {
      listOf(
              async { repository.leaveGroup("public", "group") },
              async { rivalRepository.leaveGroup("public", "group") },
          )
          .awaitAll()
    }

    assertEquals(List(2) { GroupWriteResult.Success("group") }, results)
    assertFalse(emulator.existsAsAdmin(groupsOf("public"), "group"))
    assertFalse(hasMarker("public", uid))
    assertFalse(hasMarker("public", rival))
  }

  @Test
  fun joinGroup_aMissingGroup_orOneOfAnEventTheStudentCannotRead_isNotFound() = runBlocking {
    seed("public")
    seed("private", event().copy(isPrivate = true))
    seedGroup("private", "group", listOf(FIRST_UID))
    val uid = signIn(STUDENT_EMAIL)

    assertEquals(GroupWriteResult.NotFound, timed { repository.joinGroup("public", "missing") })
    assertEquals(GroupWriteResult.NotFound, timed { repository.joinGroup("private", "group") })
    assertFalse(hasMarker("private", uid))
  }

  @Test
  fun leaveGroup_removesOnlyTheStudentAndTheirMarker() = runBlocking {
    seed("public")
    val uid = signIn(STUDENT_EMAIL)
    seedGroup("public", "group", listOf(FIRST_UID, uid, SECOND_UID))

    assertEquals(
        GroupWriteResult.Success("group"),
        timed { repository.leaveGroup("public", "group") },
    )

    assertEquals(listOf(FIRST_UID, SECOND_UID), groups("public").single().memberUids)
    assertFalse(hasMarker("public", uid))
    assertTrue(hasMarker("public", FIRST_UID))
    assertEquals(null, myGroup("public"))
  }

  @Test
  fun leaveGroup_theLastMember_deletesTheGroup_andCanStartAnother() = runBlocking {
    seed("public")
    val uid = signIn(STUDENT_EMAIL)
    timed { repository.createGroup("public") }
    val group = groups("public").single()

    assertEquals(
        GroupWriteResult.Success(group.id),
        timed { repository.leaveGroup("public", group.id) },
    )

    assertFalse(emulator.existsAsAdmin(groupsOf("public"), group.id))
    assertFalse(hasMarker("public", uid))
    assertEquals(GroupWriteResult.NotFound, timed { repository.leaveGroup("public", group.id) })
    assertTrue(timed { repository.createGroup("public") } is GroupWriteResult.Success)
  }

  @Test
  fun leaveGroup_deletesMyGroupChatMarker_soAfterRejoiningTheChatIsListedAtOnce() = runBlocking {
    seed("public")
    val uid = signIn(STUDENT_EMAIL)
    seedGroup("public", "group", listOf(FIRST_UID, uid))
    emulator.createAsAdmin(
        "${groupsOf("public")}/group/$MESSAGES_COLLECTION",
        "m1",
        mapOf("senderId" to FIRST_UID, "text" to "See you there", "createdAt" to SENT_AT),
    )
    val latest = checkNotNull(latestMessage("public", "group"))
    assertEquals(
        HideChatResult.Hidden,
        timed { messages.hideGroupChat("public", "group", latest.createdAt) },
    )
    val hidden = hiddenGroupChats()
    assertEquals(mapOf("public~group" to latest.createdAt), hidden)
    assertTrue(isChatHidden(hidden["public~group"], latest, friendship = null))
    // Opened before leaving: its read marker (#458) reaches the server, then goes with the leave.
    assertEquals(
        MarkChatReadResult.Marked,
        messages.markGroupChatRead("public", "group", latest.createdAt),
    )
    timed { while (!readMarkerStored(uid, "public~group")) delay(POLL_MS) }

    assertEquals(
        GroupWriteResult.Success("group"),
        timed { repository.leaveGroup("public", "group") },
    )
    assertFalse(chatMarkerStored(uid, "public~group"))
    assertFalse(readMarkerStored(uid, "public~group"))
    assertEquals(
        GroupWriteResult.Success("group"),
        timed { repository.joinGroup("public", "group") },
    )

    // Back in the group, with no marker and no new message: the chat is listed again at once.
    val rejoined = hiddenGroupChats()
    assertEquals(emptyMap<String, Instant>(), rejoined)
    assertEquals(latest, latestMessage("public", "group"))
    assertFalse(isChatHidden(rejoined["public~group"], latest, friendship = null))
    // And unread: the read marker is gone too.
    assertTrue(isChatUnread(null, latest, uid))
  }

  @Test
  fun leaveGroup_theLastMember_deletesTheGroupAndTheirGroupChatMarker() = runBlocking {
    seed("public")
    val uid = signIn(STUDENT_EMAIL)
    val groupId = (timed { repository.createGroup("public") } as GroupWriteResult.Success).groupId
    // A chat without a message is hidden up to the group's creation.
    assertEquals(null, latestMessage("public", groupId))
    val createdAt = checkNotNull(myGroup("public")?.createdAt)
    assertEquals(
        HideChatResult.Hidden,
        timed { messages.hideGroupChat("public", groupId, createdAt) },
    )
    assertTrue(chatMarkerStored(uid, "public~$groupId"))

    assertEquals(
        GroupWriteResult.Success(groupId),
        timed { repository.leaveGroup("public", groupId) },
    )

    assertFalse(emulator.existsAsAdmin(groupsOf("public"), groupId))
    assertFalse(chatMarkerStored(uid, "public~$groupId"))
  }

  @Test
  fun leaveGroup_withIdsThatGiveNoGroupChatMarkerId_skipsThatDelete_andLeaves() = runBlocking {
    // Valid IDs whose marker ID, __a~b__, Firestore reserves: its delete would fail the whole leave
    // with INVALID_ARGUMENT, so the leave skips it.
    seed("__a")
    val uid = signIn(STUDENT_EMAIL)
    seedGroup("__a", "b__", listOf(FIRST_UID, uid))

    assertEquals(GroupWriteResult.Success("b__"), timed { repository.leaveGroup("__a", "b__") })

    assertEquals(listOf(FIRST_UID), groups("__a").single().memberUids)
    assertFalse(hasMarker("__a", uid))
  }

  @Test
  fun groupsOfDifferentEvents_areIndependent() = runBlocking {
    seed("first")
    seed("second")
    signIn(STUDENT_EMAIL)
    val first = timed { repository.createGroup("first") } as GroupWriteResult.Success
    seedGroup("second", "open", listOf(FIRST_UID))

    assertEquals(GroupWriteResult.Success("open"), timed { repository.joinGroup("second", "open") })

    assertEquals(first.groupId, myGroup("first")?.id)
    assertEquals("open", myGroup("second")?.id)
    assertEquals(listOf(first.groupId), groups("first").map { it.id })
  }

  @Test
  fun observeMyGroup_ofAPrivateEventTheMemberWasRemovedFrom_stillShowsTheGroup() = runBlocking {
    val uid = signIn(STUDENT_EMAIL)
    // Not in allowedUids, as once the organizers removed them, but still in the group.
    seed("private", event().copy(isPrivate = true))
    seedGroup("private", "group", listOf(FIRST_UID, uid))

    val group = myGroup("private")

    assertEquals("group", group?.id)
    assertEquals(listOf(FIRST_UID, uid), group?.memberUids)
    // The server's answer, not a cached copy of the group myGroup just read.
    val eventGroups = timed {
      repository.observeGroups("private").first {
        it !is GroupsResult.Loading && (it !is GroupsResult.Success || !it.fromCache)
      }
    }
    assertEquals(GroupsResult.UnexpectedError, eventGroups)
  }

  @Test
  fun leaveGroup_ofAPrivateEventTheMemberWasRemovedFrom_removesThemAndTheirMarker() = runBlocking {
    val outsider = emulator.signInVerifiedUser(OTHER_STUDENT_EMAIL, auth = RivalApp.auth).uid
    val uid = signIn(STUDENT_EMAIL)
    // Not in allowedUids, as once the organizers removed them, but still in the group.
    seed("private", event().copy(isPrivate = true))
    seedGroup("private", "group", listOf(FIRST_UID, uid))

    assertEquals(
        GroupWriteResult.NotFound,
        timed { rivalRepository.leaveGroup("private", "group") },
    )
    assertEquals(
        GroupWriteResult.Success("group"),
        timed { repository.leaveGroup("private", "group") },
    )

    assertEquals(null, myGroup("private"))
    assertTrue(emulator.existsAsAdmin(groupsOf("private"), "group"))
    assertFalse(hasMarker("private", uid))
    assertTrue(hasMarker("private", FIRST_UID))
    assertFalse(hasMarker("private", outsider))
  }

  @Test
  fun observeMyGroup_withoutAGroupOfAnEventTheStudentCannotRead_isNoGroup() = runBlocking {
    signIn(STUDENT_EMAIL)
    seed("private", event().copy(isPrivate = true))
    seedGroup("private", "group", listOf(FIRST_UID))

    assertEquals(null, myGroup("private"))
  }

  @Test
  fun observeMyGroups_listsTheStudentsGroupsOfEveryEvent_evenOnesTheyCanNoLongerRead() =
      runBlocking {
        val uid = signIn(STUDENT_EMAIL)
        seed("public")
        // Not in allowedUids, as once the organizers removed them; "deleted" has no event anymore.
        seed("private", event().copy(isPrivate = true))
        seedGroup("public", "mine", listOf(FIRST_UID, uid))
        seedGroup("public", "theirs", listOf(SECOND_UID, THIRD_UID))
        seedGroup("private", "kept", listOf(uid))
        seedGroup("private", "hidden", listOf(THIRD_UID))
        seedGroup("deleted", "orphan", listOf(SECOND_UID, uid))

        val result = myGroups()

        assertTrue("Expected the student's groups, got $result", result is MyGroupsResult.Success)
        val groups = (result as MyGroupsResult.Success).groups
        // Created at the same time, so in the order of their IDs.
        assertEquals(
            listOf("private" to "kept", "public" to "mine", "deleted" to "orphan"),
            groups.map { it.eventId to it.id },
        )
        assertEquals(listOf(FIRST_UID, uid), groups.single { it.id == "mine" }.memberUids)
      }

  @Test
  fun observeMyGroups_followsJoinsLeavesAndMemberChanges_whileCollecting() = runBlocking {
    val uid = signIn(STUDENT_EMAIL)
    seed("public")
    seed("second")
    seedGroup("second", "theirs", listOf(FIRST_UID))
    val shown = MutableStateFlow<MyGroupsResult>(MyGroupsResult.Loading)
    val open = launch { repository.observeMyGroups().collect { shown.value = it } }
    try {
      shown.awaitGroups()

      val started = timed { repository.createGroup("public") }
      assertTrue("Expected a new group, got $started", started is GroupWriteResult.Success)
      val mine = (started as GroupWriteResult.Success).groupId
      shown.awaitGroups("public/$mine: $uid")

      // Another student joins it from a second phone: the member list changes.
      val rival = emulator.signInVerifiedUser(OTHER_STUDENT_EMAIL, auth = RivalApp.auth).uid
      assertEquals(
          GroupWriteResult.Success(mine),
          timed { rivalRepository.joinGroup("public", mine) },
      )
      shown.awaitGroups("public/$mine: $uid, $rival")

      // A group of another event; it was created later (2030), so it is listed after.
      assertEquals(
          GroupWriteResult.Success("theirs"),
          timed { repository.joinGroup("second", "theirs") },
      )
      shown.awaitGroups("public/$mine: $uid, $rival", "second/theirs: $FIRST_UID, $uid")

      assertEquals(GroupWriteResult.Success(mine), timed { repository.leaveGroup("public", mine) })
      shown.awaitGroups("second/theirs: $FIRST_UID, $uid")
    } finally {
      open.cancel()
    }
  }

  @Test
  fun observeMyGroups_skipsGroupsCollectionsOutsideAnEvent() = runBlocking {
    val uid = signIn(STUDENT_EMAIL)
    seedGroup("deleted", "mine", listOf(uid))
    // Only an admin can store these, but the query across events matches any `groups` collection.
    val stray =
        mapOf(
            "capacity" to GROUP_CAPACITY.toLong(),
            "memberUids" to listOf(uid),
            "createdBy" to uid,
            "createdAt" to Instant.parse("2030-02-01T12:00:00Z"),
        )
    emulator.createAsAdmin(GROUPS_COLLECTION, "top-level", stray)
    emulator.createAsAdmin("clubs/club-1/$GROUPS_COLLECTION", "elsewhere", stray)
    emulator.createAsAdmin(
        "$EVENTS_COLLECTION/deleted/photos/photo-1/$GROUPS_COLLECTION",
        "below",
        stray,
    )

    val result = myGroups()

    assertTrue("Expected the student's groups, got $result", result is MyGroupsResult.Success)
    assertEquals(
        listOf("deleted" to "mine"),
        (result as MyGroupsResult.Success).groups.map { it.eventId to it.id },
    )
  }

  @Test
  fun observeMyGroups_withoutAnyGroup_isEmpty() = runBlocking {
    signIn(STUDENT_EMAIL)
    seed("public")
    seedGroup("public", "theirs", listOf(FIRST_UID))

    assertEquals(MyGroupsResult.Success(emptyList(), fromCache = false), myGroups())
  }

  @Test
  fun anAssociation_cannotReachGroups() = runBlocking {
    val uid = signIn(ASSOCIATION_EMAIL)
    emulator.createAsAdmin(
        USERS_COLLECTION,
        uid,
        mapOf("uid" to uid, "accountType" to "association", "isAssociationVerified" to true),
    )
    seed(
        "own",
        event()
            .copy(
                createdBy = uid,
                organizerIds = listOf(uid),
                allowedUids = listOf(uid),
                isAssociationEvent = true,
            ),
    )
    seedGroup("own", "group", listOf(FIRST_UID))

    // It reads its own event, so the marker read is the first one refused.
    assertEquals(GroupWriteResult.UnexpectedError, timed { repository.createGroup("own") })
    assertEquals(GroupWriteResult.NotFound, timed { repository.joinGroup("own", "group") })
    assertEquals(
        GroupsResult.UnexpectedError,
        timed { repository.observeGroups("own").first { it !is GroupsResult.Loading } },
    )
    assertEquals(MyGroupsResult.UnexpectedError, myGroups())
    assertFalse(hasMarker("own", uid))
  }

  private fun groupsOf(eventId: String) = "$EVENTS_COLLECTION/$eventId/$GROUPS_COLLECTION"

  private fun markersOf(eventId: String) = "$EVENTS_COLLECTION/$eventId/$GROUP_MEMBERS_COLLECTION"

  /** A second app on the emulators, for a second student signed in at the same time. */
  private object RivalApp {
    val app: FirebaseApp =
        FirebaseApp.initializeApp(
            InstrumentationRegistry.getInstrumentation().targetContext,
            FirebaseOptions.Builder()
                .setProjectId(FirebaseEmulator.PROJECT_ID)
                .setApplicationId("1:000000000000:android:0000000000000000")
                .setApiKey("demo-api-key")
                .build(),
            "group-rival",
        )

    val firestore: FirebaseFirestore =
        FirebaseFirestore.getInstance(app).apply {
          useEmulator(FirebaseEmulator.HOST, FirebaseEmulator.FIRESTORE_PORT)
          firestoreSettings = firestoreSettings { setLocalCacheSettings(memoryCacheSettings {}) }
        }

    val auth: FirebaseAuth =
        FirebaseAuth.getInstance(app).apply {
          useEmulator(FirebaseEmulator.HOST, FirebaseEmulator.AUTH_PORT)
        }
  }

  private companion object {
    /** Fictional accounts and events: no real user data in tests. */
    const val STUDENT_EMAIL = "test.student@epfl.ch"
    const val OTHER_STUDENT_EMAIL = "other.student@epfl.ch"
    const val LATE_STUDENT_EMAIL = "late.student@epfl.ch"
    const val ASSOCIATION_EMAIL = "test.association@example.com"
    const val ORGANIZER_UID = "fictional-organizer"
    const val FIRST_UID = "fictional-student-1"
    const val SECOND_UID = "fictional-student-2"
    const val THIRD_UID = "fictional-student-3"
    const val POLL_MS = 200L
    const val TIMEOUT_MS = 15_000L

    /** A group chat message's time, before the emulator's clock, as a marker's must be. */
    val SENT_AT: Instant = Instant.parse("2026-01-01T10:00:00Z")

    fun event() = emulatorPublicEvent(ORGANIZER_UID, Instant.parse("2030-03-02T18:00:00Z"))
  }
}
