package com.smartfiles.ai.data

import android.content.Context
import androidx.room.*

@Entity(tableName = "persons")
data class PersonEntity(
    @PrimaryKey(autoGenerate = true) val personId: Long = 0,
    val displayName: String,
    val coverFacePath: String,
    val embeddingCsv: String
)

@Entity(
    tableName = "photo_person_links",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["personId"],
            childColumns = ["personId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("personId"), Index("filePath")]
)
data class PhotoPersonLinkEntity(
    @PrimaryKey(autoGenerate = true) val linkId: Long = 0,
    val filePath: String,
    val personId: Long,
    val faceCountInPhoto: Int = 1
)

@Entity(tableName = "recycle_bin")
data class RecycleBinEntity(
    @PrimaryKey(autoGenerate = true) val trashId: Long = 0,
    val fileName: String,
    val originalPath: String,
    val trashPath: String,
    val deletedAt: Long,
    val fileSize: Long
)

@Entity(tableName = "locked_folders")
data class LockedFolderEntity(
    @PrimaryKey val folderPath: String,
    val pinHash: String,
    val useBiometric: Boolean = true
)

@Entity(tableName = "sort_history")
data class SortHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: Long,
    val originalPath: String,
    val newPath: String
)

@Entity(tableName = "ai_file_index")
data class AiFileIndexEntity(
    @PrimaryKey val filePath: String,
    val fileName: String,
    val category: String,
    val extractedText: String,
    val sizeBytes: Long,
    val modifiedAt: Long
)

@Entity(tableName = "network_profiles")
data class NetworkProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val username: String
)

@Entity(tableName = "favourite_folders")
data class FavouriteFolderEntity(
    @PrimaryKey val folderPath: String,
    val label: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Dao
interface SmartFilesDao {
    // Persons & Group Photo Links
    @Query("SELECT * FROM persons ORDER BY displayName ASC")
    suspend fun getAllPersons(): List<PersonEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPerson(person: PersonEntity): Long

    @Query("UPDATE persons SET displayName = :name WHERE personId = :id")
    suspend fun renamePerson(id: Long, name: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhotoLink(link: PhotoPersonLinkEntity)

    @Query("SELECT DISTINCT filePath FROM photo_person_links WHERE personId = :personId")
    suspend fun getPhotoPathsForPerson(personId: Long): List<String>

    @Query("SELECT COUNT(*) FROM photo_person_links WHERE personId = :personId")
    suspend fun countPhotosForPerson(personId: Long): Int

    @Query("SELECT EXISTS(SELECT 1 FROM photo_person_links WHERE filePath = :filePath)")
    suspend fun isPhotoScanned(filePath: String): Boolean

    // Recycle Bin
    @Query("SELECT * FROM recycle_bin ORDER BY deletedAt DESC")
    suspend fun getTrashItems(): List<RecycleBinEntity>

    @Insert
    suspend fun insertTrashItem(item: RecycleBinEntity)

    @Delete
    suspend fun deleteTrashItem(item: RecycleBinEntity)

    @Query("DELETE FROM recycle_bin")
    suspend fun clearTrash()

    // Locked Folders
    @Query("SELECT * FROM locked_folders")
    suspend fun getLockedFolders(): List<LockedFolderEntity>

    @Query("SELECT * FROM locked_folders WHERE folderPath = :path LIMIT 1")
    suspend fun getLockForFolder(path: String): LockedFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun lockFolder(entity: LockedFolderEntity)

    @Query("DELETE FROM locked_folders WHERE folderPath = :path")
    suspend fun unlockFolderPermanently(path: String)

    // Smart Sort Undo History
    @Insert
    suspend fun insertSortHistory(items: List<SortHistoryEntity>)

    @Query("SELECT MAX(batchId) FROM sort_history")
    suspend fun getLastSortBatchId(): Long?

    @Query("SELECT * FROM sort_history WHERE batchId = :batchId")
    suspend fun getSortBatch(batchId: Long): List<SortHistoryEntity>

    @Query("DELETE FROM sort_history WHERE batchId = :batchId")
    suspend fun deleteSortBatch(batchId: Long)

    // AI OCR & File Search Index
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAiIndex(entry: AiFileIndexEntity)

    @Query("SELECT * FROM ai_file_index")
    suspend fun getAllIndexedFiles(): List<AiFileIndexEntity>

    // Network Profiles
    @Query("SELECT * FROM network_profiles ORDER BY id DESC")
    suspend fun getNetworkProfiles(): List<NetworkProfileEntity>

    @Insert
    suspend fun insertNetworkProfile(profile: NetworkProfileEntity)

    @Delete
    suspend fun deleteNetworkProfile(profile: NetworkProfileEntity)

    // Favourites
    @Query("SELECT * FROM favourite_folders ORDER BY addedAt ASC")
    suspend fun getFavourites(): List<FavouriteFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavourite(fav: FavouriteFolderEntity)

    @Query("DELETE FROM favourite_folders WHERE folderPath = :path")
    suspend fun removeFavourite(path: String)

    @Query("SELECT EXISTS(SELECT 1 FROM favourite_folders WHERE folderPath = :path)")
    suspend fun isFavourite(path: String): Boolean
}

@Database(
    entities = [
        PersonEntity::class,
        PhotoPersonLinkEntity::class,
        RecycleBinEntity::class,
        LockedFolderEntity::class,
        SortHistoryEntity::class,
        AiFileIndexEntity::class,
        NetworkProfileEntity::class,
        FavouriteFolderEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): SmartFilesDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "smartfiles_ai.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
