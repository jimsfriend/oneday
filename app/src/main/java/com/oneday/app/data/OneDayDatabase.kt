package com.oneday.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import android.content.Context
import kotlinx.coroutines.flow.Flow

/** One clip = one category ([eventId]); category* columns keep a fallback snapshot if the category is deleted. */
@Entity(tableName = "segments")
data class SegmentEntity(
    @PrimaryKey val id: String,
    val startMillis: Long,
    val endMillis: Long?,
    val eventId: String? = null,
    val categoryName: String = "",
    val categoryColorArgb: Long = 0L,
    val categoryIconKey: String = "",
    val note: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "event_types")
data class EventTypeEntity(
    @PrimaryKey val id: String,
    val name: String,
    val colorArgb: Long,
    val iconKey: String,
    val sortOrder: Int,
    val builtin: Boolean,
    val groupId: String = "other",
    val tagsCsv: String = "",
    val hidden: Boolean = false,
)

/** Small key-value store for app-level preferences (e.g. the selected colour scheme). */
@Entity(tableName = "app_settings")
data class AppSettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)

@Dao
interface OneDayDao {
    @Query("SELECT * FROM segments ORDER BY startMillis ASC")
    fun observeSegments(): Flow<List<SegmentEntity>>

    /** All categories, including hidden ones: historical clips still resolve their id → name/colour. */
    @Query("SELECT * FROM event_types ORDER BY sortOrder ASC, id ASC")
    fun observeEventTypes(): Flow<List<EventTypeEntity>>

    @Query("SELECT * FROM segments ORDER BY startMillis ASC")
    suspend fun getSegments(): List<SegmentEntity>

    @Query("SELECT * FROM segments WHERE id = :id LIMIT 1")
    suspend fun getSegment(id: String): SegmentEntity?

    @Query("SELECT * FROM segments WHERE endMillis IS NULL ORDER BY startMillis ASC LIMIT 1")
    suspend fun getLiveSegment(): SegmentEntity?

    @Query("SELECT * FROM event_types WHERE hidden = 0 ORDER BY sortOrder ASC, id ASC")
    suspend fun getEventTypes(): List<EventTypeEntity>

