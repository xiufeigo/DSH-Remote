package com.xiufeigo.dshremote.nativeui

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction

@Entity(tableName = "native_read_cache", primaryKeys = ["namespace", "kind", "sessionId"])
internal data class NativeReadCacheEntity(
	val namespace: String,
	val kind: String,
	val sessionId: String,
	val payload: String,
	val savedAt: Long,
)

@Dao
internal abstract class NativeReadCacheDao {
	@Query("SELECT * FROM native_read_cache WHERE namespace = :namespace AND kind = :kind AND sessionId = :sessionId LIMIT 1")
	abstract fun read(namespace: String, kind: String, sessionId: String): NativeReadCacheEntity?

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	protected abstract fun upsert(entity: NativeReadCacheEntity)

	@Query("DELETE FROM native_read_cache WHERE namespace = :namespace AND kind = :kind AND sessionId = :sessionId")
	abstract fun delete(namespace: String, kind: String, sessionId: String)

	@Query(
		"DELETE FROM native_read_cache WHERE namespace = :namespace AND kind = 'timeline' " +
			"AND sessionId NOT IN (SELECT sessionId FROM native_read_cache WHERE namespace = :namespace " +
			"AND kind = 'timeline' ORDER BY savedAt DESC LIMIT :keep)",
	)
	protected abstract fun pruneTimelines(namespace: String, keep: Int)

	@Transaction
	open fun save(entity: NativeReadCacheEntity, keepTimelines: Int) {
		upsert(entity)
		if (entity.kind == NativeRoomReadCache.KIND_TIMELINE) pruneTimelines(entity.namespace, keepTimelines)
	}
}

@Database(entities = [NativeReadCacheEntity::class], version = 1, exportSchema = false)
internal abstract class NativeReadCacheDatabase : RoomDatabase() {
	abstract fun cacheDao(): NativeReadCacheDao
}

internal class NativeRoomReadCache(
	private val dao: NativeReadCacheDao,
	private val namespace: String,
) : NativeReadCache {
	override fun loadSessions(): NativeCacheEntry<List<NativeSessionSummary>>? {
		val entity = dao.read(namespace, KIND_SESSIONS, "") ?: return null
		return try {
			NativeCacheEntry(NativeReadCacheCodec.decodeSessions(entity.payload), entity.savedAt)
		} catch (error: NativeReadCacheException) {
			dao.delete(namespace, KIND_SESSIONS, "")
			null
		}
	}

	override fun saveSessions(sessions: List<NativeSessionSummary>, savedAt: Long) {
		val payload = NativeReadCacheCodec.encodeSessions(sessions)
		dao.save(NativeReadCacheEntity(namespace, KIND_SESSIONS, "", payload, savedAt), MAX_CACHED_TIMELINES)
	}

	override fun loadTimeline(sessionId: String): NativeCacheEntry<NativeTimelineSnapshot>? {
		val entity = dao.read(namespace, KIND_TIMELINE, sessionId) ?: return null
		return try {
			NativeCacheEntry(NativeReadCacheCodec.decodeTimeline(entity.payload, sessionId), entity.savedAt)
		} catch (error: NativeReadCacheException) {
			dao.delete(namespace, KIND_TIMELINE, sessionId)
			null
		}
	}

	override fun saveTimeline(snapshot: NativeTimelineSnapshot, savedAt: Long) {
		val payload = NativeReadCacheCodec.encodeTimeline(snapshot)
		dao.save(NativeReadCacheEntity(namespace, KIND_TIMELINE, snapshot.sessionId, payload, savedAt), MAX_CACHED_TIMELINES)
	}

	override fun loadWorkspaceState(): NativeCacheEntry<NativeWorkspaceState>? {
		val entity = dao.read(namespace, KIND_WORKSPACES, "") ?: return null
		return try {
			NativeCacheEntry(NativeReadCacheCodec.decodeWorkspaceState(entity.payload), entity.savedAt)
		} catch (_: NativeReadCacheException) {
			dao.delete(namespace, KIND_WORKSPACES, "")
			null
		}
	}

	override fun saveWorkspaceState(state: NativeWorkspaceState, savedAt: Long) {
		val payload = NativeReadCacheCodec.encodeWorkspaceState(state)
		dao.save(NativeReadCacheEntity(namespace, KIND_WORKSPACES, "", payload, savedAt), MAX_CACHED_TIMELINES)
	}

	companion object {
		internal const val KIND_SESSIONS = "sessions"
		internal const val KIND_TIMELINE = "timeline"
		internal const val KIND_WORKSPACES = "workspaces"
		private const val MAX_CACHED_TIMELINES = 32
	}
}

internal object NativeReadCacheProvider {
	@Volatile
	private var database: NativeReadCacheDatabase? = null

	fun forConnection(context: Context, namespace: String): NativeReadCache {
		require(Regex("[0-9a-f]{64}").matches(namespace)) { "Invalid Native cache namespace" }
		val current = database ?: synchronized(this) {
			database ?: Room.databaseBuilder(
				context.applicationContext,
				NativeReadCacheDatabase::class.java,
				"native-read-cache.db",
			)
				// This database contains no user-owned source of truth. Composer/outbox files are separate.
				.fallbackToDestructiveMigration(dropAllTables = true)
				.build()
				.also { database = it }
		}
		return NativeRoomReadCache(current.cacheDao(), namespace)
	}
}
