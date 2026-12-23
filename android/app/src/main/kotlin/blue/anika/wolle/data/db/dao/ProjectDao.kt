package blue.anika.wolle.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import blue.anika.wolle.data.db.entity.ProjectEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id") fun observeById(id: Int): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id") suspend fun getById(id: Int): ProjectEntity?

    /** Lowest id currently cached, used to mint a fresh negative client-generated temp id. */
    @Query("SELECT MIN(id) FROM projects") suspend fun minId(): Int?

    @Upsert suspend fun upsertAll(projects: List<ProjectEntity>)

    /** Ids of rows the server knows (positive); negative ids are offline placeholders. */
    @Query("SELECT id FROM projects WHERE id > 0") suspend fun getServerIds(): List<Int>

    @Query("DELETE FROM projects WHERE id IN (:ids)") suspend fun deleteByIds(ids: List<Int>)

    /**
     * Ids of rows owned by someone other than [currentUserId] that were not shared with the user
     * (an administrator's view of other people's items). Rows without owner info are the user's
     * own, and shared or derived rows (`viewer`/`editor`) are legitimately cached for everybody;
     * neither ever matches. `accessShareRole` distinguishes direct sharing from effective admin
     * access without changing permission or banner roles.
     */
    @Query(
        """
        SELECT id FROM projects
        WHERE ownerId IS NOT NULL AND ownerId != :currentUserId
          AND accessDerived = 0
          AND (COALESCE(accessShareRole, accessRole) IS NULL
               OR COALESCE(accessShareRole, accessRole) NOT IN ('viewer', 'editor'))
        """
    )
    suspend fun getForeignIds(currentUserId: Long): List<Int>

    /** Paths of the list photos, most recently changed items first. */
    @Query(
        "SELECT previewUrl FROM projects WHERE previewUrl IS NOT NULL ORDER BY updatedAt DESC LIMIT :limit"
    )
    suspend fun recentPreviewUrls(limit: Int): List<String>
}