    @Query("SELECT * FROM event_types ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllEventTypes(): List<EventTypeEntity>

    @Query("SELECT * FROM event_types WHERE id = :id LIMIT 1")
    suspend fun getEventTypeById(id: String): EventTypeEntity?

    @Query("SELECT COUNT(*) FROM event_types WHERE hidden = 0")
    suspend fun countEventTypes(): Int

    @Query("SELECT id FROM event_types")
    suspend fun getAllEventTypeIds(): List<String>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM event_types")
    suspend fun maxEventTypeSortOrder(): Int

    @Query("SELECT COUNT(*) FROM segments")
    suspend fun countSegments(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEventTypes(items: List<EventTypeEntity>)

    @Update
    suspend fun updateEventType(item: EventTypeEntity)

    @Query("UPDATE event_types SET hidden = 1 WHERE id = :id")
    suspend fun hideEventType(id: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSegment(segment: SegmentEntity)

    @Update
    suspend fun updateSegment(segment: SegmentEntity)

    @Query("DELETE FROM segments WHERE id = :id")
    suspend fun deleteSegment(id: String)

    @Query("SELECT value FROM app_settings WHERE key = :key LIMIT 1")
    fun observeSetting(key: String): Flow<String?>

    @Query("SELECT value FROM app_settings WHERE key = :key LIMIT 1")
    suspend fun getSetting(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSetting(item: AppSettingEntity)
}

@Database(
    entities = [SegmentEntity::class, EventTypeEntity::class, AppSettingEntity::class],
    version = 20,
    exportSchema = false,
)
abstract class OneDayDatabase : RoomDatabase() {
    abstract fun dao(): OneDayDao

    companion object {
        @Volatile
        private var instance: OneDayDatabase? = null

        /** v1 → v2 adds per-category quick tags and the soft-delete flag. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE event_types ADD COLUMN tagsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE event_types ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v2 → v3 adds the key-value settings table (colour scheme preference). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS app_settings (key TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(key))")
            }
        }

        /** v3 → v4 adds the fixed group id and repaints every legacy category to its group colour. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE event_types ADD COLUMN groupId TEXT NOT NULL DEFAULT 'other'")
                // Map old category ids to their new fixed group; everything else stays in 其他.
                val groups = mapOf(
                    "life" to "life", "food" to "life", "rest" to "life",
                    "study" to "study",
                    "work" to "work",
                    "exercise" to "health", "sleep" to "health",
                )
                val colors = mapOf(
                    "life" to 0xFFFF9F43L, "study" to 0xFFA66BFFL, "work" to 0xFF5B8DEFL,
                    "health" to 0xFFFF4FA0L, "other" to 0xFF22C9B0L,
                )
                for ((id, group) in groups) {
                    db.execSQL("UPDATE event_types SET groupId = '$group', colorArgb = ${colors[group]} WHERE id = '$id'")
                }
                // Remaining categories (其他/娱乐/社交/出行/...) belong to 其他.
                db.execSQL("UPDATE event_types SET colorArgb = ${colors["other"]} WHERE groupId = 'other'")
            }
        }

        /** v4 → v5 prunes synonym defaults: retarget their history to the surviving item, hide them. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val pruned = listOf(
                    "tidy" to "chores", "english" to "words", "nap" to "sleep",
                    "commute" to "travel", "chat" to "social", "bath" to "wash", "doc" to "reading",
                )
                for ((from, to) in pruned) {
                    // Drop duplicate refs where the segment already holds the surviving item,
                    // otherwise the (segmentId, eventId) primary key would collide on UPDATE.
                    db.execSQL(
                        "DELETE FROM segment_events WHERE eventId = '$from' AND segmentId IN " +
                            "(SELECT segmentId FROM segment_events WHERE eventId = '$to')"
                    )
                    db.execSQL("UPDATE segment_events SET eventId = '$to' WHERE eventId = '$from'")
                    db.execSQL("UPDATE event_types SET hidden = 1 WHERE id = '$from'")
                }
            }
        }

        /** v5 → v6 retires the extra grouped defaults and gives each surviving tag its own colour. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val retired = listOf(
                    "shopping" to "life", "course" to "study", "notes" to "study",
                    "proposal" to "work", "email" to "work", "review" to "work",
                    "requirement" to "meeting", "gym" to "exercise", "run" to "exercise",
                    "ball" to "exercise", "walk" to "exercise", "yoga" to "exercise",
                    "social" to "other", "travel" to "other", "game" to "entertainment",
                    "music" to "entertainment", "movie" to "entertainment",
                )
                for ((from, to) in retired) {
                    db.execSQL(
                        "DELETE FROM segment_events WHERE eventId = '$from' AND segmentId IN " +
                            "(SELECT segmentId FROM segment_events WHERE eventId = '$to')"
                    )
                    db.execSQL("UPDATE segment_events SET eventId = '$to' WHERE eventId = '$from'")
                    db.execSQL("UPDATE event_types SET hidden = 1 WHERE id = '$from'")
                }
                // Repaint surviving defaults with their distinct per-tag colours.
                val colors = listOf(
                    "life" to 0xFFFF9F43L, "food" to 0xFFFF6B81L, "getup" to 0xFFFFD93DL,
                    "wash" to 0xFF2FC7E0L, "cook" to 0xFFFF8A65L, "chores" to 0xFFC49B5EL,
                    "rest" to 0xFF7BD389L, "study" to 0xFFA66BFFL, "words" to 0xFF5B8DEFL,
                    "reading" to 0xFF38BDF8L, "quiz" to 0xFF7C4DFFL, "work" to 0xFF3B82F6L,
                    "meeting" to 0xFF6366F1L, "coding" to 0xFF2563EBL, "overtime" to 0xFFEF4444L,
                    "exercise" to 0xFFFF4FA0L, "sleep" to 0xFF818CF0L, "medicine" to 0xFF22C55EL,
                    "entertainment" to 0xFFFACC15L, "other" to 0xFF94A3B8L,
                )
                for ((id, color) in colors) {
                    db.execSQL("UPDATE event_types SET colorArgb = $color WHERE id = '$id'")
                }
            }
        }

        /**
         * v6 → v7 replaces the arbitrary flat tags with the 13 survey-based activity categories
         * (no more vague "生活"). Every retired id's history is redirected to a surviving tag,
         * then the new defaults are upserted (name/colour/icon) so existing DBs match fresh ones.
         * Custom tags are untouched.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for ((from, to) in com.oneday.app.domain.LEGACY_TO_SURVEY_IDS) {
                    if (from == to) continue
                    db.execSQL(
                        "DELETE FROM segment_events WHERE eventId = '$from' AND segmentId IN " +
                            "(SELECT segmentId FROM segment_events WHERE eventId = '$to')"
                    )
                    db.execSQL("UPDATE segment_events SET eventId = '$to' WHERE eventId = '$from'")
                    db.execSQL("UPDATE event_types SET hidden = 1 WHERE id = '$from'")
                }
                // Upsert the new defaults so renames (e.g. food→用餐) and fresh colours apply.
                for (def in com.oneday.app.domain.DEFAULT_EVENTS) {
                    val cursor = db.query("SELECT 1 FROM event_types WHERE id = '${def.id}' LIMIT 1")
                    val exists = cursor.use { it.moveToFirst() }
                    if (exists) {
                        db.execSQL(
                            "UPDATE event_types SET name = '${def.name}', colorArgb = ${def.colorArgb}, " +
                                "iconKey = '${def.iconKey}', sortOrder = ${def.sortOrder}, " +
                                "builtin = 1, hidden = 0 WHERE id = '${def.id}'"
                        )
                    } else {
                        db.execSQL(
                            "INSERT INTO event_types (id, name, colorArgb, iconKey, sortOrder, builtin, groupId, tagsCsv, hidden) " +
                                "VALUES ('${def.id}', '${def.name}', ${def.colorArgb}, '${def.iconKey}', " +
                                "${def.sortOrder}, 1, 'other', '', 0)"
                        )
                    }
                }
            }
        }

        /**
         * v7 → v8 purges legacy "empty" segments: closed clips with neither a category nor a
         * note. Older versions used to store unrecorded time as real rows, which now render as
         * duplicate/split "未记录" chips with inconsistent long-press behaviour. Unrecorded time
         * is computed on the fly as virtual gaps, so these rows are illegal and are removed.
         * Live segments (endMillis IS NULL) are kept — an active recording may be momentarily
         * blank. Their event refs are cleaned defensively too.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "DELETE FROM segment_events WHERE segmentId IN (" +
                        "SELECT id FROM segments WHERE endMillis IS NOT NULL " +
                        "AND TRIM(COALESCE(note, '')) = '' " +
                        "AND id NOT IN (SELECT DISTINCT segmentId FROM segment_events))"
                )
                db.execSQL(
                    "DELETE FROM segments WHERE endMillis IS NOT NULL " +
                        "AND TRIM(COALESCE(note, '')) = '' " +
                        "AND id NOT IN (SELECT DISTINCT segmentId FROM segment_events)"
                )
            }
        }

        /** v8 → v9 trims the over-grown default list to 50 items (5 per row, 1–2 rows per area). */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val retired = listOf(
                    "life_outing", "life_pet", "health_ball", "health_swim",
                    "work_code", "work_design", "work_doc", "work_email", "work_client", "work_admin", "work_side",
                    "study_language", "study_write", "study_research", "study_notes", "study_audio", "study_skill",
                    "love_kids", "fun_craft", "fun_photo",
                )
                for (id in retired) {
                    db.execSQL(
                        "UPDATE event_types SET hidden = 1 WHERE id = '$id' AND builtin = 1 " +
                            "AND NOT EXISTS (SELECT 1 FROM segment_events WHERE eventId = '$id')"
                    )
                }
            }
        }

        /** v9 → v10 merges overlapping defaults into a concise 29-item list. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val retired = listOf(
                    "life_laundry", "life_tidy", "life_errand",
                    "health_nap", "health_workout", "health_run", "health_yoga", "health_stroll", "health_checkup",
                    "work_focus", "study_homework",
                    "love_parents", "love_partner", "love_video", "love_friends", "love_dinner",
                    "fun_movie", "fun_tv", "fun_live", "fun_novel", "fun_boardgame",
                )
                for (id in retired) {
                    db.execSQL(
                        "UPDATE event_types SET hidden = 1 WHERE id = '$id' AND builtin = 1 " +
                            "AND NOT EXISTS (SELECT 1 FROM segment_events WHERE eventId = '$id')"
                    )
                }
                db.execSQL("UPDATE event_types SET name = '通话' WHERE id = 'phonecall' AND builtin = 1")
                db.execSQL("UPDATE event_types SET name = '聊天' WHERE id = 'love_chat' AND builtin = 1")
                db.execSQL("UPDATE event_types SET name = '备考' WHERE id = 'study_exam' AND builtin = 1")
            }
        }

        /** v10 → v11 shortens labels and restores 散步 / 自我提升 in their families. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val restored = setOf("health_stroll", "study_skill")
                for (def in com.oneday.app.domain.DEFAULT_EVENTS) {
                    val cursor = db.query("SELECT 1 FROM event_types WHERE id = '${def.id}' LIMIT 1")
                    val exists = cursor.use { it.moveToFirst() }
                    val hiddenSql = if (def.id in restored) ", hidden = 0" else ""
                    if (exists) {
                        db.execSQL(
                            "UPDATE event_types SET name = '${def.name}', colorArgb = ${def.colorArgb}, " +
                                "iconKey = '${def.iconKey}', sortOrder = ${def.sortOrder}, " +
                                "groupId = '${def.groupId}'$hiddenSql WHERE id = '${def.id}' AND builtin = 1"
                        )
                    } else {
                        db.execSQL(
                            "INSERT INTO event_types (id, name, colorArgb, iconKey, sortOrder, builtin, groupId, tagsCsv, hidden) " +
                                "VALUES ('${def.id}', '${def.name}', ${def.colorArgb}, '${def.iconKey}', " +
                                "${def.sortOrder}, 1, '${def.groupId}', '', 0)"
                        )
                    }
                }
            }
        }

        /**
         * v11 → v12 removes the group hierarchy and trims the default list to 18 flat,
         * peer-level tags with one shared colour per kind. Retired built-ins are hidden
         * (history untouched), "陪家人" is renamed to "陪伴", and surviving defaults are
         * upserted so their new names, colours and order apply to existing databases.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val retired = listOf(
                    "medical", "health_medicine",
                    "work_meeting", "work_overtime", "work_trip",
                    "study_read", "study_class", "study_exam", "study_skill",
                    "phonecall", "love_chat",
                    "fun_music", "fun_travel",
                )
                for (id in retired) {
                    db.execSQL("UPDATE event_types SET hidden = 1 WHERE id = '$id' AND builtin = 1")
                }
                db.execSQL("UPDATE event_types SET name = '陪伴' WHERE id = 'family' AND builtin = 1")
                for (def in com.oneday.app.domain.DEFAULT_EVENTS) {
                    val cursor = db.query("SELECT 1 FROM event_types WHERE id = '${def.id}' LIMIT 1")
                    val exists = cursor.use { it.moveToFirst() }
                    if (exists) {
                        db.execSQL(
                            "UPDATE event_types SET name = '${def.name}', colorArgb = ${def.colorArgb}, " +
                                "iconKey = '${def.iconKey}', sortOrder = ${def.sortOrder}, " +
                                "groupId = '${def.groupId}', builtin = 1, hidden = 0 WHERE id = '${def.id}'"
                        )
                    } else {
                        db.execSQL(
                            "INSERT INTO event_types (id, name, colorArgb, iconKey, sortOrder, builtin, groupId, tagsCsv, hidden) " +
                                "VALUES ('${def.id}', '${def.name}', ${def.colorArgb}, '${def.iconKey}', " +
                                "${def.sortOrder}, 1, '${def.groupId}', '', 0)"
                        )
                    }
                }
            }
        }

        /** v12 → v13: sync the built-in tag order (work/study → life → companionship → health → fun → other). */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (def in com.oneday.app.domain.DEFAULT_EVENTS) {
                    db.execSQL(
                        "UPDATE event_types SET sortOrder = ${def.sortOrder} WHERE id = '${def.id}' AND builtin = 1"
                    )
                }
            }
        }

        /** v13 → v14: restore any built-in default category that was hidden/deleted. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (def in com.oneday.app.domain.DEFAULT_EVENTS) {
                    db.execSQL(
                        "UPDATE event_types SET hidden = 0, name = '${def.name}', colorArgb = ${def.colorArgb}, " +
                            "sortOrder = ${def.sortOrder} WHERE id = '${def.id}' AND builtin = 1"
                    )
                }
            }
        }

        /** v14 → v15: restore built-in default categories that were hidden/deleted by mistake. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (def in com.oneday.app.domain.DEFAULT_EVENTS) {
                    db.execSQL(
                        "UPDATE event_types SET hidden = 0, name = '${def.name}', colorArgb = ${def.colorArgb} " +
                            "WHERE id = '${def.id}' AND builtin = 1"
                    )
                }
            }
        }

        /**
         * v15 → v16: freeze each clip's category name/colour/icon into segment_events so
         * historical chips never turn grey or change appearance when categories are edited
         * or deleted. Backfills existing references from event_types (including hidden ones).
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE segment_events ADD COLUMN name TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE segment_events ADD COLUMN colorArgb INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE segment_events ADD COLUMN iconKey TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE segment_events SET " +
                        "name = COALESCE((SELECT name FROM event_types WHERE event_types.id = segment_events.eventId), ''), " +
                        "colorArgb = COALESCE((SELECT colorArgb FROM event_types WHERE event_types.id = segment_events.eventId), 0), " +
                        "iconKey = COALESCE((SELECT iconKey FROM event_types WHERE event_types.id = segment_events.eventId), '')"
                )
            }
        }

        /** v16 → v17: seed the system-only "待补充" placeholder category used by the notification. */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val def = com.oneday.app.domain.PENDING_EVENT
                val exists = db.query("SELECT 1 FROM event_types WHERE id = '${def.id}' LIMIT 1")
                val present = exists.use { it.moveToFirst() }
                if (!present) {
                    db.execSQL(
                        "INSERT INTO event_types (id, name, colorArgb, iconKey, sortOrder, builtin, groupId, tagsCsv, hidden) " +
                            "VALUES ('${def.id}', '${def.name}', ${def.colorArgb}, '${def.iconKey}', " +
                            "${def.sortOrder}, 1, '${def.groupId}', '', 0)"
                    )
                }
            }
        }

        /**
         * v17 → v18 trims the default list to 9 flat tags (3×3 picker): retired built-ins are
         * hidden (history keeps its frozen snapshots), legacy "看剧" is hidden too, and the
         * surviving defaults are upserted so renames (吃饭 / 运动健康 / 娱乐放松), sleep's blue
         * colour and the new order (睡眠 right after 吃饭) apply to existing databases.
         */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val retired = listOf(
                    "wash", "life_cook", "shopping", "social", "health_stroll",
                    "fun_game", "fun_shortvideo", "family", "date", "fun_tv",
                )
                for (id in retired) {
                    db.execSQL("UPDATE event_types SET hidden = 1 WHERE id = '$id'")
                }
                db.execSQL("UPDATE event_types SET hidden = 1 WHERE name = '看剧'")
                for (def in com.oneday.app.domain.DEFAULT_EVENTS) {
                    val cursor = db.query("SELECT 1 FROM event_types WHERE id = '${def.id}' LIMIT 1")
                    val exists = cursor.use { it.moveToFirst() }
                    if (exists) {
                        db.execSQL(
                            "UPDATE event_types SET name = '${def.name}', colorArgb = ${def.colorArgb}, " +
                                "iconKey = '${def.iconKey}', sortOrder = ${def.sortOrder}, " +
                                "groupId = '${def.groupId}', builtin = 1, hidden = 0 WHERE id = '${def.id}'"
                        )
                    } else {
                        db.execSQL(
                            "INSERT INTO event_types (id, name, colorArgb, iconKey, sortOrder, builtin, groupId, tagsCsv, hidden) " +
                                "VALUES ('${def.id}', '${def.name}', ${def.colorArgb}, '${def.iconKey}', " +
                                "${def.sortOrder}, 1, '${def.groupId}', '', 0)"
                        )
                    }
                }
            }
        }

        /**
         * v18 → v19 repaints 吃饭 as orange-red and 睡眠 as dusk indigo (each now owns its own
         * colour family) and rewrites the built-in categories from [DEFAULT_EVENTS].
         * The legacy tagsCsv column is kept for schema compatibility but left empty.
         */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (def in com.oneday.app.domain.DEFAULT_EVENTS) {
                    val color = def.colorArgb
                    val cursor = db.query("SELECT 1 FROM event_types WHERE id = '${def.id}' LIMIT 1")
                    val exists = cursor.use { it.moveToFirst() }
                    if (exists) {
                        db.execSQL(
                            "UPDATE event_types SET name = '${def.name}', colorArgb = $color, " +
                                "iconKey = '${def.iconKey}', sortOrder = ${def.sortOrder}, " +
                                "groupId = '${def.groupId}', builtin = 1, hidden = 0, " +
                                "tagsCsv = '' WHERE id = '${def.id}'"
                        )
                    } else {
                        db.execSQL(
                            "INSERT INTO event_types (id, name, colorArgb, iconKey, sortOrder, builtin, groupId, tagsCsv, hidden) " +
                                "VALUES ('${def.id}', '${def.name}', $color, '${def.iconKey}', " +
                                "${def.sortOrder}, 1, '${def.groupId}', '', 0)"
                        )
                    }
                }
            }
        }

        /**
         * v19 → v20 collapses the 1:N segment_events join table into one category per clip:
         * the category id and its frozen name/colour/icon live on segments themselves. Since
         * the app is single-select, each clip keeps its first (lowest position) reference and
         * the old table is dropped; the schema is no longer compatible with v19.
         */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE segments ADD COLUMN eventId TEXT")
                db.execSQL("ALTER TABLE segments ADD COLUMN categoryName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE segments ADD COLUMN categoryColorArgb INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE segments ADD COLUMN categoryIconKey TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE segments SET " +
                        "eventId = (SELECT eventId FROM segment_events WHERE segment_events.segmentId = segments.id " +
                            "ORDER BY position ASC LIMIT 1), " +
                        "categoryName = COALESCE((SELECT name FROM segment_events WHERE segment_events.segmentId = segments.id " +
                            "ORDER BY position ASC LIMIT 1), ''), " +
                        "categoryColorArgb = COALESCE((SELECT colorArgb FROM segment_events WHERE segment_events.segmentId = segments.id " +
                            "ORDER BY position ASC LIMIT 1), 0), " +
                        "categoryIconKey = COALESCE((SELECT iconKey FROM segment_events WHERE segment_events.segmentId = segments.id " +
                            "ORDER BY position ASC LIMIT 1), '')"
                )
                db.execSQL("DROP TABLE segment_events")
            }
        }

        fun get(context: Context): OneDayDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    OneDayDatabase::class.java,
                    "oneday.db",
                ).addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                    MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12,
                    MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17,
                    MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20,
                ).build().also { instance = it }
            }
    }
}
