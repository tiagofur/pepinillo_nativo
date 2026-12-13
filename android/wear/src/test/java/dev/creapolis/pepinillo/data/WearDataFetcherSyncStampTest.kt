package dev.creapolis.pepinillo.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearDataFetcherSyncStampTest {

    @Test
    fun `reading the cache without a phone is not a sync`() {
        assertFalse(WearDataFetcher.countsAsSync(itemCount = 0, phoneConnected = false))
        assertFalse(WearDataFetcher.countsAsSync(itemCount = 5, phoneConnected = false))
        assertFalse(WearDataFetcher.countsAsSync(itemCount = 0, phoneConnected = true))
    }

    @Test
    fun `data from a connected phone is a sync`() {
        assertTrue(WearDataFetcher.countsAsSync(itemCount = 5, phoneConnected = true))
    }
}
