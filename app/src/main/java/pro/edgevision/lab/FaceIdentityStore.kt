package pro.edgevision.lab

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import pro.edgevision.lab.inference.cosineSimilarity
import pro.edgevision.lab.inference.isValidEmbedding
import pro.edgevision.lab.inference.templateScore
import pro.edgevision.lab.benchmark.IdentityStatus
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class IdentityInputException(message: String) : IllegalArgumentException(message)

internal data class IdentityMatch(
    val status: IdentityStatus,
    val name: String? = null,
    val similarity: Double? = null,
)

enum class Appearance { DEFAULT, GLASSES, NO_GLASSES }

private data class ProfileKey(val name: String, val appearance: Appearance)
private typealias Profiles = Map<ProfileKey, List<FloatArray>>

internal class FaceIdentityStore(
    context: Context,
    filename: String = "face-templates.enc",
    private val keyAlias: String = "edgevision-face-template-v1",
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, filename))
    private var cached: Profiles? = null

    @Synchronized
    fun names(): List<String> = records().keys.map { it.name }.distinct().sorted()

    @Synchronized
    fun appearances() = records().keys.groupBy({ it.name }, { it.appearance })

    @Synchronized
    fun identify(embedding: FloatArray): String? = match(embedding).name

    @Synchronized
    fun match(embedding: FloatArray): IdentityMatch {
        if (!isValidEmbedding(embedding)) return IdentityMatch(IdentityStatus.INVALID_EMBEDDING)
        val nearest = nearest(records(), embedding) ?: return IdentityMatch(IdentityStatus.NO_TEMPLATES)
        val (name, similarity) = nearest
        return if (similarity >= MATCH_THRESHOLD) IdentityMatch(IdentityStatus.MATCHED, name, similarity)
        else IdentityMatch(IdentityStatus.BELOW_THRESHOLD, similarity = similarity)
    }

    @Synchronized
    fun enroll(name: String, embedding: FloatArray) = enroll(name, listOf(embedding), false)

    @Synchronized
    fun enroll(name: String, poses: List<FloatArray>, update: Boolean, appearance: Appearance = Appearance.DEFAULT) {
        if (poses.size !in setOf(1, 3) || !poses.all(::isValidEmbedding) ||
            poses.any { cosineSimilarity(poses.first(), it) < MATCH_THRESHOLD }) throw IdentityInputException("Capture a valid live face before enrolling.")
        val label = name.trim()
        if (label.isBlank() || label.length > 40) throw IdentityInputException("Enter a name of 1 to 40 characters.")
        val active = records()
        if (!update && active.keys.any { it.name.equals(label, ignoreCase = true) }) throw IdentityInputException("That name is already enrolled.")
        if (update && (poses.size != 3 || match(poses.first()).name != label)) {
            throw IdentityInputException("Original identity not verified.")
        }
        if (active.any { (other, vectors) ->
                other.name != label && vectors.any { old -> poses.any { cosineSimilarity(old, it) >= DUPLICATE_THRESHOLD } }
            }) {
            throw IdentityInputException("A similar face is already enrolled.")
        }
        save(active + (ProfileKey(label, appearance) to poses.map { it.copyOf() }))
    }

    @Synchronized
    fun delete(name: String) {
        val active = records()
        if (active.keys.any { it.name == name }) save(active.filterKeys { it.name != name })
    }

    private fun records(): Profiles {
        cached?.let { return it }
        if (!file.baseFile.exists()) return emptyMap<ProfileKey, List<FloatArray>>().also { cached = it }
        val stored = file.readFully()
        check(stored.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, stored, 0, 12))
        }
        val json = JSONArray(cipher.doFinal(stored, 12, stored.size - 12).toString(Charsets.UTF_8))
        return buildMap {
            for (index in 0 until json.length()) {
                val entry = json.getJSONObject(index)
                val sides = if (entry.has("sides")) entry.getJSONArray("sides") else null
                check(sides == null || sides.length() == 2)
                val encoded = listOf(entry.getString("embedding")) +
                    List(sides?.length() ?: 0) { sides!!.getString(it) }
                val vectors = encoded.map {
                    val bytes = Base64.decode(it, Base64.NO_WRAP)
                    check(bytes.size == 512 * 4)
                    val buffer = ByteBuffer.wrap(bytes).asFloatBuffer()
                    FloatArray(512).also { v -> buffer.get(v); check(isValidEmbedding(v)) }
                }
                val appearance = if (entry.has("appearance")) Appearance.valueOf(entry.getString("appearance"))
                    else Appearance.DEFAULT
                check(put(ProfileKey(entry.getString("name"), appearance), vectors) == null)
            }
        }.also { cached = it }
    }

    private fun save(entries: Profiles) {
        val json = JSONArray()
        for ((key, vectors) in entries) {
            val encoded = vectors.map { vector ->
                val bytes = ByteBuffer.allocate(vector.size * 4)
                bytes.asFloatBuffer().put(vector)
                Base64.encodeToString(bytes.array(), Base64.NO_WRAP)
            }
            val entry = JSONObject().put("name", key.name).put("embedding", encoded.first())
            if (key.appearance != Appearance.DEFAULT) entry.put("appearance", key.appearance.name)
            if (encoded.size > 1) entry.put("sides", JSONArray(encoded.drop(1)))
            json.put(entry)
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(create = true)) }
        check(cipher.iv.size == 12)
        val encrypted = cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val stream = file.startWrite()
        try {
            stream.write(encrypted)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
        cached = entries
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        check(create) { "Identity key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }

    private fun nearest(entries: Profiles, vector: FloatArray): Pair<String, Double>? =
        entries.asSequence().map { it.key.name to templateScore(it.value, vector) }.maxByOrNull { it.second }

    companion object {
        internal const val MATCH_THRESHOLD = 0.55
        private const val DUPLICATE_THRESHOLD = 0.82
    }
}
