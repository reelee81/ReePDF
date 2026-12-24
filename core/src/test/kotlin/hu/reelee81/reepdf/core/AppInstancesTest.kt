package hu.reelee81.reepdf.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppInstancesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val phone by lazy { SharedFilesPhone(File(temp.root, "files/waiting_files.bin")) }
    private val first by lazy { phone.Screen("first") }
    private val second by lazy { phone.Screen("second") }

    private val shared = SharedFiles(listOf("doc:one"), "doc:one")

    @Test
    fun theFirstInstanceOwnsTheAppAndALaterOneStepsAside() {
        assertTrue(first.opens())

        assertFalse(second.opens())
        assertFalse(phone.Screen("third").opens(restored = true))
        assertTrue(first.ends())
    }

    @Test
    fun anInstanceThatSteppedAsideIsNoOwnerEvenAtItsEnd() {
        first.opens()
        second.opens()
        second.isClosing = true
        phone.instances.receive(shared)
        phone.settle()

        assertNull(second.takes())
        assertFalse(second.ends())

        assertEquals(shared, first.takes())
        assertTrue(first.ends())
    }

    @Test
    fun whoeverIsClosingIsNoLongerTheOwner() {
        first.opens()
        first.isClosing = true

        assertTrue(second.opens())
        assertFalse(first.ends())

        assertFalse(phone.Screen("third").opens())
        assertTrue(second.ends())
    }

    @Test
    fun theNextOneMayComeAfterTheEndToo() {
        first.opens()
        first.isClosing = true

        assertTrue(first.ends())
        assertFalse(first.ends())
        assertTrue(second.opens())
        assertTrue(second.ends())
    }

    @Test
    fun aRecreatedInstanceTakesOverFromItsFormerSelf() {
        first.opens()
        phone.instances.receive(shared)

        assertTrue(first.ends())
        assertTrue(second.opens(restored = true))
        phone.settle()

        assertEquals(shared, second.takes())
    }

    @Test
    fun aFreshInstanceLeavesItsPlaceToAnEarlierOneThatCanStillComeBack() {
        phone.suspended = 1

        assertFalse(first.opens())
        assertEquals(1, phone.looked)

        assertTrue(second.opens(restored = true))
        assertEquals(1, phone.looked)
    }

    @Test
    fun noEarlierInstanceIsLookedForWhileOneIsOpen() {
        first.opens()
        assertEquals(1, phone.looked)

        assertFalse(second.opens())

        assertEquals(1, phone.looked)
    }
}
