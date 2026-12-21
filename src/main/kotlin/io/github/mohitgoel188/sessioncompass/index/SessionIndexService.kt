package io.github.mohitgoel188.sessioncompass.index

import com.intellij.openapi.application.PathManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProgressManager
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import io.github.mohitgoel188.sessioncompass.settings.SharedState
import io.github.mohitgoel188.sessioncompass.tickets.TicketScheme
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile

/**
 * Indexes agent transcripts. Each file is parsed once and cached (in memory and under the
 * IDE system directory) by size, modification time and ticket scheme, so later loads only
 * re-read transcripts that changed. Call [sessions] off the EDT.
 */
@Service(Service.Level.APP)
class SessionIndexService {
    private val memory = ConcurrentHashMap<String, CacheEntry>()
    @Volatile private var loadedFromDisk = false
    private val lock = Any()

    fun sessions(): List<AgentSession> = synchronized(lock) {
        val settings = SessionCompassSettings.get()
        val scheme = settings.scheme()
        if (!loadedFromDisk) loadDisk()
        val seen = HashSet<String>()
        var changed = false
        val records = transcriptFiles(settings).mapNotNull { (path, kind) ->
            ProgressManager.checkCanceled()
            val key = path.toString()
            seen += key
            val sig = signature(path) ?: return@mapNotNull null
            val hit = memory[key]
            if (hit != null && hit.sig == sig && hit.scheme == scheme.fingerprint) return@mapNotNull hit.record
            val record = parse(path, kind, scheme)
            changed = true
            if (record == null) memory.remove(key) else memory[key] = CacheEntry(sig, scheme.fingerprint, record)
            record
        }.toList() // materialise before pruning: the file walk is lazy
        if (memory.keys.retainAll(seen) || changed) saveDisk()
        val tags = SharedState.tags()
        records.filter { settings.state.includeHeadless || !it.isHeadless }
            .map { AgentSession.from(it, tags) }
            .sortedByDescending { it.lastTs ?: "" }
    }

    /** Drops every cached parse, e.g. after the ticket scheme changed. */
    fun invalidate() = synchronized(lock) {
        memory.clear()
        saveDisk()
    }

    private fun transcriptFiles(settings: SessionCompassSettings): Sequence<Pair<Path, AgentKind>> {
        val o = settings.state
        val claude = o.claudeRoot?.takeIf { it.isNotBlank() }?.let(Path::of) ?: SharedState.claudeHome().resolve("projects")
        val claudeFiles = children(claude).filter { it.isDirectory() }
            .flatMap { project -> children(project).filter { it.extension == "jsonl" && it.isRegularFile() } }
            .map { it to AgentKind.CLAUDE }
        if (!o.codexEnabled) return claudeFiles
        val codex = o.codexRoot?.takeIf { it.isNotBlank() }?.let(Path::of)
            ?: Path.of(System.getProperty("user.home"), ".codex", "sessions")
        val codexFiles = if (codex.isDirectory()) {
            Files.walk(codex, 4).use { walk -> walk.filter { it.extension == "jsonl" && it.isRegularFile() }.toList() }
                .asSequence().map { it to AgentKind.CODEX }
        } else {
            emptySequence()
        }
        return claudeFiles + codexFiles
    }

    private fun children(dir: Path): Sequence<Path> =
        if (dir.isDirectory()) Files.list(dir).use { it.toList() }.asSequence() else emptySequence()

    private fun parse(path: Path, kind: AgentKind, scheme: TicketScheme): SessionRecord? = try {
        when (kind) {
            AgentKind.CLAUDE -> ClaudeTranscriptParser.parse(path, scheme)
            AgentKind.CODEX -> CodexTranscriptParser.parse(path, scheme)
        }
    } catch (e: Exception) {
        LOG.warn("Skipping unreadable transcript $path", e)
        null
    }

    private fun signature(path: Path): String? = try {
        "${Files.size(path)}:${Files.getLastModifiedTime(path).toMillis()}"
    } catch (_: Exception) {
        null
    }

    private fun loadDisk() {
        loadedFromDisk = true
        val file = cacheFile()
        if (!Files.isRegularFile(file)) return
        try {
            val cache = JSON.decodeFromString(DiskCache.serializer(), Files.readString(file))
            if (cache.version == CACHE_VERSION) memory.putAll(cache.entries)
        } catch (e: Exception) {
            LOG.info("Rebuilding session index: ${e.message}")
        }
    }

    private fun saveDisk() {
        try {
            val file = cacheFile()
            Files.createDirectories(file.parent)
            val tmp = file.resolveSibling("index.json.tmp")
            Files.writeString(tmp, JSON.encodeToString(DiskCache.serializer(), DiskCache(CACHE_VERSION, memory.toMap())))
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            LOG.warn("Could not save the session index", e)
        }
    }

    private fun cacheFile(): Path = Path.of(PathManager.getSystemPath(), "session-compass", "index.json")

    @Serializable
    private data class CacheEntry(val sig: String, val scheme: String, val record: SessionRecord)

    @Serializable
    private data class DiskCache(val version: Int, val entries: Map<String, CacheEntry>)

    companion object {
        private val LOG = logger<SessionIndexService>()
        private val JSON = Json { ignoreUnknownKeys = true }
        private const val CACHE_VERSION = 1

        fun get(): SessionIndexService = service()
    }
}
