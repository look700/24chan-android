package app.chan24.android.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CountryFlagEmojiTest {
    @Test fun convertsTwoLetterCodes() {
        assertEquals("\uD83C\uDDF7\uD83C\uDDFA", countryFlagEmoji("ru"))
        assertEquals("\uD83C\uDDFA\uD83C\uDDF8", countryFlagEmoji("US"))
    }

    @Test fun rejectsUnknownAndInvalidCodes() {
        assertNull(countryFlagEmoji("XX"))
        assertNull(countryFlagEmoji(null))
        assertNull(countryFlagEmoji("R"))
        assertNull(countryFlagEmoji("1a"))
    }
}
