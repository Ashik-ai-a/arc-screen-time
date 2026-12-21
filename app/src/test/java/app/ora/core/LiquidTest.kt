package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidTest {

    private val min = 60_000L

    @Test
    fun `nothing shows in the first half of the limit`() {
        assertEquals(LiquidState(0f, false, 31 * min), Liquid.state(29 * min, 60 * min, 0))
    }

    @Test
    fun `drips grow through the second half`() {
        assertEquals(0.5f, Liquid.state(45 * min, 60 * min, 0).level, 0.001f)
        assertEquals(0.9f, Liquid.state(57 * min, 60 * min, 0).level, 0.001f)
    }

    @Test
    fun `the wall comes up at the limit`() {
        assertEquals(LiquidState(1f, true, 0), Liquid.state(60 * min, 60 * min, 0))
    }

    @Test
    fun `bought time moves the wall back and keeps the drips full`() {
        val s = Liquid.state(65 * min, 60 * min, 10 * min)
        assertEquals(LiquidState(1f, false, 5 * min), s)
        assertTrue(Liquid.state(70 * min, 60 * min, 10 * min).wall)
    }

    @Test
    fun `no limit means no liquid`() {
        assertEquals(0f, Liquid.state(500 * min, 0, 0).level, 0f)
        assertFalse(Liquid.state(500 * min, 0, 0).wall)
    }

    @Test
    fun `limits survive being saved and read back`() {
        val limits = mapOf("com.instagram.android" to 60, "com.google.android.youtube" to 120)
        assertEquals(limits, Liquid.parseLimits(Liquid.formatLimits(limits)))
        assertEquals(emptyMap<String, Int>(), Liquid.parseLimits(setOf("broken", "|5", "a.b|zero", "a.b|0")))
    }

    @Test
    fun `a payment counts only when the UPI app says success`() {
        assertTrue(Liquid.upiSucceeded("txnId=AXI123&responseCode=00&Status=SUCCESS&txnRef=1"))
        assertTrue(Liquid.upiSucceeded("status=Success"))
        assertFalse(Liquid.upiSucceeded("txnId=&Status=FAILURE"))
        assertFalse(Liquid.upiSucceeded("Status=SUBMITTED"))
        assertFalse(Liquid.upiSucceeded(null))
        assertFalse(Liquid.upiSucceeded(""))
    }

    @Test
    fun `pending, failed and backed-out payments are told apart`() {
        assertEquals(UpiOutcome.PENDING, Liquid.upiOutcome("txnId=1&Status=SUBMITTED"))
        assertEquals(UpiOutcome.PENDING, Liquid.upiOutcome("status=pending"))
        assertEquals(UpiOutcome.FAILED, Liquid.upiOutcome("Status=FAILURE&responseCode=ZD"))
        assertEquals(UpiOutcome.FAILED, Liquid.upiOutcome("txnId=1&responseCode=U16"))
        assertEquals(UpiOutcome.CANCELLED, Liquid.upiOutcome(null))
        assertEquals(UpiOutcome.CANCELLED, Liquid.upiOutcome("  "))
        assertEquals(UpiOutcome.PAID, Liquid.upiOutcome("Status=SUCCESS"))
    }

    @Test
    fun `UPI IDs are checked for shape`() {
        assertTrue(Liquid.looksLikeUpiId("ashik.p@okhdfcbank"))
        assertTrue(Liquid.looksLikeUpiId(" 9876543210@ybl "))
        assertFalse(Liquid.looksLikeUpiId("ashik"))
        assertFalse(Liquid.looksLikeUpiId("ashik@"))
        assertFalse(Liquid.looksLikeUpiId("a b@ybl"))
    }
}
