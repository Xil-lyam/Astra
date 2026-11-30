// ASTRA-ENTRAINEMENT
package com.xillyam.astra

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Travail de fond (WorkManager) : une session d'entrainement quand Android l'autorise, sans internet. */
class EntrainementWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        try {
            Entrainement.travail(applicationContext) { isStopped }
        } catch (e: Throwable) {
            android.util.Log.e("Astra", "entrainement : travail de fond", e)
        }
        return Result.success()
    }
}
