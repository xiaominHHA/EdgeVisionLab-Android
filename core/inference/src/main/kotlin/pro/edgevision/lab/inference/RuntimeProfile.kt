package pro.edgevision.lab.inference

const val DEFAULT_ORT_THREADS = 2

enum class RuntimeProfile(
    val id: String,
    val ortIntraOpThreads: Int,
    val ortInterOpThreads: Int = 0,
    val semaphorePermits: Int = 1,
    val binderTimeoutMs: Long = 2_000,
    val serviceQueueCapacity: Int = 2,
) {
    BASELINE("baseline", DEFAULT_ORT_THREADS),
    SINGLE_THREAD("single-thread", 1, ortInterOpThreads = 1);

    companion object {
        fun parse(id: String): RuntimeProfile =
            requireNotNull(entries.firstOrNull { it.id == id }) { "Unknown EdgeVisionLab runtime profile" }
    }
}
