package app.tabguard.core.match

/** Cased BERT vocabulary with the special tokens used by RuBERT tiny2. */
class WordPiece(vocabulary: List<String>) {
    private val ids = vocabulary.withIndex().associate { it.value to it.index.toLong() }

    init {
        require(ids["[UNK]"] == 1L && ids["[CLS]"] == 2L && ids["[SEP]"] == 3L)
    }

    fun encode(text: String): LongArray {
        val result = LongArray(64)
        var size = 1
        result[0] = 2
        for (m in tokens.findAll(text.take(4096).replace(controls, ""))) {
            val word = m.value
            val before = size
            var start = 0
            while (start < word.length && size < result.lastIndex) {
                var end = if (word.length <= 100) word.length else 0
                var id: Long? = null
                while (end > start) {
                    val piece = word.substring(start, end)
                    id = ids[if (start == 0) piece else "##$piece"]
                    if (id != null) break
                    end--
                }
                if (id == null) {
                    size = before
                    result[size++] = 1
                    break
                }
                result[size++] = id
                start = end
            }
            if (size == result.lastIndex) break
        }
        result[size++] = 3
        return result.copyOf(size)
    }

    private companion object {
        val controls = Regex("""[\p{Cf}\u0000\uFFFD]""")
        val tokens = Regex("""[\p{L}\p{M}\p{N}]+|[^\s\p{Z}]""")
    }
}
