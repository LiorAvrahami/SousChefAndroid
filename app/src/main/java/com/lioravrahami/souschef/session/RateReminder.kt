package com.lioravrahami.souschef.session

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.R
import com.lioravrahami.souschef.core.model.TrialStatus
import java.util.concurrent.TimeUnit

/** "How was the rice?", some time after the meal, for cooks who want to eat first and rate later. */
class RateReminder(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val trialId = inputData.getString(TRIAL_ID) ?: return Result.success()
        val repository = AppContainer.from(applicationContext).repository
        val trial = repository.trial(trialId)?.takeIf { it.status == TrialStatus.IN_PROGRESS } ?: return Result.success()
        val name = repository.details(trial.recipeId)?.recipe?.takeIf { it.deletedAt == null }?.name ?: return Result.success()
        show(trialId, name)
        return Result.success()
    }

    private fun show(trialId: String, recipe: String) {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "After the meal", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context,
            trialId.hashCode(),
            MainActivity.intent(context, trialId, rate = true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("How was the $recipe?")
            .setContentText("Rate it while you still taste it.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(trialId, NOTIFICATION, notification)
    }

    companion object {
        private const val CHANNEL = "rate"
        private const val NOTIFICATION = 7
        private const val TRIAL_ID = "trialId"
        private const val MINUTES = 40L

        fun schedule(context: Context, trialId: String) {
            val work = OneTimeWorkRequestBuilder<RateReminder>()
                .setInitialDelay(MINUTES, TimeUnit.MINUTES)
                .setInputData(workDataOf(TRIAL_ID to trialId))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(name(trialId), ExistingWorkPolicy.REPLACE, work)
        }

        /** Rated or thrown away: no reminder needed any more. */
        fun cancel(context: Context, trialId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(name(trialId))
            NotificationManagerCompat.from(context).cancel(trialId, NOTIFICATION)
        }

        private fun name(trialId: String) = "rate-$trialId"
    }
}
