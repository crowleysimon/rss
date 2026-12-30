package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.assertConsumed
import com.crowleysimon.rss.testing.dispatchKey
import com.crowleysimon.rss.testing.dispatchKeyDown
import com.crowleysimon.rss.testing.dispatchKeyUp
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The key-repeat contract, end to end through the real `MainActivity`.
 *
 * `KeyRepeatTest` pins the pure predicate; this pins the consequence. Android delivers
 * a held key as a stream of `KeyDown`s whose `repeatCount` climbs from 1, and
 * `performKeyInput`'s `pressKey` can only ever send `repeatCount = 0`, so a held key
 * has to be injected through the activity's own `dispatchKeyEvent`. That is the only
 * way to reach the regression this family shipped for years: an unguarded ACTION key
 * re-fires at key-repeat rate, so holding OK re-deletes, re-subscribes, or re-opens a
 * screen. See `ui/components/KeyRepeat.kt`.
 *
 * Every test that pins "acted once" also proves the action is a real two-way toggle by
 * driving it back with an initial press, so "acted once" cannot pass on a row that
 * simply did nothing.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class KeyRepeatFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var clock: Clock

    private var feedId: String = ""

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            feedId = repository.addFeed(
                title = FEED_TITLE,
                feedUrl = "https://repeat.example/feed.xml",
                siteUrl = "https://repeat.example",
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val publishedAt = clock.millis()
            repository.upsertArticle(
                article(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    title = ARTICLE_TITLE,
                    publishedAt = publishedAt,
                ),
            )
        }
    }

    @Test
    fun theGlobalKeysAreConsumedAndBackAtTheRootFinishesTheApp() {
        openTimeline()

        // Call is unassigned on the timeline (guidelines §1 records RSS Call as "—"),
        // and MainActivity still consumes it so the platform's dialer never opens.
        // Consuming an unassigned global is the family behaviour (Clock's `#` is the
        // other example), so this asserts what the app actually does.
        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call at the root")

        // `*` opens More and `#` opens Search; both are consumed at the root. Each is
        // driven back to the root so the next key really is pressed at the root.
        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* at the root")
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# at the root")
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)

        // Back is deliberately NOT asserted as unconsumed: the Activity boundary reports
        // BACK as consumed (MainActivity has no KEYCODE_BACK branch, so the framework's
        // own onKeyDown claims it), and a non-consumption assertion could never hold.
        // Assert the consequence instead: RssRoot's BackHandler is disabled at the root
        // (canGoBack is false), so Back has nothing to pop and the activity finishes.
        // `isFinishing` is the honest readout — the lifecycle stays RESUMED for the frame,
        // so asserting RESUMED would pass with or without the mutation.
        dispatch(KeyEvent.KEYCODE_BACK)
        assertTrue(
            "Back at the root has nothing to pop, so it finishes the app",
            composeRule.activity.isFinishing,
        )
    }

    @Test
    fun heldOkOnTheStarRowStarsTheArticleOnceAndOnlyOnce() {
        openArticleActions()
        composeRule.onNodeWithText("1 Star").assertIsDisplayed()

        holdKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitUntil(timeoutMillis = 5_000) { articleIsStarred() }

        // An unguarded handler toggles four times here and lands back on unstarred, so
        // this assertion fails the moment the guard is removed.
        assertTrue("held OK should have starred the article exactly once", articleIsStarred())
        // The row's label is derived from the persisted flag, so it flips too.
        composeRule.waitUntilExactlyOneExists(hasText("1 Unstar"), timeoutMillis = 5_000)

        // The control: the row really is a two-way toggle, so one more initial press
        // unstars it. Without this, "acted once" would also pass if OK did nothing.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntil(timeoutMillis = 5_000) { !articleIsStarred() }
        assertFalse(articleIsStarred())
        composeRule.waitUntilExactlyOneExists(hasText("1 Star"), timeoutMillis = 5_000)
    }

    @Test
    fun heldOkOnSaveOfflineSavesTheArticleAndDoesNotSaveItTwice() {
        openArticleActions()
        // star 1, share 2, browser 3, mark unread 4, offline 5.
        repeat(4) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onNodeWithText("5 Save offline").assertIsDisplayed()

        holdKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitUntil(timeoutMillis = 5_000) { articleIsSavedOffline() }

        // Saved and then immediately un-saved is the failure mode a double fire produces.
        assertTrue("held OK should have saved the article offline exactly once", articleIsSavedOffline())
        composeRule.waitUntilExactlyOneExists(hasText("5 Remove offline"), timeoutMillis = 5_000)

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntil(timeoutMillis = 5_000) { !articleIsSavedOffline() }
        assertFalse(articleIsSavedOffline())
    }

    @Test
    fun heldCallInTheReaderTogglesTheStarOnceAndOnlyOnce() {
        openReader()

        // One press-and-hold is four KeyDowns. The initial one stars the article; the
        // three auto-repeats must do nothing, or the star lands back where it started.
        holdKey(KeyEvent.KEYCODE_CALL)
        composeRule.waitUntil(timeoutMillis = 5_000) { articleIsStarred() }
        assertTrue("held Call should have starred the article exactly once", articleIsStarred())

        // Press-and-hold again: exactly one more toggle, not four. A guard that only
        // fired on the very first press of the session, or one that let repeats through
        // an even number of times, would show up here.
        holdKey(KeyEvent.KEYCODE_CALL)
        composeRule.waitUntil(timeoutMillis = 5_000) { !articleIsStarred() }
        assertFalse("a second held Call should unstar exactly once", articleIsStarred())
    }

    @Test
    fun heldStarOpensMoreExactlyOnceSoBackLandsOnTheTimeline() {
        openTimeline()

        holdKey(KeyEvent.KEYCODE_STAR)
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)

        // Two pushes would stack a second More, so one Back would still show More.
        // Landing on the timeline is the proof the initial press alone opened it.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun heldPoundOpensSearchExactlyOnceSoBackLandsOnTheTimeline() {
        openTimeline()

        holdKey(KeyEvent.KEYCODE_POUND)
        // Repeats of the held key land in the already-focused query field, so the
        // prompt (a placeholder that hides once text exists) is not a stable marker.
        // The Results hint only exists on Search; Back landing on the timeline then
        // proves the initial press was the only one that pushed the screen.
        composeRule.waitUntilExactlyOneExists(hasText("Results"), timeoutMillis = 5_000)

        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun heldNumberShortcutRunsTheRowExactlyOnce() {
        openMore()
        // Row 2 is Feeds. A held "2" must navigate, and only once.
        holdKey(KeyEvent.KEYCODE_2)
        composeRule.waitUntilDoesNotExist(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Unfiled", substring = true).assertIsDisplayed()

        // Two activations would stack Feeds twice; one Back would still be in Feeds.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    @Test
    fun aHeldDirectionMovesFocusOncePerRepeatBecauseDirectionsAreNotGuarded() {
        openMore()

        // More has 7 rows (0..6). One press Down lands on row 2 (index 1: Feeds).
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()

        // From row 2, the initial press plus three repeats advances four rows to row 6
        // (index 5: Export OPML), and one more Down lands on row 7 (index 6: Settings).
        // A guarded direction would have advanced only one row during the hold (landing
        // on Mark all read instead of Settings).
        holdKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)
    }

    @Test
    fun aHeldOkOpensTheReaderExactlyOnceSoBackReturnsToTheTimeline() {
        openTimeline()
        // The timeline hands focus to the filter bar first; Down enters the list, which
        // is where OK opens an article.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }

        holdKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitUntilDoesNotExist(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()

        // A second push would leave a Reader underneath this one, so Back would still be
        // in the reader. Landing on the timeline is the proof that OK pushed once.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)

        // Opening marked the article read, so the default Unread filter now excludes it.
        // That persisted read flag is the second half of the proof: a duplicate push
        // would have run openArticle twice, which is harmless, but a duplicated screen
        // would have trapped Back in the reader.
        assertTrue(articleIsRead())
        composeRule.onNodeWithText("No articles here yet").assertIsDisplayed()
    }

    @Test
    fun aHeldOkInTheReaderOpensActionsExactlyOnceSoStarReturnsToTheReader() {
        openReader()

        holdKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("1 Star").assertIsDisplayed()

        // On ArticleActions the * key pops. If OK had pushed twice, one pop would land
        // back on ArticleActions and the reader's "Previous" hint would not be back.
        dispatch(KeyEvent.KEYCODE_STAR)
        composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    /**
     * `FilterBar`: OK and Enter on a field are an *action* -- they cycle the state filter or
     * push the source picker -- so a held key must fire them once.
     *
     * The state field is the one that can count the presses. It is the selected field on
     * arrival, and the filter cycles Unread -> All -> Starred -> Saved offline -> Unread, so
     * a bar that fired once per KeyDown would land back on Unread after a four-event hold.
     * The source field cannot be counted that way: the screen a push opens takes the focus,
     * so the repeats are delivered to *it* rather than pushing a second time, and a second
     * push is not something a user can see either.
     */
    @Test
    fun aHeldOkOnTheFilterBarCyclesTheStateFilterOnceAndOnlyOnce() {
        openTimeline()
        // The bar owns focus on arrival, with the state field selected.
        composeRule.onNodeWithText("State: Unread", substring = true).assertIsDisplayed()

        holdKey(KeyEvent.KEYCODE_DPAD_CENTER)

        // One press and hold is four KeyDowns, and only the first is a press. Four cycles
        // would be a full lap back to Unread, so landing on All is the proof it fired once.
        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText("State: Unread", substring = true).assertDoesNotExist()
        // Still on the timeline: the filter is a narrowing choice, not a navigation.
        composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    /**
     * `FilterBar`: Up and Down are *directions* and must stay unguarded. The bar's own Down
     * can only ever fire once -- it hands focus from the bar to the article list, and the
     * repeats after it belong to that list. So what this pins is the gesture the user
     * actually makes: holding Down walks the cursor down the rows, one row per repeat. A
     * guard anywhere on that path, the bar's handoff or the list's own Down, collapses the
     * walk to a single row, which is the regression family §1 exists to prevent.
     */
    @Test
    fun aHeldDownOnTheFilterBarWalksIntoTheListOncePerRepeatBecauseDirectionsAreNotGuarded() {
        // The cursor has to have somewhere to walk, and OK has to be able to say where it
        // ended up, so the timeline needs rows beyond the first.
        seedArticles()
        openTimeline()

        holdKey(KeyEvent.KEYCODE_DPAD_DOWN)
        // OK opens the row the cursor is on, which is how the cursor is read back.
        dispatch(KeyEvent.KEYCODE_DPAD_CENTER)

        // The first Down handed over to the list, so the three repeats walked the cursor to
        // row 4. A guarded direction would have moved it once, to row 2, and the reader
        // would be showing the second article.
        composeRule.onNodeWithText(ARTICLE_SEED_TITLES.last()).assertIsDisplayed()
    }

    /**
     * `FoldersScreen`: OK and Enter in the name field commit, and committing is an action, so
     * a held key must not repeat it. The repeats are visible here rather than merely
     * wasteful: the initial press loads the row's name into the field and moves focus
     * there, so every repeat that lands in the field commits the rename it just loaded and
     * empties the field again -- leaving the user holding OK on a rename that has already
     * finished, with nothing left to type into.
     */
    @Test
    fun aHeldOkOnAFolderRowOpensItForRenamingAndDoesNotCommitTheRename() {
        seedFolders()
        openFolders()

        holdKey(KeyEvent.KEYCODE_DPAD_CENTER)

        // The row is open for editing: the field holds the folder's name. An unguarded
        // commit empties it, which is the whole failure this pins.
        composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_NAMES.first())

        // The control: the field is live and a fresh OK still commits, so the assertion
        // above is about the repeats and not about a field that never took the name.
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED_FOLDER)
        dispatch(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitUntilExactlyOneExists(hasText("1 $RENAMED_FOLDER"), timeoutMillis = 5_000)
    }

    /**
     * `FeedDetailScreen`: OK on the Name row opens the inline rename editor, and the
     * repeats of the same hold must not commit the draft it just loaded -- committing
     * closes the editor before the user can type. Unlike FoldersScreen the draft starts
     * as the current title, so the stored title cannot show the difference; the open
     * editor still holding that title is the readout.
     */
    @Test
    fun aHeldOkOnTheFeedNameRowOpensTheRenameEditorAndDoesNotCommitIt() {
        openFeedDetail()

        // Name is row 2; OK opens the editor with the current title loaded.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        holdKey(KeyEvent.KEYCODE_DPAD_CENTER)

        // An unguarded handler commits on the first auto-repeat and closes the editor,
        // so this assertion fails the moment the guard is removed.
        composeRule.onNode(hasSetTextAction()).assertTextEquals(FEED_TITLE)

        // The control: the editor is live and a fresh OK still commits, so the assertion
        // above is about the repeats and not about an editor that never opened.
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED_FEED)
        dispatch(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitUntilExactlyOneExists(hasText("2 Name: $RENAMED_FEED"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { storedFeedTitle() == RENAMED_FEED }
        assertEquals(RENAMED_FEED, storedFeedTitle())
    }

    /**
     * `FoldersScreen`: Down is a *direction* and must stay unguarded. The first Down of the
     * hold is the screen's own -- it hands focus from the name field to the list -- and the
     * repeats after it walk the cursor down the rows. OK then loads the row the cursor is on
     * into the name field, which is the only readout this screen has for where the cursor
     * ended up, so the assertion cannot pass on a cursor that never moved. Guarding the
     * direction anywhere on that path leaves the user on row 2, unable to walk a list by
     * holding the key.
     *
     * (The screen's Left and Right reorder rows; that path has its own hold tests,
     * aHeldRightCarriesTheSelectedFolderDownOneRowPerRepeat and its Left counterpart,
     * which pin the order a hold produces.)
     */
    @Test
    fun aHeldDownWalksTheFolderRowsOncePerRepeatBecauseDirectionsAreNotGuarded() {
        seedFolders()
        // Leaves the cursor on row 1 with the list focused.
        openFolders()

        holdKey(KeyEvent.KEYCODE_DPAD_DOWN)
        dispatch(KeyEvent.KEYCODE_DPAD_CENTER)

        // The Down that handed over to the list did not move the cursor, so the four in the
        // hold walked it to row 5. A guarded direction would have moved the cursor once, to
        // row 2.
        composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_NAMES.last())
    }

    /**
     * `FoldersScreen`: Left and Right reorder the row under the cursor, and a direction
     * must fire on every repeat -- so a held key has to *keep* moving that row.
     *
     * The screen reorders by looking the row up at a fixed cursor index. Swapping two
     * rows changes what sits at that index, so the second press re-reads the list the
     * first press has already mutated, picks the *other* folder, and swaps the same
     * pair straight back. A held Right therefore ends where it began, and the user
     * cannot drag a folder anywhere by holding the key.
     *
     * Five rows and four presses: the row that starts on 1 has to end on 5. A cursor
     * that stays pinned to the index swaps 1-2, then 2-1, and the order is untouched.
     */
    @Test
    fun aHeldRightCarriesTheSelectedFolderDownOneRowPerRepeat() {
        seedFolders()
        // Leaves the cursor on row 1 with the list focused.
        openFolders()

        holdKey(KeyEvent.KEYCODE_DPAD_RIGHT)

        // Waiting on the renumbered first row is a node query, so it drains the main
        // looper and lets the writes behind the four swaps land before the read below.
        composeRule.waitUntilExactlyOneExists(hasText("1 ${FOLDER_NAMES[1]}"), timeoutMillis = 5_000)
        assertEquals(
            "a held Right should carry the selected folder to the bottom, not swap one pair back and forth",
            FOLDER_NAMES.drop(1) + FOLDER_NAMES.first(),
            runBlocking { folderNames() },
        )

        // The cursor travelled with the row rather than staying pinned to the row number.
        // OK loads the cursor's folder into the name field, which is this screen's only
        // readout of where the cursor ended up -- so a cursor left on row 1 while its
        // folder walked to row 5 shows up here as the wrong name. Asserting only the
        // stored order would pass even then: the DAO swap alone gets the order right.
        dispatch(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_NAMES.first())
    }

    /**
     * The same contract for the other direction, from the bottom row so there is
     * somewhere to go. Left is the branch that moves a folder *up*, and a guard or an
     * index-based cursor fails here just as it does for Right.
     */
    @Test
    fun aHeldLeftCarriesTheSelectedFolderUpOneRowPerRepeat() {
        seedFolders()
        openFolders()
        // Down to the last row, where Left has four rows of travel.
        holdKey(KeyEvent.KEYCODE_DPAD_DOWN)

        holdKey(KeyEvent.KEYCODE_DPAD_LEFT)

        composeRule.waitUntilExactlyOneExists(hasText("1 ${FOLDER_NAMES.last()}"), timeoutMillis = 5_000)
        assertEquals(
            "a held Left should carry the selected folder to the top, not swap one pair back and forth",
            listOf(FOLDER_NAMES.last()) + FOLDER_NAMES.dropLast(1),
            runBlocking { folderNames() },
        )
    }

    // --- helpers -------------------------------------------------------------------

    /**
     * What Android actually delivers for a held key: `DOWN(0), DOWN(1), …,
     * DOWN(repeats)`, then a **single** `UP(repeats)` — never an `UP` between the
     * repeats (a loop of `dispatch` would emit one, a burst no device produces).
     * Every ACTION key must fire exactly once across that whole stream. A test that only
     * sent `repeatCount = 3` would prove nothing: with no initial press there is nothing
     * to repeat, so the guard trivially holds.
     *
     * Each event goes in its own `performKeyInput` because a real remote delivers repeats
     * tens of milliseconds apart, and Compose only recomposes between frames. Batching them
     * into one input block collapses the whole stream into a single handler invocation and
     * silently under-counts how many times a row ran.
     */
    private fun holdKey(keyCode: Int, repeats: Int = 3) {
        dispatchDown(keyCode, 0)
        (1..repeats).forEach { dispatchDown(keyCode, it) }
        dispatchUp(keyCode, repeats)
    }

    private fun dispatch(keyCode: Int, repeatCount: Int = 0) {
        composeRule.onRoot().performKeyInput {
            composeRule.activity.dispatchKey(keyCode, repeatCount)
        }
    }

    private fun dispatchDown(keyCode: Int, repeatCount: Int) {
        composeRule.onRoot().performKeyInput {
            composeRule.activity.dispatchKeyDown(keyCode, repeatCount)
        }
    }

    private fun dispatchUp(keyCode: Int, repeatCount: Int) {
        composeRule.onRoot().performKeyInput {
            composeRule.activity.dispatchKeyUp(keyCode, repeatCount)
        }
    }

    /** [keyCode], returning whether the app consumed the press. */
    private fun keyConsumed(keyCode: Int, repeatCount: Int = 0): Boolean {
        var consumed = false
        composeRule.runOnUiThread {
            consumed = composeRule.activity.dispatchKey(keyCode, repeatCount)
        }
        composeRule.waitForIdle()
        return consumed
    }

    /**
     * Three more articles, newest first, so the timeline's rows read in the order
     * [ARTICLE_TITLE] then the seeds -- which is the order the cursor walks them in.
     */
    private fun seedArticles() {
        runBlocking {
            ARTICLE_SEED_TITLES.forEachIndexed { index, title ->
                repository.upsertArticle(
                    article(
                        id = "seed-article-$index",
                        feedId = feedId,
                        title = title,
                        publishedAt = clock.millis() - (index + 1) * 60_000L,
                    ),
                )
            }
        }
    }

    /** Five folders, so a cursor has somewhere to walk and a rename has a name to change. */
    private fun seedFolders() {
        runBlocking { FOLDER_NAMES.forEach { repository.addFolder(it) } }
    }

    /** Folders, with the list focused and the cursor on the first row. */
    private fun openFolders() {
        openMore()
        // Folders is row 3 of More.
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        // Wait for the rows before pressing Down: the focus assertion below names the
        // first row, so it has to be composed before the handoff.
        composeRule.waitUntilExactlyOneExists(hasText("1 ${FOLDER_NAMES.first()}", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntil(timeoutMillis = 5_000) { listHasFocus("1 ${FOLDER_NAMES.first()}") }
    }

    /** The seeded feed's detail screen (More -> Feeds -> row 1), with its list focused. */
    private fun openFeedDetail() {
        openMore()
        // Feeds is row 2 of More.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 $FEED_TITLE", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { listHasFocus("1 $FEED_TITLE") }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Folder: None", substring = true), timeoutMillis = 5_000)
        // The Name row reads back the loaded title, so waiting for it -- not just the
        // static Folder: None row -- proves the feed query has landed before the hold:
        // OK on the Name row only opens the editor once `feed` is non-null.
        composeRule.waitUntilExactlyOneExists(hasText("2 Name: $FEED_TITLE"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { listHasFocus("Refresh now") }
    }

    /** Whether some focused node has a descendant [label], which is how a list reads back as focused. */
    private fun listHasFocus(label: String): Boolean {
        val focused = SemanticsMatcher("focused") {
            it.config.getOrElse(SemanticsProperties.Focused) { false }
        }
        return composeRule.onAllNodes(
            focused.and(hasAnyDescendant(hasText(label, substring = true))),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().isNotEmpty()
    }

    /** The stored folder order, which is what the Feeds screen groups by. */
    private fun folderNames(): List<String> =
        runBlocking { repository.observeFolders().first().map { it.name } }

    /** The stored feed title, which the FeedDetail header and Name row read back. */
    private fun storedFeedTitle(): String? =
        runBlocking { repository.getFeed(feedId)?.title }

    private fun goBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun openTimeline() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
    }

    private fun openMore() {
        openTimeline()
        dispatch(KeyEvent.KEYCODE_STAR)
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun openReader() {
        openTimeline()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        // "Previous" is the reader's neighbour hint; the reader's own OK hint is "Actions".
        composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
    }

    private fun openArticleActions() {
        openReader()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("1 Star"), timeoutMillis = 5_000)
    }

    private fun articleIsStarred(): Boolean =
        runBlocking { repository.getArticle(ARTICLE_ID)!!.starred }

    private fun articleIsSavedOffline(): Boolean =
        runBlocking { repository.getArticle(ARTICLE_ID)!!.savedOffline }

    private fun articleIsRead(): Boolean =
        runBlocking { repository.getArticle(ARTICLE_ID)!!.read }

    private fun article(
        id: String,
        feedId: String,
        title: String,
        publishedAt: Long,
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        guid = id,
        title = title,
        author = null,
        link = "https://repeat.example/articles/$id",
        publishedAt = publishedAt,
        feedHtml = "<p>Readable body for the repeat test.</p>",
        extractedText = null,
        imageUrl = null,
        read = false,
        starred = false,
        savedOffline = false,
        firstSeenAt = publishedAt,
        updatedAt = publishedAt,
    )

    private companion object {
        const val ARTICLE_ID = "repeat-article"
        const val ARTICLE_TITLE = "Held key article"
        const val FEED_TITLE = "Repeat Feed"
        const val RENAMED_FEED = "Renamed Repeat Feed"
        const val RENAMED_FOLDER = "Foxtrot"
        val ARTICLE_SEED_TITLES = listOf("Second article", "Third article", "Fourth article")
        val FOLDER_NAMES = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo")
    }
}
