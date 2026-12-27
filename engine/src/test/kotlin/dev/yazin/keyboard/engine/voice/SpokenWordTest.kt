package dev.yazin.keyboard.engine.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenWordTest {
    private fun words(vararg w: Triple<Double, Double, String>) = w.map { SpokenWord(it.first.toFloat(), it.second.toFloat(), it.third) }

    @Test fun parsesTheNativeReply() {
        assertEquals(words(Triple(0.5, 0.75, "Hey,"), Triple(1.0, 1.5, "شلونك؟")), SpokenWord.parse("0.5\t0.75\tHey,\n1\t1.5\tشلونك؟\n"))
        assertEquals(emptyList<SpokenWord>(), SpokenWord.parse(""))
    }

    @Test fun nothingHeardIsEmpty() = assertEquals("", SpokenWord.text(listOf(emptyList(), emptyList())))

    @Test fun theOnlyReadingIsUsed() =
        assertEquals("إن شاء الله", SpokenWord.text(listOf(emptyList(), words(Triple(0.2, 0.4, "إن"), Triple(0.4, 0.5, "شاء"), Triple(0.5, 0.6, "الله")))))

    @Test fun aSentenceInEachLanguageKeepsBothInSpokenOrder() {
        val en = words(Triple(5.56, 5.6, "Good"), Triple(6.0, 6.44, "morning."))
        val ar = words(Triple(1.04, 1.2, "هلا"), Triple(1.2, 1.4, "أخوي."))
        assertEquals("هلا أخوي. Good morning.", SpokenWord.text(listOf(en, ar)))
    }

    @Test fun overTheSameSpeechTheFullerReadingWins() { // measured: Arabic speech the English model also made words of
        val ar = words(Triple(0.0, 0.16, "لا"), Triple(0.16, 0.52, "تقولين"), Triple(0.8, 1.0, "عمي،"), Triple(1.44, 1.6, "ما"), Triple(1.6, 1.84, "أحبه."))
        val en = words(Triple(0.08, 0.2, "Let's"), Triple(0.2, 0.24, "go"), Triple(0.44, 0.48, "in"), Triple(0.72, 0.76, "and"), Triple(1.04, 1.08, "me..."))
        assertEquals("لا تقولين عمي، ما أحبه.", SpokenWord.text(listOf(ar, en)))
        assertEquals("لا تقولين عمي، ما أحبه.", SpokenWord.text(listOf(en, ar)))
    }

    @Test fun theCutOffMarkIsDropped() =
        assertEquals("Yeah, that'll be all", SpokenWord.text(listOf(words(Triple(0.1, 0.2, "Yeah,"), Triple(0.6, 1.1, "that'll"), Triple(1.1, 1.12, "be"), Triple(1.12, 1.16, "all...")))))
}
