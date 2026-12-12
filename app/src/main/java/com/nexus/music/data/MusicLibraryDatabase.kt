package com.nexus.music.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.paging.PagingSource
import com.nexus.music.MusicTrack
import android.net.Uri

@Entity(
    tableName = "music_tracks",
    indices = [
        Index(value = ["title"]),
        Index(value = ["artist"]),
        Index(value = ["album"]),
        Index(value = ["genre"]),
        Index(value = ["year"]),
        Index(value = ["albumId"])
    ]
)
data class MusicTrackEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val year: Int,
    val genre: String,
    val folder: String,
    val duration: Long,
    val uri: String,
    val albumId: Long,
    @ColumnInfo(defaultValue = "0") val dateAdded: Long = 0L
) {
    fun toMusicTrack() = MusicTrack(
        id = id,
        title = title,
        artist = artist,
        album = album,
        year = year,
        genre = genre,
        folder = folder,
        duration = duration,
        uri = Uri.parse(uri),
        albumId = albumId,
        dateAdded = dateAdded
    )

    companion object {
        fun from(track: MusicTrack) = MusicTrackEntity(
            id = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            year = track.year,
            genre = track.genre,
            folder = track.folder,
            duration = track.duration,
            uri = track.uri.toString(),
            albumId = track.albumId,
            dateAdded = track.dateAdded
        )
    }
}

data class MusicGroupCount(
    val name: String,
    val trackCount: Int
)

internal data class MusicLibraryDiff(
    val deleteIds: List<Long>,
    val upserts: List<MusicTrackEntity>
)

/**
 * Difference between the cached index and a fresh MediaStore scan: ids only
 * in [cached] must be deleted, rows in [fresh] that are new or changed must
 * be upserted. Lets a small library change avoid rewriting the whole table.
 */
internal fun planMusicLibraryDiff(
    cached: List<MusicTrackEntity>,
    fresh: List<MusicTrackEntity>
): MusicLibraryDiff {
    val cachedById = cached.associateBy { it.id }
    val freshIds = fresh.mapTo(HashSet()) { it.id }
    val deleteIds = cachedById.keys.filter { it !in freshIds }
    val upserts = fresh.filter { cachedById[it.id] != it }
    return MusicLibraryDiff(deleteIds, upserts)
}

@Dao
interface MusicTrackDao {
    @Query("SELECT * FROM music_tracks ORDER BY title COLLATE NOCASE ASC")
    fun pagingSource(): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAll(): List<MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%' OR genre LIKE '%' || :query || '%' OR CAST(year AS TEXT) LIKE '%' || :query || '%' ORDER BY title COLLATE NOCASE ASC")
    fun searchPagingSource(query: String): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT COUNT(*) FROM music_tracks")
    suspend fun count(): Int

    @Query("SELECT COUNT(DISTINCT album) FROM music_tracks WHERE TRIM(album) != ''")
    suspend fun countDistinctAlbums(): Int

    @Query("SELECT COUNT(DISTINCT artist) FROM music_tracks WHERE TRIM(artist) != ''")
    suspend fun countDistinctArtists(): Int

    @Query("SELECT COUNT(DISTINCT genre) FROM music_tracks WHERE TRIM(genre) != ''")
    suspend fun countDistinctGenres(): Int

    @Query("SELECT COUNT(DISTINCT year) FROM music_tracks WHERE year > 0")
    suspend fun countDistinctYears(): Int

