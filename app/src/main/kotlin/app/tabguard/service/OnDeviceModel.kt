package app.tabguard.service

import android.content.res.AssetManager
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import app.tabguard.core.match.NeuralFilter
import app.tabguard.core.match.WordPiece
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.coroutines.CoroutineContext
import kotlin.math.exp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ModelState { IDLE, READY, UNAVAILABLE }

/** Shared by service reconnects for the life of the app process. Never caches user text. */
class OnDeviceModel(private val assets: AssetManager) {
    private val status = MutableStateFlow(ModelState.IDLE)
    val state = status.asStateFlow()
    private val session by lazy {
        val mapped = assets.openFd("rubert/text.onnx").use { fd ->
            fd.createInputStream().use { stream ->
                stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
            }
        }
        val vocab = assets.open("rubert/vocab.txt").bufferedReader().use { it.readLines() }
        val labels = assets.open("rubert/positive.txt").bufferedReader().use { it.readLines().map(String::toInt).toSet() }
        RubertSession(mapped, vocab, labels)
    }

    fun warmUp() {
        evaluate("проверка")
    }

    fun filter(context: CoroutineContext) = NeuralFilter { text ->
        context.ensureActive()
        evaluate(text)
    }

    @Synchronized
    private fun evaluate(text: String): Double {
        if (status.value == ModelState.UNAVAILABLE) return 0.0
        try {
            val result = session.score(text)
            status.value = ModelState.READY
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No logging of input, URL, inference messages or tokens.
        } catch (_: LinkageError) {
            // Native runtime not supported by this device.
        } catch (_: OutOfMemoryError) {
            // Never keep retrying model allocation under memory pressure.
        }
        status.value = ModelState.UNAVAILABLE
        return 0.0
    }
}

class RubertSession(model: ByteBuffer, vocab: List<String>, private val positive: Set<Int>) {
    private val tokenizer = WordPiece(vocab)
    private val env = OrtEnvironment.getEnvironment()
    // The native options must live at least as long as their session.
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(1)
        setInterOpNumThreads(1)
        addConfigEntry("session.intra_op.allow_spinning", "0")
    }
    private val session = env.createSession(model, options)

    fun score(text: String): Double {
        val input = arrayOf(tokenizer.encode(text))
        OnnxTensor.createTensor(env, input).use { tensor ->
            session.run(mapOf("ids" to tensor)).use { result ->
                val logits = (result[0].value as Array<*>).single() as FloatArray
                require(logits.size == 393)
                return probability(logits, positive)
            }
        }
    }

    companion object {
        fun probability(logits: FloatArray, positive: Set<Int>): Double {
            val peak = logits.max()
            var total = 0.0
            var selected = 0.0
            for ((i, v) in logits.withIndex()) {
                val weight = exp((v - peak).toDouble())
                total += weight
                if (i in positive) selected += weight
            }
            return selected / total
        }
    }
}
