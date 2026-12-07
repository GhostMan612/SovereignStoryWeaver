package com.sovereign.storyweaver

import com.sovereign.storyweaver.audio.ServiceAuthToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** m-02 gates: the per-process service token validates only itself. */
class ServiceAuthTokenTest {

    @Test
    fun tokenValidatesOnlyItself() {
        val token = ServiceAuthToken.token
        assertTrue(token.length == 32) // 128 bits, hex
        assertTrue(ServiceAuthToken.isValid(token))
        assertFalse(ServiceAuthToken.isValid("not-the-token"))
        assertFalse(ServiceAuthToken.isValid(null))
        assertFalse(ServiceAuthToken.isValid(""))
        assertFalse(ServiceAuthToken.isValid("$token-x"))
    }

    @Test
    fun tokenIsStableWithinTheProcess() {
        assertEquals(ServiceAuthToken.token, ServiceAuthToken.token)
    }
}
