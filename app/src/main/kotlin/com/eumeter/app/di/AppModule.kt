package com.eumeter.app.di

import android.content.Context
import androidx.room.Room
import com.eumeter.app.data.local.EumeterDatabase
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.GoalExprHistoryDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.dao.TagDao
import com.eumeter.app.data.repository.MetricRepositoryImpl
import com.eumeter.app.data.repository.PanelRepositoryImpl
import com.eumeter.app.data.repository.PulseRepositoryImpl
import com.eumeter.app.data.repository.SurveyRepositoryImpl
import com.eumeter.app.data.repository.TagRepositoryImpl
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.repository.TagRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): EumeterDatabase =
        Room.databaseBuilder(context, EumeterDatabase::class.java, "eumeter.db")
            .addMigrations(
                com.eumeter.app.data.local.MIGRATION_1_2,
                com.eumeter.app.data.local.MIGRATION_2_3,
                com.eumeter.app.data.local.MIGRATION_3_4,
                com.eumeter.app.data.local.MIGRATION_4_5,
                com.eumeter.app.data.local.MIGRATION_5_6,
                com.eumeter.app.data.local.MIGRATION_6_7,
                com.eumeter.app.data.local.MIGRATION_7_8,
                com.eumeter.app.data.local.MIGRATION_8_9,
                com.eumeter.app.data.local.MIGRATION_9_10,
                com.eumeter.app.data.local.MIGRATION_10_11,
                com.eumeter.app.data.local.MIGRATION_11_12,
                com.eumeter.app.data.local.MIGRATION_12_13,
                com.eumeter.app.data.local.MIGRATION_13_14,
                com.eumeter.app.data.local.MIGRATION_14_15,
                com.eumeter.app.data.local.MIGRATION_15_16,
                com.eumeter.app.data.local.MIGRATION_16_17,
                com.eumeter.app.data.local.MIGRATION_17_18,
                com.eumeter.app.data.local.MIGRATION_18_19,
                com.eumeter.app.data.local.MIGRATION_19_20,
                com.eumeter.app.data.local.MIGRATION_20_21,
                com.eumeter.app.data.local.MIGRATION_21_22,
                com.eumeter.app.data.local.MIGRATION_22_23,
                com.eumeter.app.data.local.MIGRATION_23_24,
                com.eumeter.app.data.local.MIGRATION_24_25,
                com.eumeter.app.data.local.MIGRATION_25_26,
                com.eumeter.app.data.local.MIGRATION_26_27,
                com.eumeter.app.data.local.MIGRATION_27_28,
                com.eumeter.app.data.local.MIGRATION_28_29,
                com.eumeter.app.data.local.MIGRATION_29_30,
                com.eumeter.app.data.local.MIGRATION_30_31,
                com.eumeter.app.data.local.MIGRATION_31_32,
                com.eumeter.app.data.local.MIGRATION_32_33,
                com.eumeter.app.data.local.MIGRATION_33_34,
                com.eumeter.app.data.local.MIGRATION_34_35,
                com.eumeter.app.data.local.MIGRATION_35_36,
                com.eumeter.app.data.local.MIGRATION_36_37,
                com.eumeter.app.data.local.MIGRATION_37_38,
                com.eumeter.app.data.local.MIGRATION_38_39,
                com.eumeter.app.data.local.MIGRATION_39_40,
                com.eumeter.app.data.local.MIGRATION_40_41,
                com.eumeter.app.data.local.MIGRATION_41_42,
            )
            .build()

    @Provides
    fun providePulseDao(db: EumeterDatabase): PulseDao = db.pulseDao()

    @Provides
    fun provideAudioDao(db: EumeterDatabase): AudioDao = db.audioDao()

    @Provides
    fun provideNoteDao(db: EumeterDatabase): NoteDao = db.noteDao()

    @Provides
    fun provideHueDao(db: EumeterDatabase): HueDao = db.hueDao()
    @Provides
    fun provideMetricDao(db: EumeterDatabase): MetricDao = db.metricDao()

    @Provides
    fun provideMetricEntryDao(db: EumeterDatabase): MetricEntryDao = db.metricEntryDao()

    @Provides
    fun providePanelDao(db: EumeterDatabase): PanelDao = db.panelDao()

    @Provides
    fun provideTagDao(db: EumeterDatabase): TagDao = db.tagDao()

    @Provides
    fun provideSyncDao(db: EumeterDatabase): com.eumeter.app.data.local.dao.SyncDao = db.syncDao()

    @Provides
    fun provideSurveyDao(db: EumeterDatabase): SurveyDao = db.surveyDao()

    @Provides
    fun provideGoalExprHistoryDao(db: EumeterDatabase): GoalExprHistoryDao = db.goalExprHistoryDao()

    @Provides
    fun provideAnnotationDao(db: EumeterDatabase): AnnotationDao = db.annotationDao()

    @Provides
    fun provideRoomDao(db: EumeterDatabase): RoomDao = db.roomDao()

    @Provides
    fun provideDrawerDao(db: EumeterDatabase): com.eumeter.app.data.local.dao.DrawerDao = db.drawerDao()

    @Provides
    fun providePhoneUseDao(db: EumeterDatabase): com.eumeter.app.data.local.dao.PhoneUseDao = db.phoneUseDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindPulseRepository(impl: PulseRepositoryImpl): PulseRepository

    @Binds
    @Singleton
    abstract fun bindMetricRepository(impl: MetricRepositoryImpl): MetricRepository

    @Binds
    @Singleton
    abstract fun bindPanelRepository(impl: PanelRepositoryImpl): PanelRepository

    @Binds
    @Singleton
    abstract fun bindTagRepository(impl: TagRepositoryImpl): TagRepository

    @Binds
    @Singleton
    abstract fun bindSurveyRepository(impl: SurveyRepositoryImpl): SurveyRepository
}
