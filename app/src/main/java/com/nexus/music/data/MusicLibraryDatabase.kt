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
import com.nexus.music.ArtistNames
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

/**
 * Every credited artist of a track (main + featured, parsed from the raw
 * artist field and title by [ArtistNames]), so artist groups include
 * featured artists instead of only the raw combined credit string.
 */
@Entity(
    tableName = "track_artists",
    primaryKeys = ["trackId", "artistName"],
    indices = [Index(value = ["artistName"])]
)
data class TrackArtistEntity(
    val trackId: Long,
    val artistName: String
)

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
    @Query("SELECT * FROM music_tracks ORDER BY CASE WHEN :sort = 0 THEN title END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN title END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN artist END COLLATE NOCASE ASC, CASE WHEN :sort = 3 THEN album END COLLATE NOCASE ASC, CASE WHEN :sort = 4 THEN year END DESC, CASE WHEN :sort = 5 THEN year END ASC, CASE WHEN :sort = 6 THEN dateAdded END DESC, CASE WHEN :sort = 7 THEN dateAdded END ASC, CASE WHEN :sort = 8 THEN duration END ASC, CASE WHEN :sort = 9 THEN duration END DESC, CASE WHEN :sort IN (2, 3, 4, 5, 6, 7, 8, 9) THEN title END COLLATE NOCASE ASC, id ASC")
    fun pagingSource(sort: Int): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAll(): List<MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%' OR genre LIKE '%' || :query || '%' OR CAST(year AS TEXT) LIKE '%' || :query || '%' ORDER BY CASE WHEN :sort = 0 THEN title END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN title END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN artist END COLLATE NOCASE ASC, CASE WHEN :sort = 3 THEN album END COLLATE NOCASE ASC, CASE WHEN :sort = 4 THEN year END DESC, CASE WHEN :sort = 5 THEN year END ASC, CASE WHEN :sort = 6 THEN dateAdded END DESC, CASE WHEN :sort = 7 THEN dateAdded END ASC, CASE WHEN :sort = 8 THEN duration END ASC, CASE WHEN :sort = 9 THEN duration END DESC, CASE WHEN :sort IN (2, 3, 4, 5, 6, 7, 8, 9) THEN title END COLLATE NOCASE ASC, id ASC")
    fun searchPagingSource(query: String, sort: Int): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT COUNT(*) FROM music_tracks")
    suspend fun count(): Int

    @Query("SELECT COUNT(DISTINCT album) FROM music_tracks WHERE TRIM(album) != ''")
    suspend fun countDistinctAlbums(): Int

    @Query("SELECT COUNT(DISTINCT artistName) FROM track_artists")
    suspend fun countDistinctArtists(): Int

    @Query("SELECT COUNT(DISTINCT genre) FROM music_tracks WHERE TRIM(genre) != ''")
    suspend fun countDistinctGenres(): Int

    @Query("SELECT COUNT(DISTINCT year) FROM music_tracks WHERE year > 0")
    suspend fun countDistinctYears(): Int

    @Query("SELECT artistName AS name, COUNT(*) AS trackCount FROM track_artists WHERE artistName LIKE '%' || :query || '%' GROUP BY artistName ORDER BY name COLLATE NOCASE ASC")
    suspend fun searchArtistGroups(query: String): List<MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(album) = '' THEN 'Álbum desconhecido' ELSE album END AS name, COUNT(*) AS trackCount FROM music_tracks WHERE (CASE WHEN TRIM(album) = '' THEN 'Álbum desconhecido' ELSE album END) LIKE '%' || :query || '%' GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    suspend fun searchAlbumGroups(query: String): List<MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(genre) = '' THEN 'Gênero não informado' ELSE genre END AS name, COUNT(*) AS trackCount FROM music_tracks WHERE (CASE WHEN TRIM(genre) = '' THEN 'Gênero não informado' ELSE genre END) LIKE '%' || :query || '%' GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    suspend fun searchGenreGroups(query: String): List<MusicGroupCount>

    @Query("SELECT CASE WHEN year > 0 THEN CAST(year AS TEXT) ELSE 'Ano não informado' END AS name, COUNT(*) AS trackCount FROM music_tracks WHERE (CASE WHEN year > 0 THEN CAST(year AS TEXT) ELSE 'Ano não informado' END) LIKE '%' || :query || '%' GROUP BY name ORDER BY name COLLATE NOCASE ASC")
    suspend fun searchYearGroups(query: String): List<MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(album) = '' THEN 'Álbum desconhecido' ELSE album END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY CASE WHEN :sort = 0 THEN name END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN name END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN trackCount END DESC, CASE WHEN :sort = 3 THEN trackCount END ASC, CASE WHEN :sort IN (2, 3) THEN name END COLLATE NOCASE ASC")
    fun albumGroupsPagingSource(sort: Int): PagingSource<Int, MusicGroupCount>

    @Query("SELECT artistName AS name, COUNT(*) AS trackCount FROM track_artists GROUP BY artistName ORDER BY CASE WHEN :sort = 0 THEN name END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN name END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN trackCount END DESC, CASE WHEN :sort = 3 THEN trackCount END ASC, CASE WHEN :sort IN (2, 3) THEN name END COLLATE NOCASE ASC")
    fun artistGroupsPagingSource(sort: Int): PagingSource<Int, MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(genre) = '' THEN 'Gênero não informado' ELSE genre END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY CASE WHEN :sort = 0 THEN name END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN name END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN trackCount END DESC, CASE WHEN :sort = 3 THEN trackCount END ASC, CASE WHEN :sort IN (2, 3) THEN name END COLLATE NOCASE ASC")
    fun genreGroupsPagingSource(sort: Int): PagingSource<Int, MusicGroupCount>

    @Query("SELECT CASE WHEN year > 0 THEN CAST(year AS TEXT) ELSE 'Ano não informado' END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY CASE WHEN :sort = 0 THEN MAX(year) END DESC, CASE WHEN :sort = 1 THEN MAX(year) END ASC, CASE WHEN :sort = 2 THEN name END COLLATE NOCASE ASC, CASE WHEN :sort = 3 THEN name END COLLATE NOCASE DESC, CASE WHEN :sort = 4 THEN trackCount END DESC, CASE WHEN :sort = 5 THEN trackCount END ASC, CASE WHEN :sort IN (0, 1, 4, 5) THEN name END COLLATE NOCASE ASC")
    fun yearGroupsPagingSource(sort: Int): PagingSource<Int, MusicGroupCount>

    @Query("SELECT CASE WHEN TRIM(folder) = '' THEN 'Pasta desconhecida' ELSE folder END AS name, COUNT(*) AS trackCount FROM music_tracks GROUP BY name ORDER BY CASE WHEN :sort = 0 THEN name END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN name END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN trackCount END DESC, CASE WHEN :sort = 3 THEN trackCount END ASC, CASE WHEN :sort IN (2, 3) THEN name END COLLATE NOCASE ASC")
    fun folderGroupsPagingSource(sort: Int): PagingSource<Int, MusicGroupCount>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN TRIM(album) = '' THEN 'Álbum desconhecido' ELSE album END) = :group ORDER BY CASE WHEN :sort = 0 THEN title END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN title END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN artist END COLLATE NOCASE ASC, CASE WHEN :sort = 3 THEN album END COLLATE NOCASE ASC, CASE WHEN :sort = 4 THEN year END DESC, CASE WHEN :sort = 5 THEN year END ASC, CASE WHEN :sort = 6 THEN dateAdded END DESC, CASE WHEN :sort = 7 THEN dateAdded END ASC, CASE WHEN :sort = 8 THEN duration END ASC, CASE WHEN :sort = 9 THEN duration END DESC, CASE WHEN :sort IN (2, 3, 4, 5, 6, 7, 8, 9) THEN title END COLLATE NOCASE ASC, id ASC")
    fun albumTracksPagingSource(group: String, sort: Int): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT music_tracks.* FROM music_tracks INNER JOIN track_artists ON track_artists.trackId = music_tracks.id WHERE track_artists.artistName = :group ORDER BY CASE WHEN :sort = 0 THEN music_tracks.title END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN music_tracks.title END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN music_tracks.artist END COLLATE NOCASE ASC, CASE WHEN :sort = 3 THEN music_tracks.album END COLLATE NOCASE ASC, CASE WHEN :sort = 4 THEN music_tracks.year END DESC, CASE WHEN :sort = 5 THEN music_tracks.year END ASC, CASE WHEN :sort = 6 THEN music_tracks.dateAdded END DESC, CASE WHEN :sort = 7 THEN music_tracks.dateAdded END ASC, CASE WHEN :sort = 8 THEN music_tracks.duration END ASC, CASE WHEN :sort = 9 THEN music_tracks.duration END DESC, CASE WHEN :sort IN (2, 3, 4, 5, 6, 7, 8, 9) THEN music_tracks.title END COLLATE NOCASE ASC, music_tracks.id ASC")
    fun artistTracksPagingSource(group: String, sort: Int): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN TRIM(genre) = '' THEN 'Gênero não informado' ELSE genre END) = :group ORDER BY CASE WHEN :sort = 0 THEN title END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN title END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN artist END COLLATE NOCASE ASC, CASE WHEN :sort = 3 THEN album END COLLATE NOCASE ASC, CASE WHEN :sort = 4 THEN year END DESC, CASE WHEN :sort = 5 THEN year END ASC, CASE WHEN :sort = 6 THEN dateAdded END DESC, CASE WHEN :sort = 7 THEN dateAdded END ASC, CASE WHEN :sort = 8 THEN duration END ASC, CASE WHEN :sort = 9 THEN duration END DESC, CASE WHEN :sort IN (2, 3, 4, 5, 6, 7, 8, 9) THEN title END COLLATE NOCASE ASC, id ASC")
    fun genreTracksPagingSource(group: String, sort: Int): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN year > 0 THEN CAST(year AS TEXT) ELSE 'Ano não informado' END) = :group ORDER BY CASE WHEN :sort = 0 THEN title END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN title END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN artist END COLLATE NOCASE ASC, CASE WHEN :sort = 3 THEN album END COLLATE NOCASE ASC, CASE WHEN :sort = 4 THEN year END DESC, CASE WHEN :sort = 5 THEN year END ASC, CASE WHEN :sort = 6 THEN dateAdded END DESC, CASE WHEN :sort = 7 THEN dateAdded END ASC, CASE WHEN :sort = 8 THEN duration END ASC, CASE WHEN :sort = 9 THEN duration END DESC, CASE WHEN :sort IN (2, 3, 4, 5, 6, 7, 8, 9) THEN title END COLLATE NOCASE ASC, id ASC")
    fun yearTracksPagingSource(group: String, sort: Int): PagingSource<Int, MusicTrackEntity>

    @Query("SELECT * FROM music_tracks WHERE (CASE WHEN TRIM(folder) = '' THEN 'Pasta desconhecida' ELSE folder END) = :group ORDER BY CASE WHEN :sort = 0 THEN title END COLLATE NOCASE ASC, CASE WHEN :sort = 1 THEN title END COLLATE NOCASE DESC, CASE WHEN :sort = 2 THEN artist END COLLATE NOCASE ASC, CASE WHEN :sort = 3 THEN album END COLLATE NOCASE ASC, CASE WHEN :sort = 4 THEN year END DESC, CASE WHEN :sort = 5 THEN year END ASC, CASE WHEN :sort = 6 THEN dateAdded END DESC, CASE WHEN :sort = 7 THEN dateAdded END ASC, CASE WHEN :sort = 8 THEN duration END ASC, CASE WHEN :sort = 9 THEN duration END DESC, CASE WHEN :sort IN (2, 3, 4, 5, 6, 7, 8, 9) THEN title END COLLATE NOCASE ASC, id ASC")
    fun folderTracksPagingSource(group: String, sort: Int): PagingSource<Int, MusicTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tracks: List<MusicTrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrackArtists(rows: List<TrackArtistEntity>)

    @Query("SELECT COUNT(*) FROM track_artists")
    suspend fun countTrackArtists(): Int

    @Query("SELECT artistName AS name, COUNT(*) AS trackCount FROM track_artists GROUP BY artistName")
    suspend fun artistNameCounts(): List<MusicGroupCount>

    @Query("DELETE FROM music_tracks")
    suspend fun deleteAll()

    @Query("DELETE FROM music_tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM track_artists WHERE trackId IN (:ids)")
    suspend fun deleteTrackArtistsByIds(ids: List<Long>)

    @Query("DELETE FROM track_artists")
    suspend fun deleteAllTrackArtists()

    /**
     * Applies a track diff together with its parsed-artist index rows.
     * With [rebuildArtistIndex] (first sync after the schema migration)
     * the whole index is rebuilt from [trackArtists]; otherwise only the
     * rows of deleted/upserted tracks are replaced.
     */
    @Transaction
    suspend fun applyDiff(
        deleteIds: List<Long>,
        upserts: List<MusicTrackEntity>,
        trackArtists: List<TrackArtistEntity>,
        rebuildArtistIndex: Boolean
    ) {
        deleteIds.chunked(500).forEach {
            deleteByIds(it)
            deleteTrackArtistsByIds(it)
        }
        if (rebuildArtistIndex) {
            deleteAllTrackArtists()
        } else {
            upserts.map { it.id }.chunked(500).forEach { deleteTrackArtistsByIds(it) }
        }
        upserts.chunked(500).forEach { insertAll(it) }
        trackArtists.chunked(500).forEach { insertTrackArtists(it) }
    }

    @Transaction
    suspend fun replaceAll(tracks: List<MusicTrackEntity>) {
        deleteAll()
        deleteAllTrackArtists()
        tracks.chunked(500).forEach { insertAll(it) }
        val resolvedCredits = ArtistNames.canonicalArtistCredits(
            tracks.map { ArtistNames.allArtistsOf(it.toMusicTrack()) }
        )
        tracks.zip(resolvedCredits).flatMap { (entity, credits) ->
            credits.map { TrackArtistEntity(entity.id, it) }
        }.chunked(500).forEach { insertTrackArtists(it) }
    }
}

@Database(entities = [MusicTrackEntity::class, TrackArtistEntity::class], version = 3, exportSchema = false)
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

        // Adds the parsed-artist index table only; existing rows/playlists
        // are untouched. The index is backfilled from MediaStore data on
        // the next synchronizeFromMediaStore (see LocalMusicRepository).
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS track_artists (" +
                        "trackId INTEGER NOT NULL, artistName TEXT NOT NULL, " +
                        "PRIMARY KEY(trackId, artistName))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_track_artists_artistName " +
                        "ON track_artists (artistName)"
                )
            }
        }

        @Volatile private var INSTANCE: MusicLibraryDatabase? = null

        fun getInstance(context: Context): MusicLibraryDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MusicLibraryDatabase::class.java,
                    "nexus_music_library.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
            }
    }
}
