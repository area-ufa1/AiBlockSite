package app.tabguard.service

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.tabguard.core.match.WordPiece
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RubertAssetsTest {
    @Test fun vocabularyAndLabelsMatchTheMobileExport() {
        val assets = ApplicationProvider.getApplicationContext<Application>().assets
        val vocab = assets.open("rubert/vocab.txt").bufferedReader().use { it.readLines() }
        assertEquals(83828, vocab.size)
        val tokens = WordPiece(vocab)
        assertArrayEquals(longArrayOf(2,12175,679,71538,3), tokens.encode("тян эро"))
        assertArrayEquals(longArrayOf(2,33812,16982,37737,21064,330,1072,865,3), tokens.encode("влажная писечка тгк"))
        val positive = assets.open("rubert/positive.txt").bufferedReader().use { it.readLines().map(String::toInt).toSet() }
        assertEquals(107, positive.size)
        assertTrue(5 in positive && 21 in positive && 0 !in positive && 3 !in positive)
        assertTrue(assets.open("rubert/text.onnx").use { it.read() } >= 0)
    }

    @Test fun sumRelevantClassesAfterStableSoftmax() {
        val probs = RubertSession.probability(floatArrayOf(1000f, 1000f, 1000f, 1000f), setOf(1, 3))
        assertEquals(0.5, probs, 0.000001)
    }
}
