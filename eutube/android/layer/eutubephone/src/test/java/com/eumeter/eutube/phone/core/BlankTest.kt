package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A place that has nothing says why and offers the next step: never a bare blank. The data layer
 * here answers the way SmartTube's content service does when YouTube gives a signed-out visitor
 * no Home, when YouTube refuses, and when a connection is refused: it just finishes, with no
 * shelves and no error (YouTubeContentService.emitGroups after RetrofitHelper.get gave null).
 */
class BlankTest {
    private val data = FakeData()
    private var last: HomeState = HomeState.Loading
    private val model = HomeModel(data) { last = it }
    private val blank get() = (model.state as HomeState.Empty).blank

    @Test fun `home that finishes with nothing while signed out says so and offers signing in first`() {
        model.open(Section.HOME)
        data.asks[0].onDone()
        assertEquals(Blank(Why.HOME_SIGNED_OUT, listOf(Step.SIGN_IN, Step.TRY_AGAIN)), blank)
        assertEquals(model.state, last)
    }

    @Test fun `a start on an empty signed-out home goes to music, a tap on home stays and says why`() {
        model.open(Section.HOME)
        data.asks[0].onDone()
        assertEquals(Section.MUSIC, Blanks.startInstead(Section.HOME, blank, tapped = false))
        assertEquals(null, Blanks.startInstead(Section.HOME, blank, tapped = true))
        assertEquals(null, Blanks.startInstead(Section.MUSIC, blank, tapped = false))
        assertEquals(null, Blanks.startInstead(Section.HOME, Blank(Why.OFFLINE, listOf(Step.TRY_AGAIN)), tapped = false))
        assertEquals(null, Blanks.startInstead(Section.HOME, Blank(Why.NOTHING_CAME, listOf(Step.TRY_AGAIN)), tapped = false))
    }

    @Test fun `home that finishes with nothing while signed in offers only trying again`() {
        data.signed = true
        model.open(Section.HOME)
        data.asks[0].onDone()
        assertEquals(Blank(Why.NOTHING_CAME, listOf(Step.TRY_AGAIN)), blank)
    }

    @Test fun `another section with nothing while signed out offers trying again, then signing in`() {
        model.open(Section.MUSIC)
        data.asks[0].onDone()
        assertEquals(Blank(Why.NOTHING_CAME, listOf(Step.TRY_AGAIN, Step.SIGN_IN)), blank)
    }

    @Test fun `following nobody and an account's history are said as what they are`() {
        model.open(Section.CREATORS)
        data.asks[0].onDone()
        assertEquals(Blank(Why.FOLLOWS_NOBODY, listOf(Step.SIGN_IN)), blank)
        data.following = true                      // followed in eutube, and the feeds gave nothing: not "nobody"
        model.open(Section.FOLLOWING)
        data.asks[1].onDone()
        assertEquals(Why.NOTHING_CAME, blank.why)
        model.open(Section.HISTORY)
        data.asks[2].onDone()
        assertEquals(Why.HISTORY_SIGNED_OUT, blank.why)
    }

    @Test fun `no connection is said before anything else`() {
        data.connected = false
        model.open(Section.HOME)
        data.asks[0].onDone()
        assertEquals(Blank(Why.OFFLINE, listOf(Step.TRY_AGAIN)), blank)
    }

    @Test fun `a failure without a connection is marked offline`() {
        data.connected = false
        model.open(Section.NEWS)
        data.asks[0].onError("Unable to resolve host")
        assertEquals(HomeState.Failed("Unable to resolve host", offline = true), model.state)
    }

    @Test fun `shelves of things that are not videos are counted, and said instead of nothing`() {
        model.open(Section.MUSIC)
        data.asks[0].onBatch(listOf(Shelf("Charts", emptyList(), leftOut = 8), Shelf("Mixes", emptyList(), leftOut = 4)))
        data.asks[0].onBatch(listOf(Shelf("Albums", emptyList(), leftOut = 3)))
        data.asks[0].onDone()
        assertEquals(Blank(Why.NOT_VIDEOS, listOf(Step.TRY_AGAIN), leftOut = 15), blank)
    }

