package com.avinal.memos.notifications

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.avinal.memos.db.MemosDatabase
import com.avinal.memos.db.entity.toDomain
import kotlinx.coroutines.Dispatchers

class TaskCheckWorker(
    private val appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val memos = com.avinal.memos.util.liveMemosProvider?.invoke()
            ?: readMemosFromDb()

        // Reschedules from the current task set, which also cancels alarms
        // for completed or deleted tasks.
        DirectAlarmScheduler.scheduleFromMemos(appContext, memos)

        val hasCalendarPermission = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

        if (hasCalendarPermission) {
            CalendarReminderManager.syncTaskReminders(appContext, memos)
        }

        return Result.success()
    }

    private suspend fun readMemosFromDb(): List<com.avinal.memos.domain.Memo> {
        val db = Room.databaseBuilder<MemosDatabase>(
            context = appContext,
            name = appContext.getDatabasePath("memos.db").absolutePath,
        )
            .fallbackToDestructiveMigration(true)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()

        return try {
            db.memoDao().getAll().map { it.toDomain() }
        } finally {
            db.close()
        }
    }
}
