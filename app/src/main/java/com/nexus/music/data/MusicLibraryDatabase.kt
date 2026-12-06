package com.nexus.music.data

import android.content.Context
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
    val albumId: Long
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
        albumId = albumId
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
            albumId = track.albumId
        )
    }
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tracks: List<MusicTrackEntity>)

    @Query("DELETE FROM music_tracks")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(tracks: List<MusicTrackEntity>) {
        deleteAll()
        tracks.chunked(500).forEach { insertAll(it) }
    }
}

@Database(entities = [MusicTrackEntity::class], version = 1, exportSchema = false)
abstract class MusicLibraryDatabase : RoomDatabase() {
    abstract fun musicTrackDao(): MusicTrackDao

    companion object {
        @Volatile private var INSTANCE: MusicLibraryDatabase? = null

        fun getInstance(context: Context): MusicLibraryDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MusicLibraryDatabase::class.java,
                    "nexus_music_library.db"
                ).build().also { INSTANCE = it }
            }
    }
}
