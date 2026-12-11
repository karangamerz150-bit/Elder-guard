package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        EmergencyContactEntity::class,
        EmergencyIncidentEntity::class,
        EmergencyRecipientAckEntity::class,
        MedicineEntity::class,
        MedicineDoseLogEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class ElderGuardDatabase : RoomDatabase() {
    abstract fun elderGuardDao(): ElderGuardDao

    companion object {
        @Volatile
        private var INSTANCE: ElderGuardDatabase? = null

        fun getInstance(context: Context): ElderGuardDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ElderGuardDatabase::class.java,
                    "elderguard_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