    @Query("SELECT CASE WHEN TRIM(artist) = '' THEN 'Artista desconhecido' ELSE artist END AS name, COUNT(*) AS trackCount FROM music_tracks WHERE (CASE WHEN TRIM(artist) = '' THEN 'Artista desconhecido' ELSE artist END) LIKE '%' || :query || '%' GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    suspend fun searchArtistGroups(query: String): List<MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(album) = '' THEN 'Álbum desconhecido' ELSE album END AS name, COUNT(*) AS trackCount FROM music_tracks WHERE (CASE WHEN TRIM(album) = '' THEN 'Álbum desconhecido' ELSE album END) LIKE '%' || :query || '%' GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    suspend fun searchAlbumGroups(query: String): List<MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(genre) = '' THEN 'Gênero não informado' ELSE genre END AS name, COUNT(*) AS trackCount FROM music_tracks WHERE (CASE WHEN TRIM(genre) = '' THEN 'Gênero não informado' ELSE genre END) LIKE '%' || :query || '%' GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    suspend fun searchGenreGroups(query: String): List<MusicGroupCount>

    @Query("SELECT CASE WHEN year > 0 THEN CAST(year AS TEXT) ELSE 'Ano não informado' END AS name, COUNT(*) AS trackCount FROM music_tracks WHERE (CASE WHEN year > 0 THEN CAST(year AS TEXT) ELSE 'Ano não informado' END) LIKE '%' || :query || '%' GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    suspend fun searchYearGroups(query: String): List<MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(album) = '' THEN 'Álbum desconhecido' ELSE album END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    fun albumGroupsPagingSource(): PagingSource<Int, MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(artist) = '' THEN 'Artista desconhecido' ELSE artist END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    fun artistGroupsPagingSource(): PagingSource<Int, MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(genre) = '' THEN 'Gênero não informado' ELSE genre END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    fun genreGroupsPagingSource(): PagingSource<Int, MusicGroupCount>

    @Query("SELECT CASE WHEN year > 0 THEN CAST(year AS TEXT) ELSE 'Ano não informado' END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY MAX(year) DESC")
    fun yearGroupsPagingSource(): PagingSource<Int, MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(folder) = '' THEN 'Pasta desconhecida' ELSE folder END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    fun folderGroupsPagingSource(): PagingSource<Int, MusicGroupCount>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN TRIM(album) = '' THEN 'Álbum desconhecido' ELSE album END) = :group ORDER BY title COLLATE NOCASE ASC")
    fun albumTracksPagingSource(group: String): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN TRIM(artist) = '' THEN 'Artista desconhecido' ELSE artist END) = :group ORDER BY title COLLATE NOCASE ASC")
    fun artistTracksPagingSource(group: String): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN TRIM(genre) = '' THEN 'Gênero não informado' ELSE genre END) = :group ORDER BY title COLLATE NOCASE ASC")
    fun genreTracksPagingSource(group: String): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN year > 0 THEN CAST(year AS TEXT) ELSE 'Ano não informado' END) = :group ORDER BY title COLLATE NOCASE ASC")
    fun yearTracksPagingSource(group: String): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN TRIM(folder) = '' THEN 'Pasta desconhecida' ELSE folder END) = :group ORDER BY title COLLATE NOCASE ASC")
    fun folderTracksPagingSource(group: String): PagingSource<Int, MusicTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tracks: List<MusicTrackEntity>)

    @Query("DELETE FROM music_tracks")
    suspend fun deleteAll()

    @Query("DELETE FROM music_tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Transaction
    suspend fun applyDiff(deleteIds: List<Long>, upserts: List<MusicTrackEntity>) {
        deleteIds.chunked(500).forEach { deleteByIds(it) }
        upserts.chunked(500).forEach { insertAll(it) }
    }

    @Transaction
    suspend fun replaceAll(tracks: List<MusicTrackEntity>) {
        deleteAll()
        tracks.chunked(500).forEach { insertAll(it) }
    }
}

@Database(entities = [MusicTrackEntity::class], version = 2, exportSchema = false)
abstract class MusicLibraryDatabase : RoomDatabase() {
    abstract fun musicTrackDao(): MusicTrackDao

    companion object {
        // The library DB is a rebuildable cache of MediaStore, but a plain
        // ADD COLUMN migration is trivial and preserves the cache on upgrade.
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE music_tracks ADD COLUMN dateAdded INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile private var INSTANCE: MusicLibraryDatabase? = null

        fun getInstance(context: Context): MusicLibraryDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MusicLibraryDatabase::class.java,
                    "nexus_music_library.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
    }
}
