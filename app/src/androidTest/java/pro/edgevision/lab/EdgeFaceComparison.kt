package pro.edgevision.lab

import ai.onnxruntime.OrtEnvironment
import android.os.Build
import android.os.SystemClock
import org.json.JSONObject
import pro.edgevision.lab.inference.cosineSimilarity
import pro.edgevision.lab.ipc.EdgeFaceModel
import java.io.File
import java.security.MessageDigest
import kotlin.math.ceil

internal object EdgeFaceComparison {
    fun run(directory: File, rounds: Int): String {
        val files = listOf(File(directory, "baseline.onnx"), File(directory, "candidate.onnx"))
        val samples = File(directory, "inputs").listFiles { file -> file.isFile && file.extension == "rgb" }
            .orEmpty().sortedBy(File::getName)
        require(samples.isNotEmpty() && rounds >= samples.size * 2 && rounds <= 10_000)
        val inputs = samples.associate { file ->
            require(file.length() == 112L * 112 * 3) { "Expected packed 112x112 RGB bytes: ${file.name}" }
            file.name to file.readBytes()
        }
        val names = inputs.keys.toList()
        val durations = List(2) { LongArray(rounds) }
        val vectors = List(2) { mutableMapOf<String, FloatArray>() }
        val warmup = 12
        val threads = 2
        EdgeFaceModel(files[0], threads).use { baseline ->
            EdgeFaceModel(files[1], threads).use { candidate ->
                val models = listOf(baseline, candidate)
                for (step in -warmup until rounds) {
                    val pair = (step + warmup) / 2
                    val key = names[pair % names.size]
                    val first = (step + warmup) % 2
                    for (index in listOf(first, 1 - first)) {
                        val input = inputs.getValue(key)
                        val start = SystemClock.elapsedRealtimeNanos()
                        val vector = models[index].embedding(input)
                        val elapsed = SystemClock.elapsedRealtimeNanos() - start
                        require(vector.size == 512 && vector.all(Float::isFinite) && vector.any { it != 0f })
                        if (step >= 0) {
                            durations[index][step] = elapsed
                            vectors[index].putIfAbsent(key, vector)
                        }
                    }
                }
            }
        }
        val report = JSONObject()
            .put("device_model", Build.MODEL)
            .put("android_api", Build.VERSION.SDK_INT)
            .put("ort_runtime_version", OrtEnvironment.getEnvironment().version)
            .put("threads", threads)
            .put("warmup_per_model", warmup)
            .put("rounds_per_model", rounds)
            .put("inputs", inputs.size)
            .put("threshold", FaceIdentityStore.MATCH_THRESHOLD)
            .put("min_embedding_cosine", names.minOf { cosineSimilarity(vectors[0].getValue(it), vectors[1].getValue(it)) })
        for ((index, label) in listOf("baseline", "candidate").withIndex()) {
            val file = files[index]
            val timings = durations[index].also { it.sort() }
            report.put(label, JSONObject()
                .put("sha256", sha256(file)).put("bytes", file.length())
                .put("p50_ns", timings[ceil(rounds * .50).toInt() - 1])
                .put("p95_ns", timings[ceil(rounds * .95).toInt() - 1]))
        }
        val pairs = File(directory, "pairs.tsv")
        if (pairs.isFile) report.put("pairs", scorePairs(pairs, vectors))
        return report.toString()
    }

    private fun scorePairs(pairs: File, vectors: List<Map<String, FloatArray>>): JSONObject {
        var genuine = 0
        var impostor = 0
        var flips = 0
        val rejects = IntArray(2)
        val accepts = IntArray(2)
        val seen = mutableSetOf<List<String>>()
        pairs.useLines { lines ->
            val rows = lines.iterator()
            require(rows.hasNext() && rows.next() == "left\tright\tkind")
            while (rows.hasNext()) {
                val fields = rows.next().split('\t')
                require(fields.size == 3)
                val (left, right, kind) = fields
                require(left != right && seen.add(listOf(left, right).sorted()) &&
                    left in vectors[0] && right in vectors[0] && kind in setOf("genuine", "impostor"))
                if (kind == "genuine") genuine++ else impostor++
                val decisions = vectors.map {
                    cosineSimilarity(it.getValue(left), it.getValue(right)) >= FaceIdentityStore.MATCH_THRESHOLD
                }
                if (decisions[0] != decisions[1]) flips++
                for ((index, accepted) in decisions.withIndex()) {
                    if (kind == "genuine" && !accepted) rejects[index]++
                    if (kind == "impostor" && accepted) accepts[index]++
                }
            }
        }
        require(seen.isNotEmpty()) { "pairs.tsv must include labeled pairs" }
        val result = JSONObject().put("genuine", genuine).put("impostor", impostor).put("decision_flips", flips)
        for ((index, label) in listOf("baseline", "candidate").withIndex()) {
            result.put(label, JSONObject().put("false_rejects", rejects[index]).put("false_accepts", accepts[index])
                .put("frr", if (genuine == 0) JSONObject.NULL else rejects[index].toDouble() / genuine)
                .put("far", if (impostor == 0) JSONObject.NULL else accepts[index].toDouble() / impostor))
        }
        return result
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