    @Test fun `what was left out does not make a place with videos empty`() {
        model.open(Section.MUSIC)
        data.asks[0].onBatch(listOf(Shelf("Charts", emptyList(), leftOut = 8), shelf("Videos", "a", "b")))
        data.asks[0].onDone()
        assertEquals(listOf("Videos"), (model.state as HomeState.Shown).shelves.map { it.title })
    }

    @Test fun `the count starts again with each load`() {
        model.open(Section.MUSIC)
        data.asks[0].onBatch(listOf(Shelf("Charts", emptyList(), leftOut = 8)))
        data.asks[0].onDone()
        model.refresh()
        data.asks[1].onDone()
        assertEquals(Why.NOTHING_CAME, blank.why)
    }

    @Test fun `a channel with nothing offers trying again and no sign-in`() {
        model.openChannel("UC1")
        data.asks[0].onDone()
        assertEquals(Blank(Why.NOTHING_CAME, listOf(Step.TRY_AGAIN)), blank)
    }

    @Test fun `every empty place of every section offers at least one step`() {
        for (section in Section.values()) for (signed in listOf(false, true)) for (online in listOf(false, true)) for (left in listOf(0, 3))
            assertTrue(Blanks.of(section, signed, online, left).steps.isNotEmpty())
    }
}

class SignInModelTest {
    private val accounts = FakeAccounts()
    private val seen = ArrayList<SignInState>()
    private fun model() = SignInModel(accounts) { seen += it }

    @Test fun `nothing is asked until a code is asked for`() {
        val model = model()
        assertEquals(SignInState.SignedOut(), model.state)
        assertTrue(accounts.asks.isEmpty())
    }

    @Test fun `the code is shown, and the wait ends signed in`() {
        val model = model()
        model.start()
        assertEquals(SignInState.Asking, model.state)
        accounts.asks[0].onCode(" ABC-DEF-GHI ")
        assertEquals(SignInState.Code("ABC-DEF-GHI"), model.state)
        accounts.signed = true; accounts.named = "Ada"
        accounts.asks[0].onDone()
        assertEquals(SignInState.SignedIn("Ada"), model.state)
    }

    @Test fun `asking twice asks once`() {
        val model = model()
        model.start(); model.start()
        accounts.asks[0].onCode("X")
        model.start()
        assertEquals(1, accounts.asks.size)
    }

    @Test fun `a failure says why and can be tried again`() {
        val model = model()
        model.start()
        accounts.asks[0].onError("User code result is empty")
        assertEquals(SignInState.SignedOut("User code result is empty"), model.state)
        model.start()
        assertEquals(2, accounts.asks.size)
    }

    @Test fun `done without an account is not signed in`() {
        val model = model()
        model.start()
        accounts.asks[0].onDone()
        assertEquals(SignInState.SignedOut(""), model.state)
    }

    @Test fun `giving up stops the wait, and its late answer changes nothing`() {
        val model = model()
        model.start()
        accounts.asks[0].onCode("X")
        model.cancel()
        assertTrue(accounts.asks[0].cancelled)
        assertEquals(SignInState.SignedOut(), model.state)
        accounts.signed = true
        accounts.asks[0].onDone()
        assertEquals(SignInState.SignedOut(), model.state)
    }

    @Test fun `leaving the screen stops the wait`() {
        val model = model()
        model.start()
        model.close()
        assertTrue(accounts.asks[0].cancelled)
    }

    @Test fun `signed in already, it says who and can sign out`() {
        accounts.signed = true; accounts.named = "Ada"
        val model = model()
        assertEquals(SignInState.SignedIn("Ada"), model.state)
        model.start()
        assertTrue(accounts.asks.isEmpty())
        model.signOut()
        assertEquals(1, accounts.signedOut)
        assertEquals(SignInState.SignedOut(), model.state)
    }
}
