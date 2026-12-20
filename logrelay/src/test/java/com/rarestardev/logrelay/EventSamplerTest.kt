package com.rarestardev.logrelay

import com.rarestardev.logrelay.model.RecordType
import com.rarestardev.logrelay.privacy.EventSampler
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventSamplerTest {

    @Test
    fun `errors warnings crashes anrs api and player errors always bypass sampling`() {
        val sampler = EventSampler(sampleRate = 0.0, minLogLevel = "ERROR")

        assertTrue(sampler.shouldRecord(RecordType.CRASH, "ERROR"))
        assertTrue(sampler.shouldRecord(RecordType.ANR, "ERROR"))
        assertTrue(sampler.shouldRecord(RecordType.API_ERROR, "ERROR"))
        assertTrue(sampler.shouldRecord(RecordType.PLAYER_ERROR, "ERROR"))
        assertTrue(sampler.shouldRecord(RecordType.LOG, "WARNING"))
        assertTrue(sampler.shouldRecord(RecordType.LOG, "ERROR"))
        assertTrue(sampler.shouldRecord(RecordType.LOG, "ASSERT"))
    }

    @Test
    fun `minLogLevel filters verbose and debug logs while keeping info`() {
        val sampler = EventSampler(sampleRate = 1.0, minLogLevel = "INFO")

        assertFalse(sampler.shouldRecord(RecordType.LOG, "VERBOSE"))
        assertFalse(sampler.shouldRecord(RecordType.LOG, "DEBUG"))
        assertTrue(sampler.shouldRecord(RecordType.LOG, "INFO"))
        assertTrue(sampler.shouldRecord(RecordType.EVENT, "INFO"))
    }

    @Test
    fun `sampleRate probabilistically filters routine events and screens`() {
        val values = listOf(0.05, 0.25, 0.80, 0.09).iterator()
        val sampler = EventSampler(
            sampleRate = 0.10,
            minLogLevel = "VERBOSE",
            randomProvider = { values.next() },
        )

        assertTrue(sampler.shouldRecord(RecordType.EVENT, "INFO"))   // 0.05 < 0.10
        assertFalse(sampler.shouldRecord(RecordType.SCREEN, "INFO")) // 0.25 >= 0.10
        assertFalse(sampler.shouldRecord(RecordType.LOG, "DEBUG"))   // 0.80 >= 0.10
        assertTrue(sampler.shouldRecord(RecordType.EVENT, "INFO"))   // 0.09 < 0.10
    }
}
