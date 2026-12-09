package blue.anika.wolle.di

import blue.anika.wolle.data.drafts.EditorDraftStore
import blue.anika.wolle.data.drafts.SharedPreferencesEditorDraftStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DraftModule {
    @Binds
    abstract fun bindEditorDraftStore(impl: SharedPreferencesEditorDraftStore): EditorDraftStore
}
